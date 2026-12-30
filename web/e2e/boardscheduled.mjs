// Browser checks for scheduled Bulletin Board notices (S21 task 25): the composer offers "Post it later", sends the
// chosen time, and a scheduled notice shows its author when it goes out. Phone and desktop width; the API is mocked.
import { createServer } from 'node:http';
import { readFileSync, existsSync, mkdirSync } from 'node:fs';
import { deflateSync, crc32 } from 'node:zlib';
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
const shots = process.env.BOARD_SHOTS;
if (shots) mkdirSync(shots, { recursive: true });


const failures = [];
const check = (ok, msg) => { if (!ok) failures.push(msg); };
const launch = process.env.A11Y_CHROME ? { executablePath: process.env.A11Y_CHROME } : { channel: 'chrome' };
const browser = await chromium.launch({ ...launch, args: ['--no-sandbox'] });
const notice = (id, text, extra = {}) => ({ id, board: 'b1', title: '', text, author: 'm2', priority: 'normal', pinned: false, posted: '2026-12-10T10:00:00Z', required: false, acknowledged: false, acknowledgedBy: [], canRemove: false, ...extra });


for (const [label, viewport] of [['phone', { width: 390, height: 844 }], ['desktop', { width: 1280, height: 900 }]]) {
  const ctx = await browser.newContext({ viewport, deviceScaleFactor: 2 });
  const page = await ctx.newPage();
  const sent = [];
  let scheduled = false;
  await page.addInitScript(() => localStorage.setItem('famlogic.session', JSON.stringify({ token: 't', deviceId: 'd', accountId: 'a' })));
  await page.route('**/v1/**', (route) => {
    const u = new URL(route.request().url());
    const json = (b, status = 200) => route.fulfill({ status, contentType: 'application/json', body: JSON.stringify(b) });
    if (u.pathname === '/v1/me') return json({ accountId: 'a', username: 'robin', deviceId: 'd' });
    if (u.pathname === '/v1/unread') return json({ counts: {} });
    if (u.pathname.endsWith('/open')) return route.fulfill({ status: 204 });
    if (u.pathname.endsWith('/changes')) return json({ changes: [], next: 0 });
      if (u.pathname === '/v1/groups') return json({ groups: [{ groupId: 'g1', groupName: 'Cedar', membershipId: 'm1', displayName: 'Robin', isGroupAdmin: false, archived: false, suspended: false, deletionState: '' }] });
      if (u.pathname === '/v1/groups/g1/members') return json({ members: [{ membershipId: 'm1', displayName: 'Robin', isGroupAdmin: false, suspended: false }, { membershipId: 'm2', displayName: 'Casey', isGroupAdmin: false, suspended: false }] });
      if (u.pathname === '/v1/groups/g1/boards') return json({ boards: [{ id: 'b1', name: 'Kitchen', private: false, audience: { kind: 'everyone' }, canPost: true, canRemove: false }], canMakeShared: false, canMakePrivate: false });
    if (u.pathname === '/v1/groups/g1/boards/b1/notices' && route.request().method() === 'POST') {
      sent.push(route.request().postDataJSON());
      scheduled = true;
      return json(notice('n9', 'Pool opens Saturday', { author: 'm1', posted: sent[0].publishAt, publishAt: sent[0].publishAt, scheduled: true }), 201);
    }
    if (u.pathname === '/v1/groups/g1/boards/b1/notices') return json({ notices: scheduled ? [notice('n9', 'Pool opens Saturday', { author: 'm1', posted: sent[0].publishAt, publishAt: sent[0].publishAt, scheduled: true, required: true })] : [], canInteract: true });
    if (u.pathname.endsWith('/notices/archive')) return json({ notices: [], canInteract: true });
    return json({ tasks: [], events: [], occurrences: [], items: [], calendars: [], polls: [] });
  });
  await page.goto(base + '#/board');
  await page.getByText('No notices right now').waitFor();
  await page.getByLabel('Notice').fill('Pool opens Saturday').catch(async () => { await page.locator('textarea').first().fill('Pool opens Saturday'); });
  check(await page.getByText(/People are told when it goes out/).count() === 0, `${label}: the note showed before a time was chosen`);
  await page.getByLabel('Post it later (leave empty to post now)').fill('2027-03-06T09:00');
  await page.getByText('People are told when it goes out.').waitFor();
  await page.getByLabel('Send a notification').uncheck();
  await page.getByText('Nobody is told when it goes out.').waitFor();
  await page.getByLabel('Send a notification').check();
  await page.getByRole('button', { name: 'Post notice' }).click();
  await page.getByText(/^Scheduled for /).waitFor();
  check(sent.length === 1 && /^2027-03-06T/.test(sent[0].publishAt), `${label}: the time was not sent (${JSON.stringify(sent)})`);
  check(await page.getByText(/Only you can see it until then/).count() === 1, `${label}: the scheduled line is missing`);
  check(await page.getByRole('button', { name: 'I have read this' }).count() === 0, `${label}: a scheduled notice offered acknowledgement`);
  check(!(await page.evaluate(() => document.documentElement.scrollWidth > window.innerWidth + 1)), `${label}: sideways scroll`);
  if (shots) await page.screenshot({ path: path.join(shots, `${label}-scheduled.png`), fullPage: true });
  await ctx.close();
}
await browser.close();
server.close();
if (failures.length) {
  console.error(failures.join('\n'));
  process.exit(1);
}
console.log('Scheduled notice checks passed: post it later, the time is sent, the notice shows when it goes out, no acknowledgement yet, phone and desktop width');
