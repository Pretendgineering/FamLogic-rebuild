// Starting points for a new display profile (spec 06AX, Morning Board, IDEA-241). A starter is an
// ordinary profile the person then edits, duplicates and schedules like any other: it never locks
// anything and never replaces a custom layout (REQ-09). Tiles that are not on offer for a shared
// screen are left out, so a starter never asks for something the server would refuse.
import { add, type Layout } from '../home/grid';
import type { Offered } from './words';

export interface StarterTile { tile: string; size: string }
export interface Starter {
  id: string;
  label: string;
  name: string;
  note: string;
  page: { name: string; columns: number; pageRows: number };
  tiles: StarterTile[];
  timelineBar: boolean;
}

export const starters: Starter[] = [
  {
    id: 'morning-board',
    label: 'Morning Board',
    name: 'Morning Board',
    note: 'The time, today, the morning routine, the day\'s events, meals, chores and notices, with the day bar along the bottom. Change anything, or copy it for a weekend.',
    page: { name: 'Morning', columns: 6, pageRows: 4 },
    tiles: [
      { tile: 'clock', size: '2x1' },
      { tile: 'today', size: '4x2' },
      { tile: 'routines', size: '2x2' },
      { tile: 'meals', size: '2x1' },
      { tile: 'chores', size: '2x2' },
      { tile: 'board', size: '2x2' },
    ],
    timelineBar: true,
  },
];

export interface StarterPage {
  name: string;
  columns: number;
  pageRows: number;
  items: Layout['items'];
}

/** The page a starter makes from the tiles on offer, packed by the same rules as a Home layout. */
export function buildStarter(s: Starter, offered: Offered[], newId: () => string): StarterPage {
  let layout: Layout = { columns: s.page.columns, pageRows: s.page.pageRows, items: [] };
  for (const t of s.tiles) {
    const on = offered.find((o) => o.id === t.tile);
    if (!on) continue;
    const size = on.sizes.includes(t.size) ? t.size : on.sizes[0];
    if (!size) continue;
    const [w, h] = size.split('x').map(Number);
    const r = add(layout, { id: `${t.tile}-${newId()}`, tile: t.tile, w, h });
    if (r.mode !== 'refused') layout = r.layout;
  }
  return { name: s.page.name, columns: layout.columns, pageRows: layout.pageRows, items: layout.items };
}
