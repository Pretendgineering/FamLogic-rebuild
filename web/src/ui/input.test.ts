import { describe, expect, it } from 'vitest';
import { GUARD_MS, applyInput, defaultInput, isAccidentalRepeat, isStandardInput, readInput, saveInput } from './input';

const memory = () => {
  const m = new Map<string, string>();
  return { getItem: (k: string) => m.get(k) ?? null, setItem: (k: string, v: string) => void m.set(k, v) };
};

describe('input settings', () => {
  it('start as standard and keep what was chosen', () => {
    const s = memory();
    expect(readInput(s)).toEqual(defaultInput);
    saveInput(s, { targets: 'largest', focus: 'thick', guard: true, calm: true, scan: '3' });
    expect(readInput(s)).toEqual({ targets: 'largest', focus: 'thick', guard: true, calm: true, scan: '3' });
    expect(isStandardInput(readInput(s))).toBe(false);
  });
  it('fall back to standard for a value it does not know', () => {
    const s = memory();
    s.setItem('famlogic.input', JSON.stringify({ targets: 'huge', focus: 4, guard: 'yes' }));
    expect(readInput(s)).toEqual(defaultInput);
  });
  it('set one attribute on the page root for each setting', () => {
    const root = { dataset: {} as Record<string, string | undefined> };
    applyInput(root, { targets: 'larger', focus: 'thick', guard: true, calm: false, scan: '2' });
    expect(root.dataset).toEqual({ targets: 'larger', focus: 'thick', guard: 'on', motion: 'standard', scan: '2' });
  });
});

describe('the double-press guard', () => {
  const a = {};
  const b = {};
  it('takes a quick second press of the same control for an accident', () => {
    expect(isAccidentalRepeat({ el: a, at: 1000 }, a, 1000 + GUARD_MS - 1)).toBe(true);
  });
  it('lets a later press, another control or a first press through', () => {
    expect(isAccidentalRepeat({ el: a, at: 1000 }, a, 1000 + GUARD_MS)).toBe(false);
    expect(isAccidentalRepeat({ el: a, at: 1000 }, b, 1100)).toBe(false);
    expect(isAccidentalRepeat(null, a, 1000)).toBe(false);
  });
});
