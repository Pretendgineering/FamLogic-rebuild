import { describe, expect, it } from 'vitest';
import { defaultLocalePrefs, directionFor, firstDayFor, localeFor, readLocalePrefs, saveLocalePrefs } from './locale';

const memory = () => {
  const m = new Map<string, string>();
  return { getItem: (k: string) => m.get(k) ?? null, setItem: (k: string, v: string) => void m.set(k, v) };
};

describe('regional format settings', () => {
  it('start by following the device and keep what was chosen', () => {
    const s = memory();
    expect(readLocalePrefs(s)).toEqual(defaultLocalePrefs);
    saveLocalePrefs(s, { region: 'en-GB', week: '1' });
    expect(readLocalePrefs(s)).toEqual({ region: 'en-GB', week: '1' });
  });
  it('ignore a region or week day it does not know', () => {
    const s = memory();
    s.setItem('famlogic.locale', JSON.stringify({ region: 'xx-YY', week: '9' }));
    expect(readLocalePrefs(s)).toEqual(defaultLocalePrefs);
  });
  it('pass undefined to Intl when following the device', () => {
    expect(localeFor({ region: 'device', week: 'region' })).toBeUndefined();
    expect(localeFor({ region: 'de-DE', week: 'region' })).toBe('de-DE');
  });
  it('reads right to left for Arabic and Hebrew only', () => {
    expect(directionFor('ar-EG')).toBe('rtl');
    expect(directionFor('he-IL')).toBe('rtl');
    expect(directionFor('en-US')).toBe('ltr');
    expect(directionFor(undefined)).toBe('ltr');
  });
  it('takes the week start from the region unless a day is chosen', () => {
    expect(firstDayFor('en-US', 'region', 'en-GB')).toBe(0);
    expect(firstDayFor('en-GB', 'region', 'en-US')).toBe(1);
    expect(firstDayFor('en-US', '1', 'en-US')).toBe(1);
    expect(firstDayFor('en-GB', '6', 'en-GB')).toBe(6);
    expect(firstDayFor(undefined, 'region', 'en-US')).toBe(0);
  });
});
