// Browser checks for showing events from the person's other groups on the calendar (S17 task 27): off by default, a switch that is remembered, other groups' events marked with the group name and read only, nothing shown when off. Phone and desktop width; the API is mocked.
// Browser checks for showing events from the person's other groups on the calendar (S17 task 27): off by default, a switch that is remembered, other groups' events marked with the group name and read only, nothing shown when off. Phone and desktop width; the API is mocked.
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
const shots = process.env.CALENDAR_SHOTS;
if (shots) mkdirSync(shots, { recursive: true });

const failures = [];
const check = (ok, msg) => { if (!ok) failures.push(msg); };
const launch = process.env.A11Y_CHROME ? { executablePath: process.env.A11Y_CHROME } : { channel: 'chrome' };
const browser = await chromium.launch({ ...launch, args: ['--no-sandbox'] });

const today = new Date();
const p2 = (n) => String(n).padStart(2, '0');
const day = `${today.getFullYear()}-${p2(today.getMonth() + 1)}-${p2(today.getDate())}`;
const occ = (o) => ({ eventId: o.id, calendarId: o.cal, occurrenceKey: `${day}T${o.at}:00`, title: o.title, notes: '', location: '', zone: 'UTC', start: `${day}T${o.at}:00`, end: `${day}T${o.end}:00`, allDay: false, derived: false, recurring: false, moved: false });

