// Single-switch scanning (XC-ACCESS, input, IDEA-384). One highlight steps through the page's controls
// by itself; the person presses one key (Space or Enter) or any switch that sends one, to choose it.
// Escape pauses and resumes. While a dialog is open only the dialog is scanned. It uses the page's own
// focus, so screen readers say what is highlighted, and it never changes what anyone may do.
export const CONTROLS = 'button, a[href], input:not([type="hidden"]), select, textarea, summary, [role="tab"], [tabindex="0"]';

/** The control after position i of n, wrapping round to the first. -1 starts before the first. */
export function advance(i: number, n: number): number {
  return n <= 0 ? -1 : (i + 1) % n;
}
/** After the page changes, keep the highlight on the same control when it is still there, else start again. */
export function reposition(list: unknown[], current: unknown): number {
  const at = list.indexOf(current);
  return at;
}
export const isTextEntry = (el: Element | null): boolean => {
  if (!el) return false;
  if (el.tagName === 'TEXTAREA') return true;
  if (el.tagName !== 'INPUT') return false;
  const t = (el as HTMLInputElement).type;
  return !['checkbox', 'radio', 'button', 'submit', 'reset', 'range', 'file', 'color'].includes(t);
};

function visible(el: HTMLElement): boolean {
  if ((el as HTMLButtonElement).disabled) return false;
  if (el.closest('[inert], [hidden]')) return false;
  const r = el.getBoundingClientRect();
  if (r.width === 0 || r.height === 0) return false;
  const st = getComputedStyle(el);
  return st.visibility !== 'hidden' && st.display !== 'none';
}
function targets(doc: Document): HTMLElement[] {
  const dlg = doc.querySelector('dialog[open]');
  const all = Array.from((dlg ?? doc).querySelectorAll<HTMLElement>(CONTROLS));
  return all.filter((e) => !e.classList.contains('skip') && visible(e));
}

/** Starts scanning while `seconds()` returns a number above zero. Returns a stop function. */
export function startScanner(doc: Document, seconds: () => number): () => void {
  let current: HTMLElement | null = null;
  let paused = false;
  let timer: ReturnType<typeof setInterval> | null = null;
  let every = 0;

  const mark = (el: HTMLElement | null) => {
    doc.querySelectorAll('[data-scanning]').forEach((e) => e.removeAttribute('data-scanning'));
    el?.setAttribute('data-scanning', '');
  };
  const step = () => {
    if (paused || doc.hidden) return;
    const a = doc.activeElement;
    if (isTextEntry(a) && a === current) return; // typing: leave it alone until Escape
    const list = targets(doc);
    const at = reposition(list, current);
    current = list[advance(at, list.length)] ?? null;
    mark(current);
    current?.focus({ preventScroll: false });
    current?.scrollIntoView?.({ block: 'nearest' });
  };
  const retime = () => {
    const s = seconds();
    if (s === every) return;
    every = s;
    if (timer) clearInterval(timer);
    timer = null;
    if (s > 0) timer = setInterval(step, s * 1000);
    else mark(null);
  };
  const onKey = (e: KeyboardEvent) => {
    if (seconds() <= 0) return;
    if (e.key === 'Escape' && !doc.querySelector('dialog[open]')) {
      paused = !paused;
      doc.documentElement.dataset.scanPaused = paused ? 'yes' : 'no';
      return;
    }
    if (e.key === 'Escape' && isTextEntry(doc.activeElement)) {
      (doc.activeElement as HTMLElement).blur();
      current = null;
      return;
    }
    if ((e.key === ' ' || e.key === 'Enter') && current && doc.activeElement === current && !isTextEntry(current)) {
      e.preventDefault();
      current.click();
    }
  };
  const watch = setInterval(retime, 500);
  doc.addEventListener('keydown', onKey, true);
  retime();
  return () => {
    clearInterval(watch);
    if (timer) clearInterval(timer);
    doc.removeEventListener('keydown', onKey, true);
    mark(null);
  };
}
