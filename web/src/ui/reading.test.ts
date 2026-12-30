import { describe, expect, it } from 'vitest';
import { applyReading, defaultReading, isStandard, readReading, saveReading } from './reading';

const memory = () => {
  const m = new Map<string, string>();
  return { getItem: (k: string) => m.get(k) ?? null, setItem: (k: string, v: string) => void m.set(k, v) };
};

describe('reading settings', () => {
  it('start as standard', () => {
    expect(readReading(memory())).toEqual(defaultReading);
    expect(isStandard(readReading(memory()))).toBe(true);
  });
  it('keep what was chosen', () => {
    const s = memory();
    saveReading(s, { ...defaultReading, font: 'dyslexia', size: 'largest', spacing: 'wider', weight: 'bold', align: 'left', width: 'narrow' });
    expect(readReading(s)).toEqual({ font: 'dyslexia', size: 'largest', spacing: 'wider', weight: 'bold', align: 'left', width: 'narrow' });
    expect(isStandard(readReading(s))).toBe(false);
  });
  it('fall back to standard for a value it does not know, one setting at a time', () => {
    const s = memory();
    s.setItem('famlogic.reading', JSON.stringify({ font: 'comic', size: 'larger', spacing: 7 }));
    expect(readReading(s)).toEqual({ ...defaultReading, size: 'larger' });
    s.setItem('famlogic.reading', 'not json');
    expect(readReading(s)).toEqual(defaultReading);
  });
  it('set one attribute on the page root for each setting', () => {
    const root = { dataset: {} as Record<string, string | undefined> };
    applyReading(root, { ...defaultReading, font: 'clear', align: 'left' });
    expect(root.dataset).toEqual({ font: 'clear', size: 'standard', spacing: 'standard', weight: 'standard', align: 'left', width: 'standard' });
  });
});