for (const [label, viewport] of [['phone', { width: 390, height: 844 }], ['desktop', { width: 1280, height: 900 }]]) {
  const ctx = await browser.newContext({ viewport, deviceScaleFactor: 2 });
  const page = await ctx.newPage();
  let on = false;
  let lakeCanAdd = true;
  const posted = [];
  const saved = [];
  const asked = [];
  const opened = [];
  await page.addInitScript(() => localStorage.setItem('famlogic.calendar.view', 'agenda'));
  await page.addInitScript(() => localStorage.setItem('famlogic.session', JSON.stringify({ token: 't', deviceId: 'd', accountId: 'a' })));
  await page.route('**/v1/**', (route) => {
    const u = new URL(route.request().url());
    const m = route.request().method();
    const json = (b, status = 200) => route.fulfill({ status, contentType: 'application/json', body: JSON.stringify(b) });
    if (u.pathname === '/v1/me') return json({ accountId: 'a', username: 'robin', deviceId: 'd' });
    if (u.pathname === '/v1/groups') return json({ groups: [
      { groupId: 'g1', groupName: 'Cedar', membershipId: 'm1', displayName: 'Robin', isGroupAdmin: true, archived: false, suspended: false, deletionState: '' },
      { groupId: 'g2', groupName: 'Lake', membershipId: 'm9', displayName: 'Robin', isGroupAdmin: false, archived: false, suspended: false, deletionState: '' },
      { groupId: 'g3', groupName: 'Paused', membershipId: 'm8', displayName: 'Robin', isGroupAdmin: false, archived: false, suspended: true, deletionState: '' },
    ] });
    if (u.pathname === '/v1/unread') return json({ counts: {} });
    if (u.pathname.endsWith('/open')) return route.fulfill({ status: 204 });
    if (u.pathname.endsWith('/changes')) return json({ changes: [], next: 0 });
    if (u.pathname === '/v1/groups/g1/members') return json({ members: [{ membershipId: 'm1', displayName: 'Robin', isGroupAdmin: true, suspended: false }] });
    if (u.pathname === '/v1/groups/g1/me/settings' && m === 'GET') return json({ settings: [{ key: 'calendar.other_groups', value: on }] });
    if (u.pathname === '/v1/groups/g1/me/settings/calendar.other_groups' && m === 'PUT') { on = route.request().postDataJSON().value; saved.push(on); return json({ key: 'calendar.other_groups', value: on }); }
    if (u.pathname === '/v1/groups/g1/calendars') return json({ calendars: [{ id: 'cal1', revision: 1, name: 'Family', color: 'blue', icon: '', description: '', source: '', readOnly: false, owner: 'm1', private: false, can: [], audience: { kind: 'everyone' } }] });
    if (u.pathname === '/v1/groups/g2/calendars') return json({ calendars: [{ id: 'cal9', revision: 1, name: 'Lake family', color: 'green', icon: '', description: '', source: '', readOnly: false, owner: 'm9', private: false, can: lakeCanAdd ? ['add_items'] : [], audience: { kind: 'everyone' } }] });
    if (u.pathname === '/v1/groups/g2/events/x1' && m === 'GET') { opened.push('g2'); return json({ id: 'x1', revision: 1, uid: 'x1@famlogic', calendarId: 'cal9', title: 'Soccer practice', notes: '', location: '', start: `${day}T17:00:00`, end: `${day}T18:00:00`, zone: 'UTC', allDay: false, rule: '', exDates: [], rDates: [], overrides: {}, splitFrom: '', owner: 'm9', private: false, audience: { kind: 'everyone' }, reminders: [], category: '' }); }
    if (u.pathname === '/v1/groups/g2/events' && m === 'POST') { posted.push('g2'); return json({ id: 'ex', revision: 1, uid: 'u@x', calendarId: 'cal9', title: route.request().postDataJSON().title, notes: '', location: '', category: '', start: `${day}T09:00:00`, zone: 'UTC', allDay: false, rule: '', exDates: [], rDates: [], overrides: {}, owner: 'm9', private: false, audience: { kind: 'everyone' }, reminders: [], onlyKinds: [], exceptKinds: [], can: [] }, 201); }
    if (u.pathname === '/v1/groups/g1/events' && m === 'POST') { posted.push('g1'); return route.fulfill({ status: 400, contentType: 'application/json', body: '{"error":"x"}' }); }
    if (u.pathname === '/v1/groups/g1/calendar/layers') return json({ hidden: [] });
    if (u.pathname === '/v1/groups/g1/calendar/occurrences') return json({ occurrences: [occ({ id: 'e1', cal: 'cal1', title: 'Dentist', at: '15:00', end: '16:00' })] });
    if (u.pathname === '/v1/groups/g2/calendar/occurrences') { asked.push('g2'); return json({ occurrences: [occ({ id: 'x1', cal: 'cal9', title: 'Soccer practice', at: '17:00', end: '18:00' }), { ...occ({ id: 'b1', cal: 'birthdays', title: 'Casey birthday', at: '00:00', end: '00:00' }), derived: true, allDay: true }] }); }
    if (u.pathname === '/v1/groups/g3/calendar/occurrences') { asked.push('g3'); return json({ occurrences: [] }); }
    if (u.pathname === '/v1/groups/g1/calendar/invitations') return json({ invitations: [] });
    if (u.pathname.includes('/calendar/hints')) return json({ hints: [] });
    return json({ tasks: [], events: [], occurrences: [], items: [], calendars: [], invitations: [] });
  });
  await page.goto(base + '#/calendar');
  await page.getByLabel('Also show my other groups').waitFor();
  await page.getByText('Dentist').first().waitFor();
  const sw = page.getByLabel('Also show my other groups');
  check(await sw.isChecked() === false, `${label}: the switch was on by default`);
  check(await page.getByText('Soccer practice').count() === 0 && asked.length === 0, `${label}: another group was read while the switch was off (${asked})`);
  await sw.check();
  await page.getByText('Lake: Soccer practice').first().waitFor();
  check(saved.join() === 'true', `${label}: the choice was not saved (${saved})`);
  check(asked.join() === 'g2', `${label}: asked ${asked} (a suspended group must not be read)`);
  check(await page.getByText('Casey birthday').count() === 0, `${label}: another group's birthdays showed`);
  check(await page.getByText(/Also show my other groups \(Lake\)/).count() === 1, `${label}: the groups were not named`);
  // Another group's event opens under that group: its own calendar event is read, and Close leaves it as it was.
  await page.getByText('Lake: Soccer practice').first().click();
  await page.getByRole('dialog').getByLabel('Title').waitFor();
  check(await page.getByRole('dialog').getByLabel('Title').inputValue() === 'Soccer practice' && opened.join() === 'g2', `${label}: the other group's event did not open under its own group (${opened})`);
  await page.getByRole('dialog').getByRole('button', { name: 'Close', exact: true }).click();
  check(!(await page.evaluate(() => document.documentElement.scrollWidth > window.innerWidth + 1)), `${label}: sideways scroll`);
  if (shots) await page.screenshot({ path: path.join(shots, `${label}-other-groups.png`), fullPage: true });
  // Each other group can be switched off on its own; a hidden group is not read at all.
  const lake = page.getByRole('button', { name: /Lake/ }).and(page.locator('.group-toggle'));
  check(await lake.getAttribute('aria-pressed') === 'true' && (await lake.innerText()).startsWith('Shown'), `${label}: the Lake toggle did not say it was shown`);
  const before = asked.length;
  await lake.click();
  await page.waitForFunction(() => !document.body.innerText.includes('Soccer practice'));
  check(await lake.getAttribute('aria-pressed') === 'false' && (await lake.innerText()).startsWith('Hidden'), `${label}: the Lake toggle did not say it was hidden`);
  check(asked.length === before, `${label}: a hidden group was still read`);
  if (shots) await page.screenshot({ path: path.join(shots, `${label}-group-hidden.png`), fullPage: false });
  await lake.click();
  await page.getByText('Lake: Soccer practice').first().waitFor();
  // Adding an event while other groups show: the person chooses where it goes, starting on the active group.
  await page.getByRole('button', { name: 'Add event' }).first().click();
  await page.getByLabel('Add it to').waitFor();
  check(await page.getByLabel('Add it to').inputValue() === 'g1', `${label}: the destination did not start on the active group`);
  const options = await page.getByLabel('Add it to').locator('option').allTextContents();
  check(options.join() === 'Cedar,Lake', `${label}: destination choices were ${options} (a paused group must not be offered)`);
  if (shots) await page.screenshot({ path: path.join(shots, `${label}-add-to.png`), fullPage: false });
  lakeCanAdd = false;
  await page.getByLabel('Add it to').selectOption('g2');
  await page.getByRole('dialog').getByRole('button', { name: 'Next' }).click();
  await page.getByText('You cannot add events in Lake.').waitFor();
  lakeCanAdd = true;
  await page.getByRole('dialog').getByRole('button', { name: 'Next' }).click();
  await page.getByRole('dialog').locator('select[required]').waitFor();
  check(await page.getByRole('dialog').locator('select[required]').locator('option').allTextContents().then((o) => o.join() === 'Lake family'), `${label}: the editor did not use the chosen group's calendars`);
  await page.getByRole('dialog').getByLabel('Title').fill('Pool day');
  await page.getByRole('dialog').getByRole('button', { name: 'Add event' }).click();
  await page.waitForFunction(() => !document.querySelector('dialog[open]'));
  check(posted.join() === 'g2', `${label}: the event went to ${posted} instead of only Lake`);
  // Remembered: a fresh load starts with it on, and turning it off hides them again.
  await page.reload();
  await page.getByLabel('Also show my other groups').waitFor();
  await page.getByText('Lake: Soccer practice').first().waitFor();
  check(await page.getByLabel('Also show my other groups').isChecked(), `${label}: the switch was not remembered`);
  await page.getByLabel('Also show my other groups', { exact: false }).uncheck();
  await page.waitForFunction(() => !document.body.innerText.includes('Soccer practice'));
  await ctx.close();
}
await browser.close();
server.close();
if (failures.length) { console.error('OTHER GROUPS CHECKS FAILED\n' + failures.join('\n')); process.exit(1); }
console.log('other groups checks passed');
