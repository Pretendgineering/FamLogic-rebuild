import { afterEach, describe, expect, it, vi } from 'vitest';
import { dismissUndo, offerUndo, readUndoSeconds, runUndo, setUndoSeconds, undoBusy, undoFailure, undoOffer } from './undoBar.svelte';

afterEach(() => {
  dismissUndo();
  setUndoSeconds(8);
  vi.useRealTimers();
});

describe('the Undo bar', () => {
  it('reads the chosen time and falls back to eight seconds', () => {
    expect(readUndoSeconds('15')).toBe(15);
    expect(readUndoSeconds('30')).toBe(30);
    expect(readUndoSeconds('5')).toBe(5);
    expect(readUndoSeconds('99')).toBe(8);
    expect(readUndoSeconds(undefined)).toBe(8);
  });

  it('goes away after the chosen time and a newer action replaces an older one', () => {
    vi.useFakeTimers();
    setUndoSeconds(5);
    offerUndo('First.', async () => {});
    offerUndo('Second.', async () => {});
    expect(undoOffer()?.label).toBe('Second.');
    vi.advanceTimersByTime(4900);
    expect(undoOffer()).not.toBeNull();
    vi.advanceTimersByTime(200);
    expect(undoOffer()).toBeNull();
  });

  it('runs the undo once and clears the bar', async () => {
    const run = vi.fn(async () => {});
    offerUndo('Done.', run);
    await Promise.all([runUndo(), runUndo()]);
    expect(run).toHaveBeenCalledTimes(1);
    expect(undoOffer()).toBeNull();
    expect(undoBusy()).toBe(false);
  });

  it('says what the server said when it refuses, and does not claim it worked', async () => {
    offerUndo('Done.', async () => {
      throw new Error('That was changed by someone else.');
    });
    await runUndo();
    expect(undoFailure()).toBe('That was changed by someone else.');
    expect(undoOffer()).not.toBeNull();
  });
});
