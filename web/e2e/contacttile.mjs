// Browser checks for the Contact tile: it shows the chosen contact, the settings offer only the contacts the
// person can read, a press reads the contact again (so a number that was removed is not dialled), and a
// contact that is no longer shared is hidden. Phone and desktop width; the API is mocked in memory.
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
const shots = process.env.CONTACT_SHOTS;
if (shots) mkdirSync(shots, { recursive: true });

const failures = [];
const check = (ok, msg) => { if (!ok) failures.push(msg); };
const launch = process.env.A11Y_CHROME ? { executablePath: process.env.A11Y_CHROME } : { channel: 'chrome' };
const browser = await chromium.launch({ ...launch, args: ['--no-sandbox'] });

const contact = (details) => ({ id: 'c1', revision: 1, name: 'Dr Okafor', nickname: '', organization: 'Lake Vets', title: '', relationship: 'Vet', emergency: false, preferred: '', birthday: '', member: '', details, links: [], shared: true, audience: { kind: 'everyone' }, owner: 'm1', notes: '', hasNotes: false });

for (const [label, viewport] of [['phone', { width: 390, height: 844 }], ['desktop', { width: 1280, height: 900 }]]) {
  const ctx = await browser.newContext({ viewport, deviceScaleFactor: 2 });
  const page = await ctx.newPage();
  const state = { shared: true, details: [{ kind: 'phone', label: 'Clinic', value: '555 0100' }], saved: null, reads: 0 };
  await page.addInitScript(() => localStorage.setItem('famlogic.session', JSON.stringify({ token: 't', deviceId: 'd', accountId: 'a' })));
  await page.route('**/v1/**', (route) => {
    const u = new URL(route.request().url());
    const m = route.request().method();
    const json = (b, status = 200) => route.fulfill({ status, contentType: 'application/json', body: JSON.stringify(b) });
    if (u.pathname === '/v1/me') return json({ accountId: 'a', username: 'robin', deviceId: 'd' });
    if (u.pathname === '/v1/groups') return json({ groups: [{ groupId: 'g1', groupName: 'Cedar', membershipId: 'm1', displayName: 'Robin', isGroupAdmin: true, archived: false, suspended: false, deletionState: '' }] });
    if (u.pathname === '/v1/unread') return json({ counts: {} });
    if (u.pathname.endsWith('/open')) return route.fulfill({ status: 204 });
    if (u.pathname.endsWith('/changes')) return json({ changes: [], next: 0 });
    if (u.pathname === '/v1/groups/g1/home' && m === 'GET') return json({ version: 1, columns: 4, pageRows: 6, items: [{ id: 'contact-1', tile: 'contact', w: 2, h: 2, col: 0, row: 0, settings: { contact: 'c1' } }], managed: false });
    if (u.pathname === '/v1/groups/g1/home' && m === 'PUT') { state.saved = route.request().postDataJSON(); return json({ version: 2, columns: 4, pageRows: 6, items: state.saved.items, managed: false }); }
    if (u.pathname === '/v1/groups/g1/contacts') { state.reads++; return json({ contacts: state.shared ? [contact(state.details)] : [] }); }
    return json({ tasks: [], events: [], occurrences: [], items: [], members: [], calendars: [] });
  });
  await page.goto(base);
  await page.waitForSelector('section[aria-label=Home]');
  await page.getByText('Dr Okafor').first().waitFor();
  check(await page.getByRole('button', { name: 'Call Dr Okafor' }).count() === 1, `${label}: no call button`);
  check(await page.getByText('Vet').count() >= 1, `${label}: the relationship is not shown on a tall tile`);
  check(!(await page.evaluate(() => document.documentElement.scrollWidth > window.innerWidth + 1)), `${label}: sideways scroll on Home`);
  if (shots) await page.screenshot({ path: path.join(shots, `${label}-contact-tile.png`) });
  // A number that was taken off is not dialled: the press reads the contact again and says so.
  state.details = [{ kind: 'email', label: '', value: 'okafor@example.test' }];
  const before = state.reads;
  await page.getByRole('button', { name: 'Call Dr Okafor' }).click();
  await page.getByText('There is no number to call for Dr Okafor.').waitFor();
  check(state.reads > before, `${label}: the press did not read the contact again`);
  // Settings offer the contacts the person can read, and keep the chosen one.
  await page.getByRole('button', { name: 'Arrange' }).click();
  await page.getByRole('button', { name: /Settings/ }).first().click();
  const pick = page.locator('dialog[open] label:has-text("Choose a contact") select');
  await pick.waitFor();
  check((await pick.locator('option').allTextContents()).includes('Dr Okafor'), `${label}: the contact is not offered`);
  check((await pick.inputValue()) === 'c1', `${label}: the chosen contact is not selected`);
  await page.locator('dialog[open] label:has-text("One tap does") select').selectOption('text');
  await page.getByRole('button', { name: 'Save', exact: true }).click();
  await page.getByRole('button', { name: 'Done' }).click();
  const kept = state.saved?.items?.[0]?.settings ?? {};
  check(kept.contact === 'c1' && kept.action === 'text' && Object.keys(kept).length === 2, `${label}: settings were not saved: ${JSON.stringify(state.saved?.items?.[0]?.settings)}`);
  // A contact that is no longer shared is hidden, not shown stale.
  state.shared = false;
  await page.reload();
  await page.getByText('You can no longer see this contact').waitFor();
  check(await page.getByText('Dr Okafor').count() === 0, `${label}: the contact showed after it stopped being shared`);
  if (shots) await page.screenshot({ path: path.join(shots, `${label}-contact-hidden.png`) });
  await ctx.close();
}

await browser.close();
server.close();
if (failures.length) {
  console.error('contact tile browser checks failed:\n- ' + failures.join('\n- '));
  process.exit(1);
}
console.log('contact tile browser checks passed');
