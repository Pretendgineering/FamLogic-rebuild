import { describe, expect, it } from 'vitest';
import { markFor, statusLabel } from './attendance';

const list = [
  { member: 'm2', occurrence: '', status: 'came' as const },
  { member: 'm3', occurrence: '2026-12-14T09:00:00', status: 'did_not_come' as const },
];

describe('attendance marks', () => {
  it('finds the mark for one person at one date', () => {
    expect(markFor(list, 'm2', '')).toBe('came');
    expect(markFor(list, 'm3', '2026-12-14T09:00:00')).toBe('did_not_come');
  });
  it('is empty when nothing is noted, and does not mix up dates', () => {
    expect(markFor(list, 'm2', '2026-12-14T09:00:00')).toBe('');
    expect(markFor(list, 'm9', '')).toBe('');
  });
  it('has plain labels', () => {
    expect(statusLabel.came).toBe('Came');
    expect(statusLabel.did_not_come).toBe('Did not come');
  });
});
