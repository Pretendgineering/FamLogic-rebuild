// Interface strings (XC-LANG, IDEA-382). `t('region.title')` gives the words for the current language, or the
// English ones when a language has no entry for that key, so a half-finished translation never shows a blank.
// Family content (messages, notes, names) is never passed through here: it stays exactly as written.
import { en, type MessageKey } from './en';

export type { MessageKey };
export type Catalog = Partial<Record<MessageKey, string>>;
const catalogs: Record<string, Catalog> = { en };
let language = 'en';

/** Add a translation. Only the keys it has are used; the rest fall back to English. */
export function addCatalog(tag: string, catalog: Catalog): void {
  catalogs[tag] = catalog;
}
export function setLanguage(tag: string): void {
  language = catalogs[tag] ? tag : tag.split('-')[0] in catalogs ? tag.split('-')[0] : 'en';
}
export const currentLanguage = (): string => language;

const fill = (text: string, vars?: Record<string, string | number>): string =>
  vars ? text.replace(/\{(\w+)\}/g, (m, k: string) => (k in vars ? String(vars[k]) : m)) : text;

/** The words for a key in the current language, with {name} placeholders filled. */
export function t(key: MessageKey, vars?: Record<string, string | number>): string {
  return fill(catalogs[language]?.[key] ?? en[key], vars);
}

/** The right plural form: keys named `key.one`, `key.other` (and `.zero`, `.two`, `.few`, `.many` where a language has them). */
export function plural(key: string, n: number, vars?: Record<string, string | number>): string {
  const form = new Intl.PluralRules(language).select(n);
  const look = (k: string) => (catalogs[language] as Record<string, string> | undefined)?.[k] ?? (en as Record<string, string>)[k];
  return fill(look(`${key}.${form}`) ?? look(`${key}.other`) ?? key, { n, ...vars });
}
