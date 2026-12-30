<script lang="ts">
  // Put a copy of a picture you sent into a FamLogic album, on purpose. The album's audience is said first, because the
  // copy takes it, not the chat's. Taking it out of the album later leaves the message alone, and the other way round.
  import { onMount } from 'svelte';
  import { Api, ApiError, type Album } from '../api/client';
  import Banner from '../ui/Banner.svelte';
  import Button from '../ui/Button.svelte';
  import Dialog from '../ui/Dialog.svelte';
  import { newChangeId } from '../lib/ids';
  import { addable, albumSeenBy } from './albumAudience';

  let { api, groupId, groupName, messageId, fileId, name, onclose }: { api: Api; groupId: string; groupName: string; messageId: string; fileId: string; name: string; onclose: () => void } = $props();

  let list = $state<Album[]>([]);
  let loaded = $state(false);
  let chosen = $state('');
  let caption = $state('');
  let busy = $state(false);
  let error = $state('');
  let done = $state(false);
  const changeId = newChangeId();
  const album = $derived(list.find((a) => a.id === chosen));

  onMount(async () => {
    try {
      list = addable((await api.albums(groupId)).albums);
      if (list.length === 1) chosen = list[0].id;
    } catch (e) {
      error = e instanceof ApiError ? e.message : 'Could not load the albums.';
    } finally {
      loaded = true;
    }
  });

  async function add() {
    busy = true;
    error = '';
    try {
      await api.addChatPhotoToAlbum(groupId, messageId, fileId, chosen, caption.trim(), changeId);
      done = true;
    } catch (e) {
      error = e instanceof ApiError ? e.message : 'That did not work.';
    } finally {
      busy = false;
    }
  }
</script>

<Dialog open={true} title="Add {name || 'this picture'} to an album" {onclose}>
  {#if done}
    <Banner kind="info">Added to {album?.name}. The message stays as it is.</Banner>
  {:else if !loaded}
    <p class="quiet">Loading.</p>
  {:else if list.length === 0}
    <p class="quiet">There is no album you can add to yet. Make one under Pictures first.</p>
  {:else}
    <p class="quiet">This puts a copy in the album. It takes the album's audience, not this chat's, and nothing from the conversation goes with it. Taking it out of the album later leaves the message alone.</p>
    <label class="f">Album
      <select bind:value={chosen}>
        <option value="">Choose an album</option>
        {#each list as a (a.id)}<option value={a.id}>{a.name}</option>{/each}
      </select>
    </label>
    {#if album}<p class="seen" role="status">{albumSeenBy(album, groupName)}</p>{/if}
    <label class="f">Caption (optional)
      <input type="text" maxlength="200" bind:value={caption} />
    </label>
    {#if error}<Banner kind="error">{error}</Banner>{/if}
  {/if}
  {#snippet actions()}
    <Button variant="secondary" onclick={onclose}>{done ? 'Close' : 'Cancel'}</Button>
    {#if !done && list.length > 0}<Button {busy} disabled={chosen === ''} onclick={() => void add()}>Add to album</Button>{/if}
  {/snippet}
</Dialog>

<style>
  .quiet { color: var(--c-muted); font-size: var(--font-hint); margin: 0; }
  .f { display: grid; gap: var(--s1); font-weight: 600; }
  .seen { margin: 0; font-weight: 700; }
  select, input { font: inherit; min-height: var(--control-min); box-sizing: border-box; border: 2px solid var(--c-line); border-radius: var(--r-field); background: var(--c-surface); color: var(--c-text); padding: 0 var(--s2); }
</style>
