// The schedules a checklist reset offers, as the rules the server keeps (06V). Anything else the server holds is shown as a custom schedule.
export type ResetPlan = { freq: 'daily' | 'weekly' | 'monthly'; day: string; monthDay: number; time: string };

export const weekdays: { id: string; label: string }[] = [
  { id: 'MO', label: 'Monday' }, { id: 'TU', label: 'Tuesday' }, { id: 'WE', label: 'Wednesday' }, { id: 'TH', label: 'Thursday' },
  { id: 'FR', label: 'Friday' }, { id: 'SA', label: 'Saturday' }, { id: 'SU', label: 'Sunday' },
];

export function ruleFor(p: ResetPlan): string {
  if (p.freq === 'daily') return 'FREQ=DAILY';
  if (p.freq === 'weekly') return `FREQ=WEEKLY;BYDAY=${p.day}`;
  return `FREQ=MONTHLY;BYMONTHDAY=${Math.min(28, Math.max(1, Math.round(p.monthDay)))}`;
}

// startFor is the first local time the schedule counts from: today at the chosen time, so it never reaches back.
export function startFor(time: string, today: Date): string {
  const d = `${today.getFullYear()}-${String(today.getMonth() + 1).padStart(2, '0')}-${String(today.getDate()).padStart(2, '0')}`;
  return `${d}T${time || '07:00'}:00`;
}

// planFrom reads a stored rule and start back into the form, or null for a rule the form does not make.
export function planFrom(rule: string, start: string): ResetPlan | null {
  const time = /T(\d\d:\d\d)/.exec(start)?.[1] ?? '07:00';
  if (rule === 'FREQ=DAILY') return { freq: 'daily', day: 'SA', monthDay: 1, time };
  const w = /^FREQ=WEEKLY;BYDAY=(MO|TU|WE|TH|FR|SA|SU)$/.exec(rule);
  if (w) return { freq: 'weekly', day: w[1], monthDay: 1, time };
  const m = /^FREQ=MONTHLY;BYMONTHDAY=(\d{1,2})$/.exec(rule);
  if (m) return { freq: 'monthly', day: 'SA', monthDay: Number(m[1]), time };
  return null;
}

export function describePlan(p: ResetPlan | null): string {
  if (!p) return 'on a custom schedule';
  if (p.freq === 'daily') return `every day at ${p.time}`;
  if (p.freq === 'weekly') return `every ${weekdays.find((x) => x.id === p.day)?.label ?? p.day} at ${p.time}`;
  return `on day ${p.monthDay} of each month at ${p.time}`;
}
