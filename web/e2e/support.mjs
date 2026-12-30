// Browser checks for Report a problem (under Groups): the plain words about nothing being sent,
// making the report from what the person wrote, reading it, and copy and save being offered.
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

const ctx = await browser.newContext({ viewport: { width: 390, height: 1100 } });
const page = await ctx.newPage();
const sent = [];
await page.addInitScript(() => localStorage.setItem('famlogic.session', JSON.stringify({ token: 't', deviceId: 'd', accountId: 'a' })));
await page.route('**/v1/**', (route) => {
  const req = route.request();
  const u = new URL(req.url());
  const json = (b, status = 200) => route.fulfill({ status, contentType: 'application/json', body: JSON.stringify(b) });
  if (u.pathname === '/v1/me') return json({ accountId: 'a', username: 'robin', deviceId: 'd' });
  if (u.pathname === '/v1/groups') return json({ groups: [{ groupId: 'g1', groupName: 'Cedar', membershipId: 'm1', displayName: 'Robin', isGroupAdmin: false, archived: false, suspended: false, deletionState: '' }] });
  if (u.pathname === '/v1/unread') return json({ counts: {} });
  if (u.pathname.endsWith('/changes')) return json({ changes: [], next: 0 });
  if (u.pathname === '/v1/support/report') {
    sent.push(req.postDataJSON());
    return json({ text: 'FamLogic report\nVersion: 1.0.0\nWhat happened: ' + (req.postDataJSON().words ?? '(not said)') });
  }
  return route.abort();
});
await page.goto(base + '#/groups/support');
const card = page.locator('section.card:has(h2:text("Report a problem"))');
await card.waitFor();
const text = await card.innerText();
check(text.includes('Nothing is sent anywhere and nothing is kept'), 'it did not say nothing is sent');
check((await card.locator('pre').count()) === 0, 'a report showed before one was made');
await card.getByLabel(/What happened/).fill('The map would not open.');
await card.getByRole('button', { name: 'Make the report' }).click();
const pre = card.locator('pre');
await pre.waitFor();
check((await pre.innerText()).includes('The map would not open.'), 'the report did not carry what was written');
check(sent.length === 1 && sent[0].words === 'The map would not open.', `what was sent: ${JSON.stringify(sent)}`);
check((await card.getByRole('button', { name: 'Copy' }).count()) === 1, 'no Copy button');
check((await card.getByRole('button', { name: 'Save as a file' }).count()) === 1, 'no Save button');
const [download] = await Promise.all([page.waitForEvent('download'), card.getByRole('button', { name: 'Save as a file' }).click()]);
check(download.suggestedFilename() === 'famlogic-report.txt', `file name: ${download.suggestedFilename()}`);
await ctx.close();
await browser.close();
server.close();
if (failures.length) { console.error(failures.join('\n')); process.exit(1); }
console.log('support: ok');
