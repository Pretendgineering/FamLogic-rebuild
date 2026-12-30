// Regional formats (XC-LANG, IDEA-382): which region's dates, times, numbers and week start the app uses.
// "device" follows the browser. A choice is kept in this browser and never changes what anyone has written.
// Right-to-left regions join this list with the interface languages (stage 3), once screens are laid out for them.
export type Region = { tag: string; label: string };
export const regions: Region[] = [
  { tag: 'en-US', label: 'English, United States' },
  { tag: 'en-GB', label: 'English, United Kingdom' },
  { tag: 'en-CA', label: 'English, Canada' },
  { tag: 'en-AU', label: 'English, Australia' },
  { tag: 'es-US', label: 'Spanish, United States' },
  { tag: 'es-MX', label: 'Spanish, Mexico' },
  { tag: 'fr-CA', label: 'French, Canada' },
  { tag: 'fr-FR', label: 'French, France' },
  { tag: 'de-DE', label: 'German, Germany' },
  { tag: 'pt-BR', label: 'Portuguese, Brazil' },
];
export type WeekStart = 'region' | '0' | '1' | '6';
export type LocalePrefs = { region: string; week: WeekStart };
export const defaultLocalePrefs: LocalePrefs = { region: 'device', week: 'region' };
export const LOCALE_EVENT = 'famlogic:locale';
const key = 'famlogic.locale';
type Store = Pick<Storage, 'getItem' | 'setItem'>;

export function readLocalePrefs(store: Store): LocalePrefs {
  const out = { ...defaultLocalePrefs };
  try {
    const v = JSON.parse(store.getItem(key) ?? '{}');
    if (v?.region === 'device' || regions.some((r) => r.tag === v?.region)) out.region = v.region;
    if (['region', '0', '1', '6'].includes(v?.week)) out.week = v.week;
  } catch {
    /* keep the defaults */
  }
  return out;
}
export function saveLocalePrefs(store: Store, p: LocalePrefs): void {
  store.setItem(key, JSON.stringify(p));
}

/** The locale to pass to Intl and toLocale...String: the chosen region, or undefined to follow the device. */
export function localeFor(p: LocalePrefs): string | undefined {
  return p.region === 'device' ? undefined : p.region;
}
const rtl = new Set(['ar', 'he', 'fa', 'ur']);
export function directionFor(tag: string | undefined): 'ltr' | 'rtl' {
  return tag && rtl.has(tag.split('-')[0]) ? 'rtl' : 'ltr';
}
/** First day of the week (0 Sunday, 1 Monday, 6 Saturday) for a region tag, else Monday. */
export function firstDayFor(tag: string | undefined, week: WeekStart, deviceTag: string): number {
  if (week !== 'region') return Number(week);
  try {
    const wi = (new Intl.Locale(tag ?? deviceTag) as unknown as { weekInfo?: { firstDay: number }; getWeekInfo?: () => { firstDay: number } });
    const info = wi.weekInfo ?? wi.getWeekInfo?.();
    if (info) return info.firstDay % 7;
  } catch {
    /* an older browser */
  }
  return 1;
}
