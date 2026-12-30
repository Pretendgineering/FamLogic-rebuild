import { describe, expect, it } from 'vitest';
import { describePlan, planFrom, ruleFor, startFor } from './resetRule';

describe('checklist reset rules', () => {
  it('writes and reads back the three offered schedules', () => {
    for (const p of [
      { freq: 'daily', day: 'SA', monthDay: 1, time: '06:30' },
      { freq: 'weekly', day: 'FR', monthDay: 1, time: '18:00' },
      { freq: 'monthly', day: 'SA', monthDay: 15, time: '07:00' },
    ] as const) {
      const back = planFrom(ruleFor(p), startFor(p.time, new Date(2026, 11, 30)));
      expect(back).toEqual(p);
    }
  });
  it('keeps a month day inside every month', () => {
    expect(ruleFor({ freq: 'monthly', day: 'SA', monthDay: 31, time: '07:00' })).toBe('FREQ=MONTHLY;BYMONTHDAY=28');
  });
  it('shows a rule it did not make as custom', () => {
    expect(planFrom('FREQ=YEARLY', '2026-12-30T07:00:00')).toBeNull();
    expect(describePlan(null)).toBe('on a custom schedule');
  });
  it('starts today at the chosen time', () => {
    expect(startFor('07:15', new Date(2026, 11, 3))).toBe('2026-12-03T07:15:00');
  });
  it('says it in words', () => {
    expect(describePlan({ freq: 'weekly', day: 'SA', monthDay: 1, time: '07:00' })).toBe('every Saturday at 07:00');
  });
});
