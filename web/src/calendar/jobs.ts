import type { CalendarJob } from '../api/client';

/** The jobs for one date: a single event's jobs have no date, a repeating event's belong to the date being looked at. */
export function jobsFor(list: CalendarJob[], occurrence: string): CalendarJob[] {
  return list.filter((j) => (j.occurrence ?? '') === occurrence);
}

/** Who holds a job, in words. */
export function holderLabel(job: CalendarJob, me: string, nameOf: (id: string) => string): string {
  if (!job.assignee) return 'Open';
  return job.assignee === me ? 'You' : nameOf(job.assignee);
}

/** What the person may do with a job: an editor anything; an invitee takes an open job, gives back and ticks their own. */
export function jobActions(job: CalendarJob, me: string, editor: boolean, invited: boolean): { take: boolean; giveBack: boolean; tick: boolean; edit: boolean } {
  const mine = job.assignee === me;
  return { take: invited && !job.assignee, giveBack: (mine && invited) || (editor && !!job.assignee), tick: mine || editor, edit: editor };
}

export const jobsNote = 'Only the people asked to this event and the people who can edit it see these jobs. No notice goes out when one is added or taken.';
