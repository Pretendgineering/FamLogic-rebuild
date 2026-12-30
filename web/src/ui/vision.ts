// Colours for colour vision (XC-ACCESS, IDEA-383): two palettes that keep accent, secondary and danger
// apart for the people they are named for, and black and white. Chosen on top of any theme, kept in this
// browser, and a look only: they never change what anyone may do. Colour is never the only cue anyway.
export type Vision = 'standard' | 'red-green' | 'blue-yellow' | 'mono';
export const visionIds: readonly Vision[] = ['standard', 'red-green', 'blue-yellow', 'mono'];
export const VISION_EVENT = 'famlogic:vision';
const key = 'famlogic.vision';

type Store = Pick<Storage, 'getItem' | 'setItem'>;
type Root = { dataset: Record<string, string | undefined> };

export function readVision(store: Store): Vision {
  const v = store.getItem(key);
  return (visionIds as readonly string[]).includes(v ?? '') ? (v as Vision) : 'standard';
}
export function saveVision(store: Store, v: Vision): void {
  store.setItem(key, v);
}
export function applyVision(root: Root, v: Vision): void {
  root.dataset.vision = v;
}
