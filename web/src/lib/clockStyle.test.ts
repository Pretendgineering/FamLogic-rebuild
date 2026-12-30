import { describe, expect, it } from 'vitest';
import { hour12For, hour24For, readClockStyle } from './clockStyle';

describe('clock style', () => {
  it('reads 24 and phone, and anything else is the 12-hour clock as before', () => {
    expect(readClockStyle('12')).toBe('12');
    expect(readClockStyle('24')).toBe('24');
    expect(readClockStyle('phone')).toBe('phone');
    expect(readClockStyle(undefined)).toBe('12');
    expect(readClockStyle('13')).toBe('12');
  });
  it('gives hour12 for Intl, and leaves the phone to decide', () => {
    expect(hour12For('12')).toBe(true);
    expect(hour12For('24')).toBe(false);
    expect(hour12For('phone')).toBeUndefined();
  });
  it('lets a tile keep its own choice', () => {
    expect(hour24For('24', false, false)).toBe(false);
    expect(hour24For('12', true, false)).toBe(true);
    expect(hour24For('24', undefined, false)).toBe(true);
    expect(hour24For('12', undefined, true)).toBe(false);
    expect(hour24For('phone', undefined, true)).toBe(true);
    expect(hour24For('phone', undefined, false)).toBe(false);
  });
});
