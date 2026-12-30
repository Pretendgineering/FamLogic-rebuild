import { describe, expect, it } from 'vitest';
import { plan, tileUrl, TILE } from './tiles';

describe('map pictures', () => {
  it('fills in the tile address', () => {
    expect(tileUrl('https://t.example/{z}/{x}/{y}.png', 3, 4, 5)).toBe('https://t.example/3/4/5.png');
  });
  it('puts a single point in the middle of the block at a close zoom', () => {
    const p = plan([{ lat: 10, lng: 20, label: 'Home' }])!;
    expect(p.zoom).toBe(16);
    expect(p.tiles).toHaveLength(9);
    expect(p.pins[0].left).toBeGreaterThanOrEqual(TILE);
    expect(p.pins[0].left).toBeLessThan(TILE * 2);
    expect(p.pins[0].top).toBeGreaterThanOrEqual(TILE);
    expect(p.pins[0].top).toBeLessThan(TILE * 2);
  });
  it('zooms out until every point is inside the block', () => {
    const p = plan([{ lat: 10, lng: 20, label: 'A' }, { lat: 10.5, lng: 20.5, label: 'B' }])!;
    expect(p.zoom).toBeLessThan(16);
    for (const pin of p.pins) {
      expect(pin.left).toBeGreaterThan(0);
      expect(pin.left).toBeLessThan(p.size);
      expect(pin.top).toBeGreaterThan(0);
      expect(pin.top).toBeLessThan(p.size);
    }
  });
  it('has nothing to show without points', () => {
    expect(plan([])).toBeNull();
  });
});

describe('a route on the picture', () => {
  const path = [
    { lat: 10, lng: 20, label: '08:00 UTC' },
    { lat: 10.01, lng: 20.01, label: '08:10 UTC' },
    { lat: 10.02, lng: 20.0, label: '08:20 UTC' },
  ];
  it('fits the whole route and gives one trail point per reading', () => {
    const p = plan([], path)!;
    expect(p.pins).toHaveLength(0);
    expect(p.trail).toHaveLength(3);
    for (const t of p.trail) {
      expect(t.left).toBeGreaterThanOrEqual(0);
      expect(t.left).toBeLessThanOrEqual(TILE * 3);
      expect(t.top).toBeGreaterThanOrEqual(0);
      expect(t.top).toBeLessThanOrEqual(TILE * 3);
    }
    expect(p.trail[0].label).toBe('08:00 UTC');
  });
  it('is the same as before when there is no route', () => {
    expect(plan([{ lat: 10, lng: 20, label: 'A' }])!.trail).toEqual([]);
  });
});
