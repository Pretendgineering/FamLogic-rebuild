<script lang="ts">
  import { Api, ApiError } from '../api/client';
  import Card from '../ui/Card.svelte';
  import Button from '../ui/Button.svelte';
  import Banner from '../ui/Banner.svelte';

  let { api }: { api: Api } = $props();

  let words = $state('');
  let text = $state('');
  let error = $state('');
  let busy = $state(false);
  let copied = $state(false);
  let saved = $state(false);

  async function make() {
    error = '';
    copied = false;
    saved = false;
    busy = true;
    try {
      text = (await api.supportReport(words.trim())).text;
    } catch (e) {
      error = e instanceof ApiError ? e.message : 'Could not make the report.';
    } finally {
      busy = false;
    }
  }

  async function copy() {
    try {
      await navigator.clipboard.writeText(text);
      copied = true;
    } catch {
      error = 'Could not copy. Select the text and copy it by hand.';
    }
  }

  function save() {
    const url = URL.createObjectURL(new Blob([text], { type: 'text/plain' }));
    const a = document.createElement('a');
    a.href = url;
    a.download = 'famlogic-report.txt';
    document.body.append(a);
    a.click();
    a.remove();
    URL.revokeObjectURL(url);
    saved = true;
  }
</script>

<Card title="Report a problem">
  <p class="quiet">
    This makes a short report of the version, your device and recent errors, with no names, messages or family records in it.
    Nothing is sent anywhere and nothing is kept: read it, then copy it or save it and share it however you like.
  </p>
  <label class="words">
    <span>What happened (optional)</span>
    <textarea rows="4" maxlength="2000" bind:value={words}></textarea>
  </label>
  {#if error}<Banner kind="error">{error}</Banner>{/if}
  <div class="acts">
    <Button busy={busy} onclick={() => void make()}>Make the report</Button>
  </div>
  {#if text}
    <h3>The report</h3>
    <pre aria-label="The report">{text}</pre>
    {#if copied}<Banner kind="info">Copied.</Banner>{/if}
    {#if saved}<Banner kind="info">The report was saved to your downloads.</Banner>{/if}
    <div class="acts">
      <Button variant="secondary" onclick={() => void copy()}>Copy</Button>
      <Button variant="secondary" onclick={save}>Save as a file</Button>
    </div>
  {/if}
</Card>

<style>
  .quiet { color: var(--c-muted); }
  .words { display: grid; gap: var(--s1); margin: var(--s3) 0; }
  .words span { font-weight: 600; }
  textarea { width: 100%; resize: vertical; }
  .acts { display: flex; flex-wrap: wrap; gap: var(--s2); margin-top: var(--s3); }
  h3 { margin: var(--s3) 0 var(--s1); }
  pre { margin: 0; padding: var(--s3); max-height: 24rem; overflow: auto; white-space: pre-wrap; overflow-wrap: anywhere; border-radius: var(--r-field); background: var(--c-surface-2); font-size: var(--font-hint); }
</style>
