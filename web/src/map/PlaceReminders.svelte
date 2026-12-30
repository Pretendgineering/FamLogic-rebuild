<script lang="ts">
  // My reminders for places: a note when I arrive at or leave a place. Only I see them. A leave reminder can also ask
  // "what did you buy?": the answer is a short list that goes to Pantry only when I press Add to Pantry, and nothing
  // changes before that.
  import { onMount } from 'svelte';
  import { Api, ApiError, type GroupMembership, type Place, type PlaceReminder } from '../api/client';
  import Banner from '../ui/Banner.svelte';
  import Button from '../ui/Button.svelte';
  import Card from '../ui/Card.svelte';
  import EmptyState from '../ui/EmptyState.svelte';

  let { api, group, places }: { api: Api; group: GroupMembership; places: Place[] } = $props();

  let list = $state<PlaceReminder[]>([]);
  let loaded = $state(false);
  let error = $state('');
  let note = $state('');
  let busy = $state(false);

  let placeId = $state('');
  let direction = $state<'arrive' | 'leave'>('arrive');
  let text = $state('');
  let ask = $state(false);
  let once = $state(false);

  // The shop answer: lines of name and amount, per reminder.
  let answering = $state('');
  let lines = $state<{ name: string; quantity: string; unit: string }[]>([]);

  async function load() {
    try {
      list = (await api.placeReminders(group.groupId)).reminders;
    } catch (e) {
      error = e instanceof ApiError ? e.message : 'Could not load your reminders.';
    }
    loaded = true;
  }
  onMount(() => void load());

  async function add() {
    busy = true;
    error = '';
    note = '';
    try {
      const said = text.trim() || (ask ? 'What did you buy?' : '');
      const r = await api.addPlaceReminder(group.groupId, { placeId, direction, text: said, once, ...(ask && direction === 'leave' ? { askPurchase: true } : {}) });
      list = [...list, r];
      text = '';
      ask = false;
      note = 'Reminder saved.';
    } catch (e) {
      error = e instanceof ApiError ? e.message : 'Could not save the reminder.';
    } finally {
      busy = false;
    }
  }

  async function remove(r: PlaceReminder) {
    busy = true;
    try {
      await api.removePlaceReminder(group.groupId, r.id);
      list = list.filter((x) => x.id !== r.id);
      error = '';
    } catch (e) {
      error = e instanceof ApiError ? e.message : 'Could not remove the reminder.';
    } finally {
      busy = false;
    }
  }

  function open(r: PlaceReminder) {
    answering = r.id;
    lines = [{ name: '', quantity: '1', unit: '' }];
  }

  async function addToPantry() {
    const bought = lines.filter((l) => l.name.trim()).map((l) => ({ name: l.name.trim(), quantity: Number(l.quantity), unit: l.unit.trim() || undefined }));
    if (bought.length === 0 || bought.some((l) => !(l.quantity > 0))) {
      error = 'Give each thing a name and an amount above zero.';
      return;
    }
    busy = true;
    error = '';
    try {
      await api.confirmPurchase(group.groupId, bought);
      answering = '';
      note = 'Added to Pantry.';
    } catch (e) {
      error = e instanceof ApiError ? e.message : 'Could not add to Pantry.';
    } finally {
      busy = false;
    }
  }
</script>

<Card title="My reminders">
  <section class="rem" aria-label="My place reminders">
    {#if error}<Banner kind="error">{error}</Banner>{/if}
    {#if note}<p class="quiet" role="status">{note}</p>{/if}
    {#if loaded && list.length === 0}
      <EmptyState what="No place reminders yet. Only you see the ones you add." />
    {/if}
    <ul class="plain">
      {#each list as r (r.id)}
        <li>
          <div class="row">
            <span><strong>{r.text}</strong> <span class="quiet">{r.direction === 'leave' ? 'When I leave' : 'When I arrive at'} {r.placeName || 'a place that is gone'}{r.once ? ', once' : ''}{r.done ? ', done' : ''}</span></span>
            <span class="acts">
              {#if r.askPurchase}<Button variant="secondary" onclick={() => open(r)}>What did you buy?</Button>{/if}
              <Button variant="secondary" disabled={busy} onclick={() => void remove(r)}>Remove</Button>
            </span>
          </div>
          {#if answering === r.id}
            <div class="answer" role="group" aria-label="What did you buy?">
              {#each lines as l, i (i)}
                <div class="line">
                  <label class="f">Item<input bind:value={l.name} maxlength="80" /></label>
                  <label class="f">Amount<input bind:value={l.quantity} inputmode="decimal" /></label>
                  <label class="f">Unit<input bind:value={l.unit} maxlength="20" /></label>
                </div>
              {/each}
              <div class="acts">
                <Button variant="secondary" onclick={() => (lines = [...lines, { name: '', quantity: '1', unit: '' }])}>Another item</Button>
                <Button disabled={busy} onclick={() => void addToPantry()}>Add to Pantry</Button>
                <Button variant="secondary" onclick={() => (answering = '')}>Not now</Button>
              </div>
              <p class="quiet">Nothing goes to Pantry until you press Add to Pantry.</p>
            </div>
          {/if}
        </li>
      {/each}
    </ul>

    <h3>Add a reminder</h3>
    <div class="f2">
      <label class="f">Place
        <select bind:value={placeId}>
          <option value="" disabled>Choose a place</option>
          {#each places as p (p.id)}<option value={p.id}>{p.name}</option>{/each}
        </select>
      </label>
      <label class="f">When
        <select bind:value={direction}>
          <option value="arrive">I arrive</option>
          <option value="leave">I leave</option>
        </select>
      </label>
    </div>
    {#if direction === 'leave'}
      <label class="check"><input type="checkbox" bind:checked={ask} /> Ask what I bought</label>
    {/if}
    <label class="f">Reminder<input bind:value={text} maxlength="200" placeholder={ask && direction === 'leave' ? 'What did you buy?' : ''} /></label>
    <label class="check"><input type="checkbox" bind:checked={once} /> Only once</label>
    <div class="acts"><Button disabled={busy || !placeId || (!text.trim() && !(ask && direction === 'leave'))} onclick={() => void add()}>Save reminder</Button></div>
  </section>
</Card>

<style>
  .rem { display: grid; gap: var(--s3); min-width: 0; }
  h3 { margin: var(--s3) 0 0; font-size: var(--font-card); }
  .plain { margin: 0; padding: 0; list-style: none; display: grid; gap: var(--s3); }
  .row { display: flex; flex-wrap: wrap; gap: var(--s2); align-items: center; justify-content: space-between; }
  .quiet { color: var(--c-muted); font-size: var(--font-hint); overflow-wrap: anywhere; margin: 0; }
  .f { display: grid; gap: var(--s1); min-width: 0; }
  .f input, .f select { min-height: var(--control-min); min-width: 0; }
  .f2, .line { display: grid; grid-template-columns: repeat(auto-fit, minmax(10rem, 1fr)); gap: var(--s2); }
  .answer { display: grid; gap: var(--s2); margin-top: var(--s2); }
  .check { display: flex; align-items: center; gap: var(--s2); min-height: var(--control-min); }
  .check input { width: 1.25rem; height: 1.25rem; min-height: 0; }
  .acts { display: flex; gap: var(--s2); flex-wrap: wrap; }
</style>
