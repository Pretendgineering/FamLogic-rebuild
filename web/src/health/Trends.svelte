<script lang="ts">
  // Trends over time from a person's own entries: a line for each measurement, and bars for water by day and
  // sleep by night. Only the person who kept the entries sees them.
  import { onMount } from 'svelte';
  import { Api, ApiError, type GroupMembership, type HealthEntry, type HealthGoal } from '../api/client';
  import Banner from '../ui/Banner.svelte';
  import EmptyState from '../ui/EmptyState.svelte';
  import Trend from './Trend.svelte';
  import Button from '../ui/Button.svelte';
  import { goalDays, measureChart, measureOptions, sleepChart, waterChart } from './trends';

  let { api, group, refresh = 0 }: { api: Api; group: GroupMembership; refresh?: number } = $props();

  let entries = $state<HealthEntry[]>([]);
  let loaded = $state(false);
  let error = $state('');
  let pick = $state('');
  let goals = $state<HealthGoal[]>([]);
  let goalTarget = $state('');
  let goalUnit = $state('');
  let goalError = $state('');

  async function load() {
    try {
      entries = (await api.healthEntries(group.groupId, { limit: 500 })).entries;
      error = '';
    } catch (e) {
      error = e instanceof ApiError ? e.message : 'Could not load your entries.';
    } finally {
      loaded = true;
    }
  }
  async function loadGoals() {
    try {
      goals = (await api.healthGoals(group.groupId)).goals;
    } catch {
      goals = [];
    }
  }
  onMount(() => {
    void load();
    void loadGoals();
  });
  $effect(() => {
    void refresh;
    void load();
  });

  const options = $derived([
    ...measureOptions(entries),
    ...(waterChart(entries) ? [{ id: 'water', label: 'Water a day' }] : []),
    ...(sleepChart(entries) ? [{ id: 'sleep', label: 'Sleep a night' }] : []),
  ]);
  const current = $derived(options.some((o) => o.id === pick) ? pick : (options[0]?.id ?? ''));
  const chart = $derived(!current ? null : current === 'water' ? waterChart(entries) : current === 'sleep' ? sleepChart(entries) : measureChart(entries, current));
  const goal = $derived(goals.find((g) => g.kind === current));
  const goalText = $derived.by(() => {
    if (!goal || !chart) return '';
    const d = goalDays(chart, goal);
    const what = current === 'sleep' ? 'a night' : 'a day';
    return `Your goal: ${goal.target} ${goal.unit} ${what}.${d ? ` Reached on ${d.met} of the last ${d.of} days.` : ''}`;
  });
  $effect(() => {
    goalTarget = goal?.target ?? '';
    goalUnit = goal?.unit ?? chart?.unit ?? '';
    goalError = '';
  });
  async function saveGoal() {
    goalError = '';
    try {
      await api.setHealthGoal(group.groupId, current as 'water' | 'sleep', goalTarget, goalUnit);
      await loadGoals();
    } catch (e) {
      goalError = e instanceof ApiError ? e.message : 'Could not save your goal.';
    }
  }
  async function clearGoal() {
    goalError = '';
    try {
      await api.clearHealthGoal(group.groupId, current as 'water' | 'sleep');
      await loadGoals();
    } catch (e) {
      goalError = e instanceof ApiError ? e.message : 'Could not clear your goal.';
    }
  }
</script>

<section class="trends" aria-label="Trends">
  {#if error}<Banner kind="error">{error}</Banner>{/if}
  <p class="quiet">Only you can see these. They are drawn from exactly what you typed: nothing is converted, and a chart uses the unit of your newest entry.</p>
  {#if loaded && options.length === 0}
    <EmptyState what="Add a few measurements, water or sleep entries and a trend appears here." />
  {:else if chart}
    <label class="f">Show
      <select value={current} onchange={(e) => (pick = e.currentTarget.value)}>
        {#each options as o (o.id)}<option value={o.id}>{o.label}</option>{/each}
      </select>
    </label>
    <div class="panel"><Trend {chart} /></div>
    {#if current === 'water'}<p class="quiet">A day's total adds what you typed that day. Entries in another unit are left out. The last 14 days.</p>{/if}
    {#if current === 'sleep'}<p class="quiet">By the day the sleep ended. Naps are left out. The last 14 days.</p>{/if}
    {#if current === 'water' || current === 'sleep'}
      {#if goalText}<p class="goal" role="status">{goalText}</p>{/if}
      <div class="goalform">
        <label class="f">Goal {current === 'sleep' ? 'in hours a night' : 'a day'}
          <input inputmode="decimal" bind:value={goalTarget} />
        </label>
        {#if current === 'water'}
          <label class="f">Unit
            <input bind:value={goalUnit} />
          </label>
        {/if}
        <div class="row">
          <Button variant="secondary" onclick={() => void saveGoal()}>Save goal</Button>
          {#if goal}<Button variant="secondary" onclick={() => void clearGoal()}>Clear goal</Button>{/if}
        </div>
        {#if goalError}<Banner kind="error">{goalError}</Banner>{/if}
      </div>
    {/if}
  {/if}
</section>

<style>
  .trends { display: grid; gap: var(--s3); min-width: 0; margin-top: var(--s3); }
  .quiet { margin: 0; color: var(--c-muted); font-size: var(--font-hint); }
  .f { display: grid; gap: var(--s1); min-width: 0; }
  .goal { margin: 0; }
  .goalform { display: grid; gap: var(--s2); min-width: 0; }
  .row { display: flex; gap: var(--s2); flex-wrap: wrap; }
  input { font: inherit; width: 100%; box-sizing: border-box; }
  select { font: inherit; width: 100%; box-sizing: border-box; }
  .panel { border: 1px solid var(--c-line); box-shadow: var(--shadow); background: var(--c-surface); border-radius: var(--r-field); padding: var(--s3); min-width: 0; }
</style>
