<script lang="ts">
  // One person or business from the contacts on Home, with one button to call or text them. The number is
  // never kept in the tile: it is read again when the button is pressed, so a contact that is no longer
  // shared, or a number that was removed, can no longer be called from here.
  import { onMount, untrack } from 'svelte';
  import type { Api, Contact } from '../../api/client';
  import Avatar from '../../profiles/Avatar.svelte';
  import TileHead from './TileHead.svelte';
  import { dialAddress } from '../contactTile';

  let { api, groupId, contact, action = 'call', empty, denied, refresh = 0, title = 'Contact', h = 1 }: { title?: string; api: Api; groupId: string; contact: string; action?: string; empty: string; denied: string; refresh?: number; h?: number } = $props();

  let info = $state<Contact | null>(null);
  let phase = $state<'loading' | 'ok' | 'gone'>('loading');
  let busy = $state(false);
  let note = $state('');
  const texting = $derived(action === 'text');

  async function read(): Promise<Contact | null> {
    try {
      return (await api.contacts(groupId)).contacts.find((c) => c.id === contact) ?? null;
    } catch {
      return null;
    }
  }
  async function load() {
    if (!contact) return;
    info = await read();
    phase = info ? 'ok' : 'gone';
  }
  onMount(() => void load());
  let seen = untrack(() => refresh);
  $effect(() => {
    if (refresh !== seen) {
      seen = refresh;
      void load();
    }
  });

  async function press() {
    if (busy) return;
    busy = true;
    note = '';
    const fresh = await read();
    info = fresh;
    if (!fresh) {
      phase = 'gone';
    } else {
      const to = dialAddress(fresh, texting ? 'text' : 'call');
      if (!to) note = `There is no number to ${texting ? 'text' : 'call'} for ${fresh.name}.`;
      else window.location.href = to;
    }
    busy = false;
  }
</script>

<TileHead id="contact" {title} />
{#if !contact}
  <p class="quiet">{empty}</p>
{:else if phase === 'loading'}
  <p class="quiet">Loading</p>
{:else if phase === 'gone' || !info}
  <p class="quiet">{denied}</p>
{:else}
  <div class="who">
    <Avatar {api} {groupId} profile={{ photo: info.photo ?? '', color: '', emoji: '', name: info.name, preferredName: info.nickname }} size={h >= 2 ? 3.5 : 2.5} />
    <div class="text">
      <strong>{info.nickname || info.name}</strong>
      {#if h >= 2 && info.relationship}<span class="quiet">{info.relationship}</span>{/if}
    </div>
  </div>
  <button type="button" disabled={busy} aria-busy={busy} onclick={() => void press()}>{texting ? 'Text' : 'Call'} {info.nickname || info.name}</button>
  {#if note}<p class="quiet" role="status">{note}</p>{/if}
{/if}

<style>
  .who { display: flex; align-items: center; gap: var(--s2); min-width: 0; margin-bottom: var(--s2); }
  .text { display: grid; min-width: 0; }
  strong { overflow-wrap: anywhere; }
  .quiet { margin: 0; color: var(--c-muted); font-size: var(--font-hint); overflow-wrap: anywhere; }
  button {
    font: inherit;
    width: 100%;
    min-height: var(--control-min);
    border: 2px solid var(--c-line);
    border-radius: var(--r-field);
    background: var(--c-surface);
    color: var(--c-text);
    cursor: pointer;
  }
</style>
