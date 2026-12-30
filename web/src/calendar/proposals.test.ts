import { describe, expect, it } from 'vitest';
import { busyText, dayWindow, everyDateStart, sameLength, standing, timeText } from './proposals';

describe('proposed times', () => {
  it('says where a proposal stands for the person looking', () => {
    expect(standing({ yes: 2, no: 1, myClash: false })).toBe('2 yes, 1 no.');
    expect(standing({ yes: 0, no: 0, myVote: 'yes', myClash: true })).toBe('0 yes, 0 no. You said yes. This overlaps something on your calendar.');
  });
  it('keeps the length of the event when moving it', () => {
    expect(sameLength('2026-12-28T15:00:00', '2026-12-28T16:30:00', '2026-12-29T09:00')).toBe('2026-12-29T10:30:00');
    expect(sameLength('2026-12-28T15:00:00', '', '2026-12-29T09:00')).toBe('');
    expect(sameLength('2026-12-28', '', '2026-12-29')).toBe('');
  });
  it('names a date alone for an all-day time', () => {
    expect(timeText('2026-12-28')).not.toMatch(/\d:\d\d/);
    expect(timeText('2026-12-28T15:00:00', '2026-12-28T16:00:00')).toContain(' to ');
  });
  it('keeps the named day when every date changes time', () => {
    expect(everyDateStart('2027-01-04T15:00:00', '17:30')).toBe('2027-01-04T17:30:00');
    expect(everyDateStart('', '17:30')).toBe('');
    expect(everyDateStart('2027-01-04T15:00:00', '')).toBe('');
  });
});

describe('availability words', () => {
  it('says free when nothing is busy and never names anything', () => {
    expect(busyText([])).toBe('free all day');
    const t = busyText([{ start: '2026-12-28T17:00:00.000Z', end: '2026-12-28T18:00:00.000Z' }]);
    expect(t.startsWith('busy ')).toBe(true);
    expect(t).toContain(' to ');
  });
  it('asks about the whole local day', () => {
    const w = dayWindow('2026-12-28T15:00:00');
    expect(new Date(w.to).getTime() - new Date(w.from).getTime()).toBeGreaterThanOrEqual(23 * 3600e3);
    expect(new Date(w.to).getTime() - new Date(w.from).getTime()).toBeLessThanOrEqual(25 * 3600e3);
  });
});
