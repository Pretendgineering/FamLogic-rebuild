import { describe, expect, it } from 'vitest';
import { applyVision, readVision, saveVision } from './vision';

const memory = () => {
  const m = new Map<string, string>();
  return { getItem: (k: string) => m.get(k) ?? null, setItem: (k: string, v: string) => void m.set(k, v) };
};

describe('colour vision choice', () => {
  it('starts as standard and keeps what was chosen', () => {
    const s = memory();
    expect(readVision(s)).toBe('standard');
    saveVision(s, 'red-green');
    expect(readVision(s)).toBe('red-green');
  });
  it('falls back to standard for a value it does not know', () => {
    const s = memory();
    s.setItem('famlogic.vision', 'purple');
    expect(readVision(s)).toBe('standard');
  });
  it('sets one attribute on the page root', () => {
    const root = { dataset: {} as Record<string, string | undefined> };
    applyVision(root, 'mono');
    expect(root.dataset.vision).toBe('mono');
  });
});
