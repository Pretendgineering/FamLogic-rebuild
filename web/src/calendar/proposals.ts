import { clockHour12 } from '../lib/clockPref.svelte';
import { appLocale } from '../lib/locale.svelte';
export type Tally = { yes: number; no: number; myVote?: 'yes' | 'no'; myClash: boolean };

/** "Mon 28 Dec, 5:00 PM to 6:00 PM" from wall-clock values, or the date alone for an all-day time. */
export function timeText(start: string, end?: string): string {
  const day = (v: string) => new Date(v.length === 10 ? `${v}T00:00:00` : v);
  const s = day(start);
  const d = s.toLocaleDateString(appLocale(), { weekday: 'short', day: 'numeric', month: 'short' });
  if (start.length === 10) return d;
  const t = (x: Date) => x.toLocaleTimeString(appLocale(), { hour: 'numeric', minute: '2-digit', hour12: clockHour12() });
  return end && end.length > 10 ? `${d}, ${t(s)} to ${t(day(end))}` : `${d}, ${t(s)}`;
}

/** One plain line on how a proposal stands for the person looking. */
export function standing(t: Tally): string {
  const parts = [`${t.yes} yes, ${t.no} no`];
  if (t.myVote) parts.push(`You said ${t.myVote}`);
  if (t.myClash) parts.push('This overlaps something on your calendar');
  return parts.join('. ') + '.';
}

/** The end of a proposal when only a start and a length are known: same length as before. */
export function sameLength(oldStart: string, oldEnd: string, newStart: string): string {
  if (!oldEnd || oldStart.length === 10 || newStart.length === 10) return '';
  const ms = new Date(oldEnd).getTime() - new Date(oldStart).getTime();
  if (!(ms > 0)) return '';
  const e = new Date(new Date(newStart).getTime() + ms);
  const p = (n: number) => String(n).padStart(2, '0');
  return `${e.getFullYear()}-${p(e.getMonth() + 1)}-${p(e.getDate())}T${p(e.getHours())}:${p(e.getMinutes())}:00`;
}

/** The proposed start for "every date": the named date at a new time of day (HH:MM from a time input). */
export function everyDateStart(occurrence: string, time: string): string {
  if (!occurrence || occurrence.length < 10 || !/^\d\d:\d\d$/.test(time)) return '';
  return `${occurrence.slice(0, 10)}T${time}:00`;
}

/** One person's day in plain words from their busy stretches: "busy 5:00 PM to 7:00 PM, 9:00 PM to 10:00 PM" or "free all day". Never says with what. */
export function busyText(busy: { start: string; end: string }[]): string {
  if (busy.length === 0) return 'free all day';
  const t = (v: string) => new Date(v).toLocaleTimeString(appLocale(), { hour: 'numeric', minute: '2-digit', hour12: clockHour12() });
  return 'busy ' + busy.map((b) => `${t(b.start)} to ${t(b.end)}`).join(', ');
}

/** The whole local day of a wall-clock start, as the two instants to ask about. */
export function dayWindow(start: string): { from: string; to: string } {
  const d = new Date(start.length === 10 ? `${start}T00:00:00` : start);
  const from = new Date(d.getFullYear(), d.getMonth(), d.getDate());
  const to = new Date(d.getFullYear(), d.getMonth(), d.getDate() + 1);
  return { from: from.toISOString(), to: to.toISOString() };
}
