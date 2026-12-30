// How text is drawn, for people who read more easily one way or another (XC-ACCESS, IDEA-381).
// These choices change only how things look, never what a person may do. They are kept in this
// browser, like the view and the colours, and set as attributes on the page root for the style
// sheet (styles/reading.css) to follow.
export type ReadingFont = 'standard' | 'clear' | 'dyslexia';
export type ReadingSize = 'standard' | 'larger' | 'largest';
export type ReadingSpacing = 'standard' | 'wide' | 'wider';
export type ReadingWeight = 'standard' | 'bold';
export type ReadingAlign = 'standard' | 'left';
export type ReadingWidth = 'standard' | 'narrow';
export type Reading = { font: ReadingFont; size: ReadingSize; spacing: ReadingSpacing; weight: ReadingWeight; align: ReadingAlign; width: ReadingWidth };

export const defaultReading: Reading = { font: 'standard', size: 'standard', spacing: 'standard', weight: 'standard', align: 'standard', width: 'standard' };
const key = 'famlogic.reading';
export const READING_EVENT = 'famlogic:reading';

const allowed: { [K in keyof Reading]: readonly Reading[K][] } = {
  font: ['standard', 'clear', 'dyslexia'],
  size: ['standard', 'larger', 'largest'],
  spacing: ['standard', 'wide', 'wider'],
  weight: ['standard', 'bold'],
  align: ['standard', 'left'],
  width: ['standard', 'narrow'],
};

type Store = Pick<Storage, 'getItem' | 'setItem'>;
type Root = { dataset: Record<string, string | undefined> };

export function readReading(store: Store): Reading {
  const out: Reading = { ...defaultReading };
  try {
    const v = JSON.parse(store.getItem(key) ?? '{}');
    for (const k of Object.keys(allowed) as (keyof Reading)[]) {
      // An unknown value falls back to standard, never to a guess.
      if ((allowed[k] as readonly string[]).includes(v?.[k])) (out as Record<string, string>)[k] = v[k];
    }
  } catch {
    /* keep the defaults */
  }
  return out;
}

export function saveReading(store: Store, r: Reading): void {
  store.setItem(key, JSON.stringify(r));
}

export function applyReading(root: Root, r: Reading): void {
  root.dataset.font = r.font;
  root.dataset.size = r.size;
  root.dataset.spacing = r.spacing;
  root.dataset.weight = r.weight;
  root.dataset.align = r.align;
  root.dataset.width = r.width;
}

export const isStandard = (r: Reading): boolean => (Object.keys(defaultReading) as (keyof Reading)[]).every((k) => r[k] === defaultReading[k]);
