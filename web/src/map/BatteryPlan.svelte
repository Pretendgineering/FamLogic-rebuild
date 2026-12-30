<script lang="ts">
  // Battery-aware sharing (06F, IDEA-043): what the phone does when its charge is low, and whether the people who already see my battery
  // are told when it runs low. It shares nothing new, and a safety session or an emergency is never slowed by it.
  import { onMount } from 'svelte';
  import { Api, ApiError, type GroupMembership } from '../api/client';
  import Banner from '../ui/Banner.svelte';
  import Button from '../ui/Button.svelte';
  import Card from '../ui/Card.svelte';

  let { api, group }: { api: Api; group: GroupMembership } = $props();

  let low = $state('20');
  let critical = $state('10');
  let saver = $state<'off' | 'saver' | 'minimal'>('off');
  let every = $state('0');
  let alertOn = $state(false);
  let busy = $state(false);
  let error = $state('');
  let note = $state('');

  onMount(async () => {
    try {
      const p = await api.locationPower(group.groupId);
      low = String(p.lowPercent);
      critical = String(p.criticalPercent);
      saver = p.saver;
      every = String(p.minIntervalSec);
      alertOn = p.lowAlert;
    } catch (e) {
      error = e instanceof ApiError ? e.message : 'Could not load this.';
    }
  });

  async function save() {
    busy = true;
    error = '';
    note = '';
    try {
      await api.setLocationPower(group.groupId, { lowPercent: Number(low), criticalPercent: Number(critical), saver, minIntervalSec: Number(every), lowAlert: alertOn });
      note = 'Battery plan saved.';
    } catch (e) {
      error = e instanceof ApiError ? e.message : 'That did not work. Try again.';
    } finally {
      busy = false;
    }
  }
</script>

<Card title="My battery plan">
  <div class="plan">
    {#if error}<Banner kind="error">{error}</Banner>{/if}
    {#if note}<Banner kind="success">{note}</Banner>{/if}
    <label class="f">When the charge is low
      <select bind:value={saver}>
        <option value="off">Keep reporting as usual</option>
        <option value="saver">Report less often</option>
        <option value="minimal">Report rarely</option>
      </select>
    </label>
    <label class="f">Low at (percent) <input inputmode="numeric" bind:value={low} /></label>
    <label class="f">Very low at (percent) <input inputmode="numeric" bind:value={critical} /></label>
    <label class="f">Least seconds between reports while saving, or 0 to leave it to the app <input inputmode="numeric" bind:value={every} /></label>
    <label class="check"><input type="checkbox" bind:checked={alertOn} /> Tell the people who already see my battery when it runs low</label>
    <p class="quiet">This shares nothing new. If I am not sharing my battery, nobody is told. A safety check or an SOS is never slowed down by saving power.</p>
    <div class="acts"><Button {busy} onclick={() => void save()}>Save battery plan</Button></div>
  </div>
</Card>

<style>
  .plan { display: grid; gap: var(--s3); min-width: 0; }
  .f { display: grid; gap: var(--s1); min-width: 0; }
  .f input, .f select { min-height: var(--control-min); min-width: 0; }
  .check { display: flex; gap: var(--s2); align-items: center; }
  .quiet { color: var(--c-muted); font-size: var(--font-hint); margin: 0; }
  .acts { display: flex; gap: var(--s2); }
</style>
