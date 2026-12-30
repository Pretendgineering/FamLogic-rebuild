<script lang="ts">
  import { appLocale } from '../lib/locale.svelte';
  // The end-of-day wrap-up for grown-ups: off until a person turns it on for themselves. At the hour they pick they get
  // one notice that holds no content, and the day's counts are read here. It changes nothing. A younger person is not
  // offered it: the server refuses it, and the section stays out of sight.
  import { onMount } from 'svelte';
  import { clockHour12 } from '../lib/clockPref.svelte';
  import { Api, ApiError, type WrapUpSetting, type WrapUpToday } from '../api/client';
  import Banner from '../ui/Banner.svelte';

  let { api, groupId }: { api: Api; groupId: string } = $props();

  let setting = $state<WrapUpSetting>({ enabled: false, hour: 20 });
  let today = $state<WrapUpToday | null>(null);
  let offered = $state(false);
  let error = $state('');
  let busy = $state(false);
  const hours = Array.from({ length: 24 }, (_, h) => h);
  const hourText = (h: number) => new Date(2026, 0, 1, h).toLocaleTimeString(appLocale(), { hour: 'numeric', hour12: clockHour12() });

  async function load() {
    try {
      today = await api.wrapUpToday(groupId);
      setting = await api.wrapUp(groupId);
      offered = true;
    } catch (e) {
      if (e instanceof ApiError && e.status === 403) return;
      error = 'Could not load the wrap-up.';
    }
  }
  onMount(() => void load());

  async function save() {
    busy = true;
    try {
      setting = await api.setWrapUp(groupId, { enabled: setting.enabled, hour: setting.hour });
      error = '';
    } catch (e) {
      error = e instanceof ApiError ? e.message : 'Could not save the wrap-up.';
      setting = await api.wrapUp(groupId).catch(() => setting);
    } finally {
      busy = false;
    }
  }
</script>

{#if offered || error}
  <section class="wrapup" aria-label="End-of-day wrap-up">
    <h3>End-of-day wrap-up</h3>
    {#if error}<Banner kind="error">{error}</Banner>{/if}
    {#if offered}
      <label class="check"><input type="checkbox" bind:checked={setting.enabled} disabled={busy} onchange={() => void save()} /> Tell me how the day went</label>
      {#if setting.enabled}
        <label class="when">
          Each day at
          <select bind:value={setting.hour} disabled={busy} onchange={() => void save()}>{#each hours as h (h)}<option value={h}>{hourText(h)}</option>{/each}</select>
        </label>
        <p class="hint">The notice shows no details. Open it to read the day.</p>
      {/if}
      {#if today}
        <p class="line">{today.done} finished today. {today.stillDue} still to do.</p>
        {#if today.tomorrow.length > 0}
          <p class="line">Tomorrow: {today.tomorrow.join(', ')}{today.moreAfter ? ` and ${today.moreAfter} more` : ''}.</p>
        {/if}
      {/if}
    {/if}
  </section>
{/if}

<style>
  .wrapup { margin-top: var(--s4); display: grid; gap: var(--s1); }
  h3 { margin: 0; font-size: var(--font-card); }
  .check, .when { display: flex; align-items: center; gap: var(--s2); min-height: var(--control-min); }
  .check input { width: 1.25rem; height: 1.25rem; min-height: 0; }
  .hint, .line { margin: 0; }
  .hint { color: var(--c-muted); font-size: var(--font-hint); }
</style>
