import { describe, expect, it } from 'vitest';
import type { CalendarJob } from '../api/client';
import { holderLabel, jobActions, jobsFor } from './jobs';

const job = (o: Partial<CalendarJob>): CalendarJob => ({ id: 'j', title: 'Bring cups', done: false, ...o });

describe('event jobs', () => {
  it('keeps a repeating event\'s jobs to the date being looked at', () => {
    const list = [job({ id: 'a', occurrence: '2026-12-27T15:00:00' }), job({ id: 'b', occurrence: '2027-01-03T15:00:00' }), job({ id: 'c' })];
    expect(jobsFor(list, '2026-12-27T15:00:00').map((j) => j.id)).toEqual(['a']);
    expect(jobsFor(list, '').map((j) => j.id)).toEqual(['c']);
  });
  it('names the holder, or says the job is open', () => {
    const name = (id: string) => (id === 'm2' ? 'Casey' : 'Someone');
    expect(holderLabel(job({}), 'm1', name)).toBe('Open');
    expect(holderLabel(job({ assignee: 'm1' }), 'm1', name)).toBe('You');
    expect(holderLabel(job({ assignee: 'm2' }), 'm1', name)).toBe('Casey');
  });
  it('lets an invitee take an open job and tick their own, and an editor do anything', () => {
    expect(jobActions(job({}), 'm1', false, true)).toEqual({ take: true, giveBack: false, tick: false, edit: false });
    expect(jobActions(job({ assignee: 'm1' }), 'm1', false, true)).toEqual({ take: false, giveBack: true, tick: true, edit: false });
    expect(jobActions(job({ assignee: 'm2' }), 'm1', false, true)).toEqual({ take: false, giveBack: false, tick: false, edit: false });
    expect(jobActions(job({ assignee: 'm2' }), 'm1', true, false)).toEqual({ take: false, giveBack: true, tick: true, edit: true });
  });
});
