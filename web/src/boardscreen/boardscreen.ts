import { clockHour12 } from '../lib/clockPref.svelte';
// What the Bulletin Board screen shows, kept apart so it can be tested.
import type { BoardNotice } from '../api/client';
import { appLocale } from '../lib/locale.svelte';

export const priorityLabel: Record<BoardNotice['priority'], string> = { urgent: 'Urgent', normal: 'Normal', low: 'Low' };

const rank: Record<BoardNotice['priority'], number> = { urgent: 0, normal: 1, low: 2 };

/** Pinned first, then urgent to low, then newest. The server sends this order; the tile merges several boards with it. */
export function byImportance(a: BoardNotice, b: BoardNotice): number {
  if (a.pinned !== b.pinned) return a.pinned ? -1 : 1;
  if (rank[a.priority] !== rank[b.priority]) return rank[a.priority] - rank[b.priority];
  return a.posted < b.posted ? 1 : a.posted > b.posted ? -1 : 0;
}

/** "Until 24 December", or nothing for a notice that stays. */
export function untilText(expires: string | undefined): string {
  if (!expires) return '';
  return `Until ${new Date(expires).toLocaleDateString(appLocale(), { day: 'numeric', month: 'long' })}`;
}

/** A board's audience in plain words. */
export function audienceText(b: { private: boolean; audience: { kind: string } }): string {
  if (b.private) return 'Only me';
  return b.audience.kind === 'everyone' ? 'Everyone in the group' : 'Chosen people';
}

/** What a scheduled notice says in place of its time: only its author sees it until then. */
export function scheduledNoticeLine(at: string): string {
  const d = new Date(at);
  return `Scheduled for ${d.toLocaleDateString(appLocale(), { weekday: 'short', day: 'numeric', month: 'short' })}, ${d.toLocaleTimeString(appLocale(), { hour: 'numeric', minute: '2-digit', hour12: clockHour12() })}. Only you can see it until then`;
}
