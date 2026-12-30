// Browser checks for pictures on Feed posts: a person chooses pictures, they are uploaded for the feed and sent with
// the post, and a post's pictures show with words for a screen reader. Phone and desktop width; the API is mocked.
import { createServer } from 'node:http';
import { readFileSync, existsSync, mkdirSync } from 'node:fs';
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
const shots = process.env.FEEDPHOTOS_SHOTS;
if (shots) mkdirSync(shots, { recursive: true });
const failures = [];
const check = (ok, msg) => { if (!ok) failures.push(msg); };
const launch = process.env.A11Y_CHROME ? { executablePath: process.env.A11Y_CHROME } : { channel: 'chrome' };
const browser = await chromium.launch({ ...launch, args: ['--no-sandbox'] });

// A 2x2 PNG, any colour, made by hand so the test needs no files.
const png = Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAIAAAACCAYAAABytg0kAAAAEUlEQVR4nGPIj1rxH4QZYAwAU9YJwUqiAdkAAAAASUVORK5CYII=', 'base64');

for (const [label, viewport] of [['phone', { width: 390, height: 844 }], ['desktop', { width: 1280, height: 900 }]]) {
  const ctx = await browser.newContext({ viewport, deviceScaleFactor: 2, timezoneId: 'UTC' });
  const page = await ctx.newPage();
  const posts = [{ id: 'p1', revision: 1, author: 'm2', text: '', pinned: false, posted: '2026-12-22T09:00:00Z', canRemove: false, comments: 0, reactions: [], photos: [{ id: 'f1', name: 'lake.png', contentType: 'image/png', size: png.length }, { id: 'f2', name: 'dock.png', contentType: 'image/png', size: png.length }] }];
  const uploads = [];
  let sent = null;
  await page.addInitScript(() => localStorage.setItem('famlogic.session', JSON.stringify({ token: 't', deviceId: 'd', accountId: 'a' })));
  await page.route('**/v1/**', (route) => {
    const req = route.request();
    const u = new URL(req.url());
    const json = (b, status = 200) => route.fulfill({ status, contentType: 'application/json', body: JSON.stringify(b) });
    if (u.pathname === '/v1/me') return json({ accountId: 'a', username: 'robin', deviceId: 'd' });
    if (u.pathname === '/v1/groups') return json({ groups: [{ groupId: 'g1', groupName: 'Cedar', membershipId: 'm1', displayName: 'Robin', isGroupAdmin: false, archived: false, suspended: false, deletionState: '' }] });
    if (u.pathname === '/v1/unread') return json({ counts: {} });
    if (u.pathname.endsWith('/open')) return route.fulfill({ status: 204 });
    if (u.pathname.endsWith('/changes')) return json({ changes: [], next: 0 });
    if (u.pathname === '/v1/groups/g1/members') return json({ members: [{ membershipId: 'm1', displayName: 'Robin', isGroupAdmin: false, suspended: false }, { membershipId: 'm2', displayName: 'Jules', isGroupAdmin: true, suspended: false }] });
    if (u.pathname === '/v1/groups/g1/blobs' && req.method() === 'POST') { uploads.push(u.searchParams.get('purpose') + ':' + u.searchParams.get('name')); return json({ id: `up${uploads.length}` }, 201); }
    if (u.pathname.startsWith('/v1/groups/g1/feed/posts/p1/photos/')) return route.fulfill({ status: 200, contentType: 'image/png', body: png });
    if (u.pathname === '/v1/groups/g1/feed/posts' && req.method() === 'POST') {
      sent = JSON.parse(req.postData() ?? '{}');
      posts.unshift({ id: 'p' + (posts.length + 1), revision: 1, author: 'm1', text: sent.text, pinned: false, posted: sent.publishAt ?? '2026-12-23T09:00:00Z', canRemove: true, comments: 0, reactions: [], photos: [], ...(sent.publishAt ? { publishAt: sent.publishAt, scheduled: true } : {}) });
      return json(posts[0], 201);
    }
    if (u.pathname === '/v1/groups/g1/feed/posts') return json({ posts, canPost: true, canInteract: false });
    if (u.pathname === '/v1/groups/g1/feed/activity') return json({ items: [] });
    if (u.pathname === '/v1/groups/g1/feed/settings') return json({ activityDays: 90, options: [7, 30, 90], canChange: false });
    if (u.pathname === '/v1/groups/g1/feed/memories') return json({ enabled: false, posts: [] });
    return json({ tasks: [], events: [], occurrences: [], items: [], calendars: [] });
  });
  await page.goto(base + '#/feed');
  // A post of only pictures shows them, each with words.
  await page.getByRole('list', { name: 'Pictures on the post by Jules' }).waitFor();
  const img = page.getByRole('img', { name: /Picture 1 of 2 on the post by Jules: lake.png/ });
  await img.waitFor();
  check(await page.evaluate(() => [...document.querySelectorAll('.pics img')].every((i) => i.complete && i.naturalWidth > 0)), `${label}: a picture did not load`);
  check(!(await page.evaluate(() => document.documentElement.scrollWidth > window.innerWidth + 1)), `${label}: sideways scroll`);
  if (shots) await page.screenshot({ path: path.join(shots, `${label}-feed.png`), fullPage: true });
  // Posting with pictures: Post stays off until there are words or pictures, then uploads each and sends their ids.
  const post = page.getByRole('button', { name: 'Post', exact: true });
  check(await post.isDisabled(), `${label}: Post was on with nothing to post`);
  await page.getByLabel('Add pictures').setInputFiles([{ name: 'a.png', mimeType: 'image/png', buffer: png }, { name: 'b.png', mimeType: 'image/png', buffer: png }]);
  check(await page.getByText(/2 chosen\./).count() === 1, `${label}: the chosen count was not shown`);
  check(await post.isEnabled(), `${label}: Post stayed off with pictures chosen`);
  if (shots) await page.screenshot({ path: path.join(shots, `${label}-compose.png`), fullPage: true });
  await post.click();
  await page.getByText(/chosen\./).waitFor({ state: 'detached' });
  check(uploads.join() === 'feed_photo:a.png,feed_photo:b.png', `${label}: uploads were ${uploads.join()}`);
  check(sent && JSON.stringify(sent.photoIds) === '["up1","up2"]' && sent.text === '', `${label}: the post sent was ${JSON.stringify(sent)}`);
  check(await page.getByText(/chosen\./).count() === 0, `${label}: the choice was not cleared after posting`);
  // Publish later: the time is sent, and the author's own scheduled post says only they can see it.
  await page.getByLabel('Write a post').fill('Surprise on Saturday');
  await page.getByLabel('Publish later', { exact: false }).fill('2099-01-05T10:00');
  sent = null;
  await post.click();
  await page.getByText('Surprise on Saturday').first().waitFor().catch(() => {});
  await page.waitForFunction(() => true);
  check(sent && sent.publishAt === new Date('2099-01-05T10:00').toISOString() && sent.text === 'Surprise on Saturday', `${label}: scheduled body was ${JSON.stringify(sent)}`);
  check(await page.getByText(/Scheduled for .*Only you can see it until then/).count() >= 1, `${label}: the scheduled line was not shown`);
  if (shots) await page.screenshot({ path: path.join(shots, `${label}-scheduled.png`), fullPage: true });
  await ctx.close();
}
await browser.close();
server.close();
if (failures.length) { console.error('FEED PHOTO CHECKS FAILED\n' + failures.join('\n')); process.exit(1); }
console.log('feed photo checks passed');
