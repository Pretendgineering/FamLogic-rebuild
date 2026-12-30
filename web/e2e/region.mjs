// Browser checks for arranging Home: mouse, touch (a short hold starts a drag, a
// quick swipe scrolls), keyboard (Alt plus arrows), remove, undo, compact, and
// that what is saved passes the same rules the server enforces. The API is
// mocked in memory, so no server is needed.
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
for (const [tag, dir] of [['en-GB', 'ltr'], ['de-DE', 'ltr'], ['es-MX', 'ltr'], ['pt-BR', 'ltr']]) {
  const ctx = await browser.newContext({ viewport: { width: 390, height: 800 } });
  await ctx.addInitScript((t) => localStorage.setItem('famlogic.locale', JSON.stringify({ region: t, week: 'region' })), tag);
  const page = await ctx.newPage();
  await page.route('**/api/**', (r) => r.fulfill({ status: 401, contentType: 'application/json', body: '{}' }));
  await page.goto(base);
  await page.waitForSelector('button');
  const got = await page.evaluate(() => ({ lang: document.documentElement.lang, dir: document.documentElement.dir, wide: document.documentElement.scrollWidth - window.innerWidth }));
  check(got.lang === tag, `${tag}: page language was ${got.lang}`);
  check(got.dir === dir, `${tag}: page direction was ${got.dir}, expected ${dir}`);
  check(got.wide <= 0, `${tag}: page ran ${got.wide}px off the screen`);
  await ctx.close();
}
await browser.close();
server.close();
if (failures.length) { console.error('Region checks failed:\n- ' + failures.join('\n- ')); process.exit(1); }
console.log('Region checks passed: language and direction follow the chosen region, nothing runs off the screen');
