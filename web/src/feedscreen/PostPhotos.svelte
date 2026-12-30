<script lang="ts">
  // The pictures on a Feed post. They are fetched with the person's sign-in, so each one is read into the page
  // here; a picture that cannot be opened says so in words and the rest still show.
  import { onDestroy, onMount } from 'svelte';
  import { Api, type FeedPost } from '../api/client';

  let { api, groupId, post, who }: { api: Api; groupId: string; post: FeedPost; who: string } = $props();

  const photos = $derived(post.photos ?? []);
  let urls = $state<Record<string, string>>({});
  let failed = $state<Record<string, boolean>>({});
  const made: string[] = [];

  onMount(async () => {
    await Promise.all(
      photos.map(async (ph) => {
        try {
          const url = URL.createObjectURL(await api.feedPhoto(groupId, post.id, ph.id));
          made.push(url);
          urls = { ...urls, [ph.id]: url };
        } catch {
          failed = { ...failed, [ph.id]: true };
        }
      }),
    );
  });
  onDestroy(() => made.forEach((u) => URL.revokeObjectURL(u)));
</script>

{#if photos.length > 0}
  <ul class="pics" aria-label={`Pictures on the post by ${who}`}>
    {#each photos as ph, i (ph.id)}
      <li>
        {#if urls[ph.id]}
          <img src={urls[ph.id]} alt={`Picture ${i + 1} of ${photos.length} on the post by ${who}${ph.name ? `: ${ph.name}` : ''}`} />
        {:else if failed[ph.id]}
          <span class="quiet">Could not open picture {i + 1}.</span>
        {:else}
          <span class="quiet">Loading picture {i + 1}</span>
        {/if}
      </li>
    {/each}
  </ul>
{/if}

<style>
  .pics { margin: 0; padding: 0; list-style: none; display: flex; flex-wrap: wrap; gap: var(--s2); min-width: 0; }
  .pics li { min-width: 0; max-width: 100%; }
  img { display: block; max-width: 100%; max-height: 22rem; border-radius: var(--r-card); border: 1px solid var(--c-line); object-fit: contain; background: var(--c-surface); }
  .quiet { color: var(--c-muted); font-size: var(--font-hint); }
</style>
