// How controls are reached and pressed (XC-ACCESS, input, IDEA-384): bigger targets, a thicker focus ring,
// protection from accidental double presses, and less motion. Kept in this browser, a look and a feel only:
// they never change what anyone may do.
export type Targets = 'standard' | 'larger' | 'largest';
export type FocusRing = 'standard' | 'thick';
export type Scan = 'off' | '1' | '2' | '3' | '5';
export type Input = { targets: Targets; focus: FocusRing; guard: boolean; calm: boolean; scan: Scan };
export const defaultInput: Input = { targets: 'standard', focus: 'standard', guard: false, calm: false, scan: 'off' };
export const INPUT_EVENT = 'famlogic:input';
const key = 'famlogic.input';
/** A second press of the same control within this long is taken for an accident when the guard is on. */
export const GUARD_MS = 700;

type Store = Pick<Storage, 'getItem' | 'setItem'>;
type Root = { dataset: Record<string, string | undefined> };

export function readInput(store: Store): Input {
  const out = { ...defaultInput };
  try {
    const v = JSON.parse(store.getItem(key) ?? '{}');
    if (['standard', 'larger', 'largest'].includes(v?.targets)) out.targets = v.targets;
    if (['standard', 'thick'].includes(v?.focus)) out.focus = v.focus;
    out.guard = v?.guard === true;
    out.calm = v?.calm === true;
    if (['off', '1', '2', '3', '5'].includes(v?.scan)) out.scan = v.scan;
  } catch {
    /* keep the defaults */
  }
  return out;
}
export function saveInput(store: Store, i: Input): void {
  store.setItem(key, JSON.stringify(i));
}
export function applyInput(root: Root, i: Input): void {
  root.dataset.targets = i.targets;
  root.dataset.focus = i.focus;
  root.dataset.guard = i.guard ? 'on' : 'off';
  root.dataset.motion = i.calm ? 'calm' : 'standard';
  root.dataset.scan = i.scan;
}
export const isStandardInput = (i: Input): boolean => i.targets === 'standard' && i.focus === 'standard' && !i.guard && !i.calm && i.scan === 'off';

/** True when this press repeats the last press of the same control too soon to be meant. */
export function isAccidentalRepeat(last: { el: unknown; at: number } | null, el: unknown, now: number): boolean {
  return !!last && last.el === el && now - last.at < GUARD_MS;
}

/** Listens for presses on buttons and links and swallows a quick repeat while the guard is on. Returns a stop function. */
export function startPressGuard(doc: Document, enabled: () => boolean): () => void {
  let last: { el: unknown; at: number } | null = null;
  const onClick = (e: MouseEvent) => {
    if (!enabled()) return;
    const el = (e.target as Element | null)?.closest?.('button, [role="button"], a[href], summary');
    if (!el || (el as HTMLButtonElement).disabled) return;
    const now = e.timeStamp;
    if (isAccidentalRepeat(last, el, now)) {
      e.preventDefault();
      e.stopImmediatePropagation();
      return;
    }
    last = { el, at: now };
  };
  doc.addEventListener('click', onClick, true);
  return () => doc.removeEventListener('click', onClick, true);
}
