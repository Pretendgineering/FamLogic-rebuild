<script lang="ts">
  // Jobs on an event (06P "Assign gives responsibility for specific duties", Proposed): short things to do for the
  // event, each held by one invited person or open to be taken. The people who can edit the event add and hand out
  // jobs; an invitee takes an open one, gives back their own and ticks it off. For a repeating event the jobs belong
  // to the date being looked at.
  import { onMount } from 'svelte';
  import { Api, ApiError, type CalendarInvite, type CalendarJob, type Member } from '../api/client';
  import Banner from '../ui/Banner.svelte';
  import Button from '../ui/Button.svelte';
  import { holderLabel, jobActions, jobsFor, jobsNote } from './jobs';

  let { api, groupId, eventId, me, canEdit, recurring, occurrence }: {
    api: Api;
    groupId: string;
    eventId: string;
    me: string;
    canEdit: boolean;
    recurring: boolean;
    /** The date being looked at, for a repeating event. */
    occurrence: string | null;
  } = $props();

  let members = $state<Member[]>([]);
  let invites = $state<CalendarInvite[]>([]);
  let all = $state<CalendarJob[]>([]);
  let visible = $state(false);
  let loading = $state(true);
  let busy = $state(false);
  let error = $state('');
  let title = $state('');
  let holder = $state('');

  const date = $derived(recurring ? (occurrence ?? '') : '');
  const list = $derived(jobsFor(all, date));
  const invited = $derived(invites.some((i) => i.member === me));
  const rows = $derived(list.map((j) => ({ j, can: jobActions(j, me, canEdit, invited) })));
  const nameOf = (id: string) => members.find((m) => m.membershipId === id)?.displayName ?? 'Someone';

  async function reload() {
    all = (await api.eventJobs(groupId, eventId)).jobs;
  }
  onMount(async () => {
    try {
      await reload();
      members = (await api.members(groupId)).members;
      try {
        invites = (await api.eventInvites(groupId, eventId)).invites;
      } catch {
        invites = [];
      }
      visible = true;
    } catch (e) {
      // Not asked to the event and not an editor: there is nothing to show.
      if (!(e instanceof ApiError && (e.status === 403 || e.status === 404))) {
        error = e instanceof ApiError ? e.message : 'Could not load the jobs.';
        visible = true;
      }
    } finally {
      loading = false;
    }
  });

  async function run(fn: () => Promise<unknown>, failure: string) {
    busy = true;
    error = '';
    try {
      await fn();
      await reload();
    } catch (e) {
      error = e instanceof ApiError ? e.message : failure;
    } finally {
      busy = false;
    }
  }
  async function add(e: SubmitEvent) {
    e.preventDefault();
    const t = title.trim();
    if (!t) return;
    await run(async () => {
      await api.addEventJob(groupId, eventId, { title: t, ...(date ? { occurrence: date } : {}), ...(holder ? { assignee: holder } : {}) });
      title = '';
      holder = '';
    }, 'Could not add the job.');
  }
</script>

{#if !loading && visible && (canEdit || invited || list.length > 0)}
  <fieldset class="jobs">
    <legend>Jobs</legend>
    {#if error}<Banner kind="error">{error}</Banner>{/if}
    {#if recurring && !date}
      <p class="quiet">Open one date of this event to see or add its jobs.</p>
    {:else}
      {#if list.length === 0}<p class="quiet">No jobs yet.</p>{/if}
      <ul>
        {#each rows as { j, can } (j.id)}
          <li>
            <span class={['what', j.done && 'done']}>{j.title}</span>
            <span class="who">{holderLabel(j, me, nameOf)}{j.done ? ', done' : ''}</span>
            <span class="row">
              {#if can.take}<Button variant="secondary" {busy} onclick={() => run(() => api.setEventJobMine(groupId, eventId, j.id, true), 'Could not take the job.')}>Take it</Button>{/if}
              {#if can.tick}<Button variant="secondary" {busy} onclick={() => run(() => api.setEventJobDone(groupId, eventId, j.id, !j.done), 'Could not save that.')}>{j.done ? 'Not done' : 'Done'}</Button>{/if}
              {#if can.giveBack}<Button variant="secondary" {busy} onclick={() => run(() => api.setEventJobMine(groupId, eventId, j.id, false), 'Could not give the job back.')}>Give back</Button>{/if}
              {#if can.edit}<Button variant="secondary" {busy} onclick={() => run(() => api.deleteEventJob(groupId, eventId, j.id), 'Could not remove the job.')}>Remove</Button>{/if}
            </span>
          </li>
        {/each}
      </ul>
      {#if canEdit}
        <form class="add" onsubmit={add}>
          <label class="f">New job <input bind:value={title} maxlength="100" placeholder="Bring cups" /></label>
          <label class="f">Who has it
            <select bind:value={holder}>
              <option value="">Open for anyone invited</option>
              {#each invites as i (i.member)}<option value={i.member}>{nameOf(i.member)}</option>{/each}
            </select>
          </label>
          <Button type="submit" {busy} disabled={title.trim() === ''}>Add job</Button>
        </form>
      {/if}
      <p class="quiet">{jobsNote}</p>
    {/if}
  </fieldset>
{/if}

<style>
  .jobs {
    border: 1px solid var(--c-line);
    border-radius: var(--r-field);
    display: flex;
    flex-direction: column;
    gap: var(--s2);
    min-width: 0;
  }
  ul {
    list-style: none;
    margin: 0;
    padding: 0;
    display: grid;
    grid-template-columns: minmax(0, 1fr);
    gap: var(--s2);
  }
  li {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: var(--s2) var(--s3);
  }
  .what {
    min-width: 0;
    overflow-wrap: anywhere;
    font-weight: 700;
  }
  .what.done {
    text-decoration: line-through;
    font-weight: 400;
  }
  .who {
    color: var(--c-muted);
  }
  .row {
    display: flex;
    flex-wrap: wrap;
    gap: var(--s2);
  }
  .add {
    display: flex;
    flex-wrap: wrap;
    align-items: end;
    gap: var(--s2) var(--s3);
  }
  .f {
    display: flex;
    flex-direction: column;
    gap: var(--s1);
    min-width: 0;
  }
  .quiet {
    color: var(--c-muted);
    font-size: var(--font-hint);
    margin: 0;
  }
</style>
