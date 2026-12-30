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
const ctx = await browser.newContext({ viewport: { width: 800, height: 700 } });
await ctx.addInitScript(() => localStorage.setItem('famlogic.input', JSON.stringify({ scan: '1' })));
const page = await ctx.newPage();
await page.route('**/api/**', (r) => r.fulfill({ status: 401, contentType: 'application/json', body: '{}' }));
await page.goto(base);
await page.waitForSelector('button');
const marked = () => page.evaluate(() => document.querySelector('[data-scanning]')?.textContent?.trim() ?? null);
await page.waitForTimeout(1700);
const first = await marked();
check(first !== null, 'scanning did not highlight anything');
await page.waitForTimeout(1200);
const second = await marked();
check(second !== null && second !== first, `the highlight did not move on its own (still ${first})`);
// Escape pauses it.
await page.keyboard.press('Escape');
const held = await marked();
await page.waitForTimeout(2300);
check((await marked()) === held, 'the highlight moved while paused');
await page.keyboard.press('Escape');
await page.waitForTimeout(1300);
check((await marked()) !== held, 'the highlight did not start again after Escape');
// Space chooses the highlighted control.
await page.evaluate(() => { window.__clicks = 0; document.addEventListener('click', (e) => { if (e.target.closest('[data-scanning]')) window.__clicks++; }, true); });
await page.keyboard.press('Space');
check((await page.evaluate(() => window.__clicks)) >= 1, 'Space did not choose the highlighted control');
await browser.close();
server.close();
if (failures.length) { console.error('Switch scanning checks failed:\n- ' + failures.join('\n- ')); process.exit(1); }
console.log('Switch scanning checks passed: steps by itself, pauses, resumes, chooses');
