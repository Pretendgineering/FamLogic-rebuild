import { afterEach, describe, expect, it } from 'vitest';
import { addCatalog, plural, setLanguage, t } from './index';

afterEach(() => setLanguage('en'));

describe('interface strings', () => {
  it('give English by default and fill placeholders', () => {
    expect(t('region.title')).toBe('Region and formats');
    expect(t('region.sample', { date: 'Monday', number: '1,234' })).toBe('Looks like: Monday · 1,234');
  });
  it('use a translation where it has the key and English where it does not', () => {
    addCatalog('xx', { 'region.title': 'Zone et formes' });
    setLanguage('xx');
    expect(t('region.title')).toBe('Zone et formes');
    expect(t('region.week')).toBe('Week starts on');
  });
  it('fall back from a regional tag to its language, and to English for an unknown one', () => {
    addCatalog('xx', { 'region.title': 'Zone et formes' });
    setLanguage('xx-YY');
    expect(t('region.title')).toBe('Zone et formes');
    setLanguage('zz');
    expect(t('region.title')).toBe('Region and formats');
  });
  it('leave an unknown placeholder visible rather than blank', () => {
    expect(t('region.sample', { date: 'x' })).toBe('Looks like: x · {number}');
  });
  it('pick the plural form of the language, falling back to other', () => {
    addCatalog('xx', { 'demo.items.one': '{n} item', 'demo.items.other': '{n} items' } as never);
    setLanguage('xx');
    expect(plural('demo.items', 1)).toBe('1 item');
    expect(plural('demo.items', 3)).toBe('3 items');
    expect(plural('demo.missing', 2)).toBe('demo.missing');
  });
});
