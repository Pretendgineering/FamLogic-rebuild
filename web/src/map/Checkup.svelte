<script lang="ts">
  // The yearly privacy check-up (06F, IDEA-320): who can see what about me, in plain words, read fresh from my own settings.
  // It changes nothing itself; each line says where to change it. Finishing it quietens the reminder for a year.
  import { onMount } from 'svelte';
  import { Api, ApiError, type GroupMembership } from '../api/client';
  import Banner from '../ui/Banner.svelte';
  import Button from '../ui/Button.svelte';
  import Card from '../ui/Card.svelte';

  let { api, group, ongo }: { api: Api; group: GroupMembership; ongo: (tab: string) => void } = $props();

  type CheckUp = Awaited<ReturnType<Api['privacyCheckup']>>;
  let data = $state<CheckUp | null>(null);
  let error = $state('');
  let note = $state('');
  let busy = $state(false);

  // Only the Map screens can be reached from here; a line for another screen just names it.
  const tabFor: Record<string, string> = { 'map:sharing': 'people', 'map:zones': 'zones', 'map:history': 'history', 'map:journeys': 'journeys' };
  const screenName: Record<string, string> = { 'map:sharing': 'Sharing', 'map:zones': 'Private zones', 'map:history': 'History', 'map:journeys': 'Journeys', 'safety:contacts': 'Safety' };

  async function load() {
    try {
      data = await api.privacyCheckup(group.groupId);
    } catch (e) {
      error = e instanceof ApiError ? e.message : 'Could not load this.';
    }
  }
  onMount(() => void load());

  async function finish() {
    busy = true;
    error = '';
    try {
      data = await api.finishPrivacyCheckup(group.groupId);
      note = 'Thank you. This will be offered again in a year.';
    } catch (e) {
      error = e instanceof ApiError ? e.message : 'That did not work. Try again.';
    } finally {
      busy = false;
    }
  }
</script>

<section class="checkup" aria-label="Privacy check-up">
  {#if error}<Banner kind="error">{error}</Banner>{/if}
  {#if note}<Banner kind="success">{note}</Banner>{/if}
  {#if data}
    {#if data.due}
      <Banner kind="info">{data.lastDoneAt ? 'It has been a year since your last privacy check-up.' : 'Take a look at what you share and who can see it.'}</Banner>
    {:else}
      <p class="quiet">You finished this on {data.lastDoneAt.slice(0, 10)}. It is here whenever you want to look again.</p>
    {/if}
    {#each data.sections as sec (sec.id)}
      <Card title={sec.title}>
        <ul class="plain">
          {#each sec.items as it, i (i)}
            <li>
              <span>{it.text}</span>
              {#if it.where && tabFor[it.where]}
                <button class="linkish" onclick={() => ongo(tabFor[it.where ?? ''])}>Change in {screenName[it.where]}<span class="sr"> : {it.text}</span></button>
              {:else if it.where}
                <span class="quiet">Change in {screenName[it.where] ?? 'its own screen'}.</span>
              {/if}
            </li>
          {/each}
        </ul>
      </Card>
    {/each}
    <p class="quiet">This only reads your own choices. Nothing changes until you change it where it lives.</p>
    <div class="acts"><Button {busy} onclick={() => void finish()}>I have looked at this</Button></div>
  {:else if !error}
    <p class="quiet">Loading.</p>
  {/if}
</section>

<style>
  .checkup { display: grid; gap: var(--s3); min-width: 0; }
  .plain { margin: 0; padding: 0; list-style: none; display: grid; gap: var(--s3); }
  li { display: flex; flex-wrap: wrap; gap: var(--s1) var(--s3); align-items: baseline; justify-content: space-between; }
  .quiet { color: var(--c-muted); font-size: var(--font-hint); overflow-wrap: anywhere; margin: 0; }
  .linkish { background: none; border: 0; padding: 0; font: inherit; color: var(--c-accent); text-decoration: underline; cursor: pointer; min-block-size: 1.5rem; }
  .sr { position: absolute; width: 1px; height: 1px; overflow: hidden; clip-path: inset(50%); white-space: nowrap; }
  .acts { display: flex; gap: var(--s2); }
</style>
