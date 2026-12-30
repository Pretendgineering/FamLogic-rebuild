<script lang="ts">
  // The family's parent PIN: one per group, set by a Group Admin. A grown-up types it on a child's tablet or a
  // shared screen to unlock that device's settings for a few minutes. It signs no one in and shows no one's data,
  // and it is never shown again after it is set.
  import { onMount } from 'svelte';
  import { ApiError, type Api, type GroupMembership } from '../api/client';
  import Banner from '../ui/Banner.svelte';
  import Button from '../ui/Button.svelte';

  let { api, group }: { api: Api; group: GroupMembership } = $props();
  let set = $state<boolean | null>(null);
  let pin = $state('');
  let error = $state('');
  let busy = $state(false);

  onMount(async () => {
    try {
      set = (await api.parentPin(group.groupId)).set;
    } catch {
      set = null;
    }
  });

  async function save() {
    busy = true;
    try {
      set = (await api.setParentPin(group.groupId, pin)).set;
      pin = '';
      error = '';
    } catch (e) {
      error = e instanceof ApiError ? e.message : 'Could not save the parent PIN.';
    } finally {
      busy = false;
    }
  }

  async function remove() {
    busy = true;
    try {
      set = (await api.clearParentPin(group.groupId)).set;
      error = '';
    } catch (e) {
      error = e instanceof ApiError ? e.message : 'Could not remove the parent PIN.';
    } finally {
      busy = false;
    }
  }
</script>

{#if group.isGroupAdmin && set !== null}
  <section class="pin" aria-label="Parent PIN">
    <h2>Parent PIN</h2>
    <p class="quiet">A grown-up types this on a child's tablet or a shared screen to open its settings for a few minutes. It signs nobody in. {set ? 'A parent PIN is set.' : 'No parent PIN is set, so only a Group Admin signed in on the device can open its settings.'}</p>
    {#if error}<Banner kind="error">{error}</Banner>{/if}
    <form onsubmit={(e) => { e.preventDefault(); void save(); }}>
      <label class="f">{set ? 'New parent PIN' : 'Parent PIN'} (4 to 8 digits)
        <input type="password" inputmode="numeric" autocomplete="off" maxlength="8" bind:value={pin} />
      </label>
      <div class="acts">
        <Button type="submit" disabled={pin.length < 4} {busy}>{set ? 'Change the parent PIN' : 'Set the parent PIN'}</Button>
        {#if set}<Button variant="secondary" {busy} onclick={() => void remove()}>Remove the parent PIN</Button>{/if}
      </div>
    </form>
  </section>
{/if}

<style>
  .pin { display: grid; gap: var(--s3); min-width: 0; }
  h2 { margin: 0; font-size: var(--font-title); }
  .quiet { color: var(--c-muted); font-size: var(--font-hint); margin: 0; }
  .f { display: grid; gap: var(--s1); min-width: 0; }
  .acts { display: flex; gap: var(--s2); flex-wrap: wrap; margin-top: var(--s2); }
  form { display: grid; gap: var(--s2); }
  input { font: inherit; min-height: var(--control-min); width: 100%; box-sizing: border-box; border: 2px solid var(--c-line); border-radius: var(--r-field); background: var(--c-surface); color: var(--c-text); padding: 0 var(--s2); }
</style>
