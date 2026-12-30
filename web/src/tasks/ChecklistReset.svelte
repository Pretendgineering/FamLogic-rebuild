<script lang="ts">
  // A checklist that starts a fresh round by itself (06V, IDEA-109). Ticks are cleared at each reset; the finished round, who ticked
  // what and when, stays in the history. An early reset by hand is always there too.
  import { onMount } from 'svelte';
  import { Api, ApiError, type Task } from '../api/client';
  import Banner from '../ui/Banner.svelte';
  import Button from '../ui/Button.svelte';
  import Dialog from '../ui/Dialog.svelte';
  import { showTime } from './kinds';
  import { describePlan, planFrom, ruleFor, startFor, weekdays, type ResetPlan } from './resetRule';

  let { api, groupId, task, onclose, onchanged }: { api: Api; groupId: string; task: Task; onclose: () => void; onchanged: () => void } = $props();

  type Reset = Awaited<ReturnType<Api['checklistReset']>>;
  type Rounds = Awaited<ReturnType<Api['checklistRounds']>>['rounds'];
  let current = $state<Reset | null>(null);
  let rounds = $state<Rounds>([]);
  let error = $state('');
  let notice = $state('');
  let busy = $state(false);
  let freq = $state<ResetPlan['freq']>('weekly');
  let day = $state('SA');
  let monthDay = $state(1);
  let time = $state('07:00');
  let carry = $state(false);
  let dayKinds = $state<{ id: string; name: string }[]>([]);
  let only = $state<string[]>([]);
  let except = $state<string[]>([]);
  const flip = (list: string[], id: string) => (list.includes(id) ? list.filter((x) => x !== id) : [...list, id]);

  function fill(r: Reset) {
    const p = planFrom(r.rule, r.start);
    if (p) ({ freq, day, monthDay, time } = p);
    carry = r.carryOver ?? false;
    only = r.onlyKinds ?? [];
    except = r.exceptKinds ?? [];
  }

  async function load() {
    try {
      current = await api.checklistReset(groupId, task.id);
      fill(current);
    } catch (e) {
      if (!(e instanceof ApiError && e.status === 404)) error = e instanceof ApiError ? e.message : 'Could not load this.';
      current = null;
    }
    try {
      rounds = (await api.checklistRounds(groupId, task.id)).rounds;
    } catch {
      rounds = [];
    }
  }
  onMount(() => {
    void load();
    api.dayKinds(groupId).then((l) => (dayKinds = l.profiles.map((p) => ({ id: p.id, name: p.name })))).catch(() => {});
  });

  async function act(f: () => Promise<unknown>, done: string) {
    busy = true;
    error = '';
    notice = '';
    try {
      await f();
      notice = done;
      await load();
      onchanged();
    } catch (e) {
      error = e instanceof ApiError ? e.message : 'That did not work. Try again.';
    } finally {
      busy = false;
    }
  }

  const save = () =>
    act(
      () =>
        api.setChecklistReset(groupId, task.id, {
          rule: ruleFor({ freq, day, monthDay, time }),
          start: startFor(time, new Date()),
          zone: Intl.DateTimeFormat().resolvedOptions().timeZone,
          carryOver: carry,
          onlyKinds: only,
          exceptKinds: except,
        }),
      'Saved.',
    );
  const stop = () => act(() => api.clearChecklistReset(groupId, task.id), 'It no longer starts again by itself.');
  const now = () => act(() => api.resetChecklistNow(groupId, task.id), 'Started a fresh round.');
</script>

<Dialog open={true} title="Starts again: {task.title}" {onclose}>
  {#if error}<Banner kind="error">{error}</Banner>{/if}
  {#if notice}<Banner kind="success">{notice}</Banner>{/if}
  {#if current}
    <p class="quiet">
      Starts again {describePlan(planFrom(current.rule, current.start))}. This is round {current.round}, begun {showTime(current.roundStarted)}.
      {#if (current.carried ?? 0) > 0}{current.carried} {current.carried === 1 ? 'step was' : 'steps were'} left from last time.{/if}
    </p>
  {:else}
    <p class="quiet">This list stays as it is until you choose when it starts again. Steps, assignments and instructions are kept every time; only the ticks are cleared.</p>
  {/if}
  <label class="f">How often
    <select bind:value={freq}>
      <option value="daily">Every day</option>
      <option value="weekly">Every week</option>
      <option value="monthly">Every month</option>
    </select>
  </label>
  {#if freq === 'weekly'}
    <label class="f">On
      <select bind:value={day}>{#each weekdays as w (w.id)}<option value={w.id}>{w.label}</option>{/each}</select>
    </label>
  {/if}
  {#if freq === 'monthly'}
    <label class="f">On day of the month <input type="number" min="1" max="28" bind:value={monthDay} /></label>
  {/if}
  <label class="f">At <input type="time" bind:value={time} /></label>
  <label class="check"><input type="checkbox" bind:checked={carry} /> Say how many steps were left over from the last round</label>
  {#if dayKinds.length > 0}
    <fieldset>
      <legend>Only on these kinds of day (none ticked means every day)</legend>
      {#each dayKinds as k (k.id)}
        <label class="check"><input type="checkbox" checked={only.includes(k.id)} onchange={() => (only = flip(only, k.id))} /> {k.name}</label>
      {/each}
    </fieldset>
    <fieldset>
      <legend>Not on these kinds of day</legend>
      {#each dayKinds as k (k.id)}
        <label class="check"><input type="checkbox" checked={except.includes(k.id)} onchange={() => (except = flip(except, k.id))} /> {k.name}</label>
      {/each}
    </fieldset>
  {/if}
  <div class="row">
    <Button {busy} onclick={() => void save()}>Save</Button>
    <Button variant="secondary" {busy} onclick={() => void now()}>Start a fresh round now</Button>
    {#if current}<Button variant="secondary" {busy} onclick={() => void stop()}>Stop starting again</Button>{/if}
  </div>
  <h3>Finished rounds</h3>
  {#if rounds.length === 0}
    <p class="quiet">None yet.</p>
  {:else}
    <ul class="rounds">
      {#each rounds as r (r.round)}
        <li>Round {r.round}, ended {showTime(r.endedAt)}: {r.done} of {r.total} done{r.how === 'manual' ? ', started fresh by hand' : ''}</li>
      {/each}
    </ul>
  {/if}
  {#snippet actions()}
    <Button variant="secondary" onclick={onclose}>Close</Button>
  {/snippet}
</Dialog>

<style>
  .f { display: grid; gap: var(--s1); margin-block-end: var(--s2); }
  .check { display: flex; gap: var(--s2); align-items: center; margin-block-end: var(--s1); }
  fieldset { border: 1px solid var(--c-line); border-radius: var(--r-card); padding: var(--s2) var(--s3); margin-block-end: var(--s2); }
  .row { display: flex; flex-wrap: wrap; gap: var(--s2); margin-block: var(--s3); }
  .rounds { display: grid; gap: var(--s1); padding-inline-start: var(--s4); }
  .quiet { color: var(--c-muted); }
</style>
