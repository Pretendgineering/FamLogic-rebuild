<script lang="ts">
  // Who came (06Q attendance tracking, Proposed): after an event has started, the people who may edit it note which
  // invitees came. It is a private note for them: invitees never read it and nobody is told. For a repeating event
  // it is kept per date, so open one date first.
  import { onMount } from 'svelte';
  import { Api, ApiError, type CalendarAttendance, type CalendarInvite, type Member } from '../api/client';
  import Banner from '../ui/Banner.svelte';
  import Button from '../ui/Button.svelte';
  import { attendanceNote, markFor, statusLabel } from './attendance';

  let { api, groupId, eventId, canEdit, recurring, occurrence }: {
    api: Api;
    groupId: string;
    eventId: string;
    canEdit: boolean;
    recurring: boolean;
    /** The date being looked at, for a repeating event. */
    occurrence: string | null;
  } = $props();

  let members = $state<Member[]>([]);
  let invites = $state<CalendarInvite[]>([]);
  let marks = $state<CalendarAttendance[]>([]);
  let loading = $state(true);
  let busy = $state(false);
  let error = $state('');

  const date = $derived(recurring ? (occurrence ?? '') : '');
  const markOf = (member: string) => markFor(marks, member, date);
  const nameOf = (id: string) => members.find((m) => m.membershipId === id)?.displayName ?? 'Someone';

  onMount(async () => {
    if (!canEdit) {
      loading = false;
      return;
    }
    try {
      members = (await api.members(groupId)).members;
      invites = (await api.eventInvites(groupId, eventId)).invites;
      marks = (await api.eventAttendance(groupId, eventId)).attendance;
    } catch (e) {
      if (!(e instanceof ApiError && (e.status === 403 || e.status === 404))) error = e instanceof ApiError ? e.message : 'Could not load who came.';
    } finally {
      loading = false;
    }
  });

  async function mark(member: string, status: CalendarAttendance['status'] | '') {
    busy = true;
    error = '';
    try {
      await api.setEventAttendance(groupId, eventId, { member, status, ...(date ? { occurrence: date } : {}) });
      marks = (await api.eventAttendance(groupId, eventId)).attendance;
    } catch (e) {
      error = e instanceof ApiError ? e.message : 'Could not save that.';
    } finally {
      busy = false;
    }
  }
</script>

{#if !loading && canEdit && invites.length > 0}
  <fieldset class="att">
    <legend>Who came</legend>
    {#if error}<Banner kind="error">{error}</Banner>{/if}
    {#if recurring && !date}
      <p class="quiet">Open one date of this event to note who came.</p>
    {:else}
      <ul>
        {#each invites as i (i.member)}
          <li>
            <span class="who">{nameOf(i.member)}</span>
            <span class="row">
              {#each ['came', 'did_not_come'] as const as s (s)}
                <Button variant={markOf(i.member) === s ? 'primary' : 'secondary'} {busy} onclick={() => mark(i.member, markOf(i.member) === s ? '' : s)}>{statusLabel[s]}</Button>
              {/each}
            </span>
          </li>
        {/each}
      </ul>
      <p class="quiet">{attendanceNote} Choose a button again to clear it. You can note this once the event has started.</p>
    {/if}
  </fieldset>
{/if}

<style>
  .att {
    border: 1px solid var(--c-line);
    border-radius: var(--r-field);
    display: flex;
    flex-direction: column;
    gap: var(--s2);
  }
  ul {
    list-style: none;
    margin: 0;
    padding: 0;
    display: grid;
    gap: var(--s2);
  }
  li {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: var(--s2) var(--s3);
  }
  .who {
    min-width: 6rem;
  }
  .row {
    display: flex;
    flex-wrap: wrap;
    gap: var(--s2);
  }
  .quiet {
    color: var(--c-muted);
    font-size: var(--font-hint);
    margin: 0;
  }
</style>
