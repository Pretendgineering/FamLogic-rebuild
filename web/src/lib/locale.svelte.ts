// The chosen regional formats, readable from any screen. Settings changes them; `appLocale()` is what
// every date, time and number call passes to Intl, so the whole app follows one choice.
import { LOCALE_EVENT, defaultLocalePrefs, directionFor, firstDayFor, localeFor, readLocalePrefs, saveLocalePrefs, type LocalePrefs } from './locale';

let prefs = $state<LocalePrefs>(typeof localStorage === 'undefined' ? defaultLocalePrefs : readLocalePrefs(localStorage));

export const appLocale = (): string | undefined => localeFor(prefs);
export const localePrefs = (): LocalePrefs => prefs;
export const appFirstDay = (): number => firstDayFor(localeFor(prefs), prefs.week, typeof navigator === 'undefined' ? 'en-US' : navigator.language);

export function setLocalePrefs(p: LocalePrefs): void {
  prefs = { ...p };
  saveLocalePrefs(localStorage, prefs);
  applyLocale();
  window.dispatchEvent(new Event(LOCALE_EVENT));
}
/** Put the language and direction on the page, so screen readers and right-to-left layout follow the choice. */
export function applyLocale(): void {
  const tag = localeFor(prefs) ?? navigator.language;
  document.documentElement.lang = tag;
  document.documentElement.dir = directionFor(tag);
}
