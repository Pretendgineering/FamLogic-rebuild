import { describe, expect, it } from 'vitest';
import catalog from '../home/catalog.gen.json';
import { buildStarter, starters } from './starters';
import { placeable, type Offered } from './words';

const offered = (catalog.tiles as Offered[]).filter(placeable);
let n = 0;
const id = () => String(++n);

describe('display starters', () => {
  const morning = starters.find((s) => s.id === 'morning-board')!;
  it('Morning Board fills its page with tiles a shared screen can show, none overlapping', () => {
    const p = buildStarter(morning, offered, id);
    expect(p.items.map((i) => i.tile)).toEqual(['clock', 'today', 'routines', 'meals', 'chores', 'board']);
    const taken = new Set<string>();
    for (const i of p.items) {
      expect(offered.find((o) => o.id === i.tile)!.sizes).toContain(`${i.w}x${i.h}`);
      for (let c = i.col; c < i.col + i.w; c++) for (let r = i.row; r < i.row + i.h; r++) {
        expect(taken.has(`${c},${r}`)).toBe(false);
        taken.add(`${c},${r}`);
      }
    }
  });
  it('leaves out a tile that is not on offer instead of asking for it', () => {
    const p = buildStarter(morning, offered.filter((o) => o.id !== 'routines'), id);
    expect(p.items.map((i) => i.tile)).not.toContain('routines');
    expect(p.items.length).toBe(5);
  });
  it('uses only tiles the server allows on a screen', () => {
    for (const t of morning.tiles) expect(offered.some((o) => o.id === t.tile)).toBe(true);
  });
});
