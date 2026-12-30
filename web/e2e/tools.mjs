// Browser checks for an empty Tools page: a Group Admin turns on the usual tools in one tap, and someone else is told who can.
// The API is mocked in memory.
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

const ctx = await browser.newContext({ viewport: { width: 390, height: 1600 } });
const page = await ctx.newPage();
const calls = [];
let isAdmin = true;
let tools = [
  { id: 'meeting', label: 'Family meetings', description: 'Meetings.', available: true, enabled: false, hidden: false },
  { id: 'progress', label: 'Progress tracker', description: 'Goals.', available: true, enabled: false, hidden: false },
  { id: 'screentime', label: 'Screen time', description: 'Limits.', available: true, enabled: false, hidden: false },
  { id: 'weather', label: 'Weather alerts', description: 'Weather.', available: false, enabled: false, hidden: false },
];
await page.addInitScript(() => localStorage.setItem('famlogic.session', JSON.stringify({ token: 't', deviceId: 'd', accountId: 'a' })));
await page.route('**/v1/**', (route) => {
  const req = route.request();
  const u = new URL(req.url());
  const json = (b, status = 200) => route.fulfill({ status, contentType: 'application/json', body: JSON.stringify(b) });
  if (u.pathname === '/v1/me') return json({ accountId: 'a', username: 'robin', deviceId: 'd' });
  if (u.pathname === '/v1/groups') return json({ groups: [{ groupId: 'g1', groupName: 'Cedar', membershipId: 'm1', displayName: 'Robin', isGroupAdmin: isAdmin, archived: false, suspended: false, deletionState: '' }] });
  if (u.pathname === '/v1/unread') return json({ counts: {} });
  if (u.pathname.endsWith('/open')) return route.fulfill({ status: 204 });
  if (u.pathname.endsWith('/changes')) return json({ changes: [], next: 0 });
  if (u.pathname === '/v1/groups/g1/members') return json({ members: [{ membershipId: 'm1', displayName: 'Robin', isGroupAdmin: isAdmin, suspended: false }, { membershipId: 'm3', displayName: 'Casey', isGroupAdmin: false, suspended: false }] });
  if (u.pathname === '/v1/groups/g1/members/m1/permissions') return json({ summary: [], entries: [{ area: 'tools', action: 'view', allowed: true, source: 'preset' }] });
  const t = u.pathname.match(/^\/v1\/groups\/g1\/tools\/([a-z]+)$/);
  if (t && req.method() === 'PUT') { const on = req.postDataJSON().enabled; calls.push(`TOOL ${t[1]} ${on}`); tools = tools.map((x) => (x.id === t[1] ? { ...x, enabled: on } : x)); return route.fulfill({ status: 204 }); }
  if (u.pathname === '/v1/groups/g1/tools') return json({ tools });
  return route.abort();
});
await page.goto(base + '#/groups/tools');
await page.waitForSelector('text=No tools are on yet.');
check(await page.getByRole('button', { name: 'Turn on Family meetings, Progress tracker and Screen time' }).count() === 1, 'a Group Admin is not offered the usual tools in one tap');
await page.getByRole('button', { name: 'Turn on Family meetings, Progress tracker and Screen time' }).click();
await page.waitForSelector('text=3 tools are on.');
check(['meeting', 'progress', 'screentime'].every((id) => calls.includes(`TOOL ${id} true`)) && calls.length === 3, 'the one tap did not switch exactly the three on: ' + calls.join('|'));
isAdmin = false;
tools = tools.map((x) => ({ ...x, enabled: false }));
await page.reload();
await page.waitForSelector('text=No tools are on yet.');
check(await page.locator('text=A Group Admin can turn tools on.').count() === 1, 'someone who is not a Group Admin is not told who can turn tools on');
check(await page.getByRole('button', { name: /^Turn on / }).count() === 0, 'a person who is not a Group Admin was offered the one tap');
await ctx.close();
await browser.close();
server.close();
if (failures.length) { console.error('Tools checks failed:\n' + failures.join('\n')); process.exit(1); }
console.log('Tools checks passed: one tap for the usual tools, a line for everyone else');
