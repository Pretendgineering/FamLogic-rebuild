<script lang="ts">
  // A camera event popping up over whatever the screen is showing, then going away by itself. It only
  // appears for a camera an admin turned pop-ups on for this one screen; the server decides that, and a
  // permission taken back ends it at once. The picture is fetched with the screen's own token, shown, and
  // released. Nothing is kept.
  import { onDestroy, onMount } from 'svelte';
  import type { ScreenApi } from './screenApi';
  import { pickPopup, popupWords, POPUP_ASK_SECONDS, POPUP_SECONDS } from './cameraPopup';

  let { api, suppressed = false }: { api: ScreenApi; suppressed?: boolean } = $props();

  let shown = $state<{ id: number; cameraId: string; words: string; url: string } | null>(null);
  // On a TV the remote's Select presses whatever has focus, so Close takes focus when a picture pops up.
  let closeButton = $state<HTMLButtonElement | undefined>();
  $effect(() => {
    if (shown) closeButton?.focus();
  });
  let cursor: number | undefined;
  let ask: ReturnType<typeof setInterval> | undefined;
  let away: ReturnType<typeof setTimeout> | undefined;
  let gone = false;

  function close() {
    if (away) clearTimeout(away);
    away = undefined;
    if (shown?.url) URL.revokeObjectURL(shown.url);
    shown = null;
  }

  async function check() {
    try {
      const r = await api.displayCameraEvents(cursor);
      if (gone) return;
      const first = cursor === undefined;
      cursor = r.cursor;
      if (first) return;
      const e = pickPopup(r.events, suppressed);
      if (!e) return;
      const blob = await api.cameraEventPicture(e.cameraId);
      if (gone) return;
      close();
      shown = { id: e.id, cameraId: e.cameraId, words: popupWords(e.cameraName, e.label), url: URL.createObjectURL(blob) };
      away = setTimeout(close, POPUP_SECONDS * 1000);
    } catch {
      // Not allowed any more, or the camera is off: show nothing rather than an old picture.
      close();
    }
  }

  // Going to sleep or quiet ends a pop-up at once.
  $effect(() => {
    if (suppressed) close();
  });

  onMount(() => {
    void check();
    ask = setInterval(() => void check(), POPUP_ASK_SECONDS * 1000);
  });
  onDestroy(() => {
    gone = true;
    if (ask) clearInterval(ask);
    close();
  });
</script>

{#if shown}
  <section class="popup" aria-live="assertive" aria-label="Camera">
    <img src={shown.url} alt="The latest picture from the camera" />
    <div class="row">
      <strong>{shown.words}</strong>
      <button type="button" bind:this={closeButton} onclick={close}>Close</button>
    </div>
  </section>
{/if}

<style>
  .popup { z-index: 7; position: absolute; right: var(--s3); bottom: var(--s3); width: min(46%, 560px); display: grid; gap: var(--s2); background: var(--c-surface); border: 3px solid var(--c-text); border-radius: var(--r-tile); padding: var(--s3); font-size: 1.2em; box-shadow: var(--shadow-lg); }
  img { width: 100%; max-height: 50vh; object-fit: contain; border-radius: var(--r-field); background: #000; }
  .row { display: flex; align-items: center; justify-content: space-between; gap: var(--s3); }
  strong { overflow-wrap: anywhere; }
  button { font: inherit; min-height: var(--control-min); padding: 0 var(--s3); border: 2px solid var(--c-text); border-radius: var(--r-field); background: var(--c-surface); color: var(--c-text); cursor: pointer; }
</style>
