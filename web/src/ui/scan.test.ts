import { describe, expect, it } from 'vitest';
import { advance, reposition } from './scan';

describe('scanning order', () => {
  it('steps on and wraps round', () => {
    expect(advance(-1, 3)).toBe(0);
    expect(advance(0, 3)).toBe(1);
    expect(advance(2, 3)).toBe(0);
  });
  it('has nothing to step to on an empty page', () => {
    expect(advance(0, 0)).toBe(-1);
  });
  it('keeps its place when the control is still there and starts over when it is not', () => {
    const a = {};
    const b = {};
    expect(reposition([a, b], b)).toBe(1);
    expect(reposition([a], b)).toBe(-1);
    expect(reposition([a], null)).toBe(-1);
  });
});
