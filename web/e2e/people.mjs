// Browser checks for "What can they do?" on the People screen: it says nothing until asked, then shows the
// plain sentences the server wrote, says so when the server refuses, and can be closed again.
// The API is mocked in memory, so no server is needed.
import { createServer } from 'node:http';
import { readFileSync, existsSync } from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { chromium } from 'playwright-core';

const here = path.dirname(fileURLToPath(import.meta.url));
const dist = path.join(here, '..', 'dist');
const types = { '.html': 'text/html', '.js': 'text/javascript', '.css': 'text/css' };
const server = createServer((req, res) => {
  let f = path.join(dist, decodeURIComponent(req.url.split('?')[0]));
  if (!existsSync(f) || !path.extname(f)) f = path.join(dist, 'index.html');
  res.writeHead(200, { 'content-type': types[path.extname(f)] ?? 'application/octet-stream' });
  res.end(readFileSync(f));
});
await new Promise((r) => server.listen(0, '127.0.0.1', r));
const base = `http://127.0.0.1:${server.address().port}/`;

const failures = [];
const check = (ok, msg) => { if (!ok) failures.push(msg); };
const launch = process.env.A11Y_CHROME ? { executablePath: process.env.A11Y_CHROME } : { channel: 'chrome' };
const browser = await chromium.launch({ ...launch, args: ['--no-sandbox'] });

const ctx = await browser.newContext({ viewport: { width: 390, height: 1400 } });
const page = await ctx.newPage();
const asked = [];
await page.addInitScript(() => localStorage.setItem('famlogic.session', JSON.stringify({ token: 't', deviceId: 'd', accountId: 'a' })));
await page.route('**/v1/**', (route) => {
  const u = new URL(route.request().url());
  const json = (b, status = 200) => route.fulfill({ status, contentType: 'application/json', body: JSON.stringify(b) });
  if (u.pathname === '/v1/me') return json({ accountId: 'a', username: 'robin', deviceId: 'd' });
  if (u.pathname === '/v1/groups') return json({ groups: [{ groupId: 'g1', groupName: 'Cedar', membershipId: 'm1', displayName: 'Robin', isGroupAdmin: false, archived: false, suspended: false, deletionState: '' }] });
  if (u.pathname === '/v1/unread') return json({ counts: {} });
  if (u.pathname.endsWith('/open')) return route.fulfill({ status: 204 });
  if (u.pathname.endsWith('/changes')) return json({ changes: [], next: 0 });
  if (u.pathname === '/v1/groups/g1/home') return json({ version: 1, columns: 4, pageRows: 6, managed: false, items: [] });
  if (u.pathname === '/v1/groups/g1/home/starters') return route.abort();
  if (u.pathname === '/v1/groups/g1/members') return json({ members: [
    { membershipId: 'm1', displayName: 'Robin', isGroupAdmin: false, suspended: false, preset: 'adult' },
    { membershipId: 'm2', displayName: 'Casey', isGroupAdmin: false, suspended: false, preset: 'teen' },
    { membershipId: 'm3', displayName: 'Sam', isGroupAdmin: false, suspended: false, preset: 'adult' },
  ] });
  if (u.pathname === '/v1/groups/g1/profiles') return json({ profiles: [] });
  if (u.pathname === '/v1/groups/g1/members/m2/permissions') { asked.push('m2'); return json({ entries: [{ area: 'tasks', action: 'view', allowed: true }], summary: ['In Tasks, can see, mark their own work done.', 'Cannot do anything in Budget.'] }); }
  if (u.pathname === '/v1/groups/g1/members/m3/permissions') { asked.push('m3'); return json({ error: 'only a Group admin or that person' }, 403); }
  return route.abort();
});
await page.goto(base + '#/groups/people');
await page.waitForSelector('ul.members');
const row = (name) => page.locator('ul.members li').filter({ hasText: name });

check((await page.locator('ul.can').count()) === 0 && asked.length === 0, 'the sentences were loaded before anyone asked');
await row('Casey').locator('button.who').click();
await row('Casey').getByRole('button', { name: 'What can Casey do?' }).click();
await page.waitForSelector('ul.can');
const lines = await page.locator('ul.can li').allInnerTexts();
check(lines.length === 2 && lines[0] === 'In Tasks, can see, mark their own work done.' && lines[1] === 'Cannot do anything in Budget.', `the sentences were ${JSON.stringify(lines)}`);
await row('Casey').getByRole('button', { name: 'What can Casey do?' }).click();
check((await page.locator('ul.can').count()) === 0, 'the sentences did not close');
await row('Casey').getByRole('button', { name: 'What can Casey do?' }).click();
await page.waitForSelector('ul.can');
check(asked.filter((x) => x === 'm2').length === 1, 'asking again fetched the sentences again');

await row('Sam').locator('button.who').click();
await row('Sam').getByRole('button', { name: 'What can Sam do?' }).click();
await page.waitForSelector('text=Only a Group admin, or Sam, can see this.');
check((await row('Sam').locator('ul.can').count()) === 0, 'a refused view still listed sentences');

await browser.close();
server.close();
if (failures.length) {
  console.error(`${failures.length} People problems:\n` + failures.join('\n'));
  process.exit(1);
}
console.log('People checks passed: nothing loaded until asked, sentences shown, closes, kept after the first fetch, refusal said plainly');
