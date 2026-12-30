<script lang="ts">
  import Button from './Button.svelte';
  import { undoOffer, undoFailure, undoBusy, runUndo, dismissUndo } from '../lib/undoBar.svelte';

  // Ctrl or Cmd with Z takes back the offered action, unless the person is typing somewhere.
  function key(e: KeyboardEvent) {
    if (!undoOffer() || !(e.ctrlKey || e.metaKey) || e.shiftKey || e.key.toLowerCase() !== 'z') return;
    const t = e.target as HTMLElement | null;
    if (t && (t.isContentEditable || /^(input|textarea|select)$/i.test(t.tagName))) return;
    e.preventDefault();
    void runUndo();
  }
</script>

<svelte:window onkeydown={key} />

{#if undoOffer()}
  <div class="bar" role="status" aria-live="polite">
    <span class="msg">{undoFailure() || undoOffer()?.label}</span>
    {#if !undoFailure()}<Button variant="secondary" busy={undoBusy()} onclick={() => void runUndo()}>Undo</Button>{/if}
    <button class="x" aria-label="Close Undo" onclick={dismissUndo}>&times;</button>
  </div>
{/if}

<style>
  .bar {
    position: fixed;
    left: 50%;
    transform: translateX(-50%);
    bottom: calc(var(--s4) + env(safe-area-inset-bottom, 0px));
    z-index: 60;
    display: flex;
    align-items: center;
    gap: var(--s3);
    max-width: min(32rem, calc(100vw - 2rem));
    padding: var(--s2) var(--s3);
    background: var(--c-surface);
    color: var(--c-text);
    border: 1px solid var(--c-line);
    border-radius: var(--r-card);
    box-shadow: var(--shadow);
  }
  .msg { flex: 1; overflow-wrap: anywhere; }
  .x {
    background: none;
    border: 0;
    color: inherit;
    font-size: 1.25rem;
    min-width: 2.75rem;
    min-height: 2.75rem;
    cursor: pointer;
  }
</style>
