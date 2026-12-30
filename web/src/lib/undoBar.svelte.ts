// The one Undo bar (XC-UNDO). A screen offers Undo for an action that has just happened; the bar shows it for the
// person's chosen time (the "display.undo_seconds" setting) and runs the screen's undo only when the person asks.
// Undo is a new command the server checks again, never a rollback in the browser, and the bar never says more than
// what was done.

export type UndoOffer = { id: number; label: string; run: () => Promise<void> };

let seconds = $state(8);
let current = $state<UndoOffer | null>(null);
let failure = $state('');
let busy = $state(false);
let next = 1;
let timer: ReturnType<typeof setTimeout> | undefined;

export const readUndoSeconds = (value: unknown): number => {
  const n = Number(value);
  return n === 5 || n === 15 || n === 30 ? n : 8;
};
export const setUndoSeconds = (n: number): void => {
  seconds = n;
};
export const undoSeconds = (): number => seconds;

export const undoOffer = (): UndoOffer | null => current;
export const undoFailure = (): string => failure;
export const undoBusy = (): boolean => busy;

function clear() {
  if (timer) clearTimeout(timer);
  timer = undefined;
  current = null;
  failure = '';
}

// Show Undo for something just done. A newer action replaces an older offer.
export function offerUndo(label: string, run: () => Promise<void>): void {
  if (timer) clearTimeout(timer);
  failure = '';
  const offer = { id: next++, label, run };
  current = offer;
  timer = setTimeout(() => {
    if (current?.id === offer.id && !busy) clear();
  }, seconds * 1000);
}

export const dismissUndo = (): void => clear();

// Run the offered undo. When the server refuses, say so in its words and keep the bar a little longer.
export async function runUndo(): Promise<void> {
  const offer = current;
  if (!offer || busy) return;
  if (timer) clearTimeout(timer);
  busy = true;
  try {
    await offer.run();
    if (current?.id === offer.id) clear();
  } catch (e) {
    failure = e instanceof Error && e.message ? e.message : 'Could not undo that.';
    timer = setTimeout(() => {
      if (current?.id === offer.id) clear();
    }, Math.max(seconds, 8) * 1000);
  } finally {
    busy = false;
  }
}
