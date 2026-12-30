import { describe, expect, it } from 'vitest';
import { clockHour12, setClockPref } from './clockPref.svelte';

describe('the clock preference every screen reads', () => {
  it('is 12-hour until set, then 24-hour, then the device', () => {
    expect(clockHour12()).toBe(true);
    setClockPref('24');
    expect(clockHour12()).toBe(false);
    setClockPref('phone');
    expect(clockHour12()).toBeUndefined();
    setClockPref('12');
    expect(clockHour12()).toBe(true);
  });
});
