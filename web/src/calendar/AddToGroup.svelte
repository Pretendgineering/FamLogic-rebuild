<script lang="ts">
  // The destination step for adding an event from the calendar when other groups are shown too (spec 03K/06P:
  // a combined view is never a write destination, so the person chooses where the event goes). The choice starts
  // on the active group and is never remembered. Choosing another group opens the editor under that group, with its
  // own calendars and permissions.
  import Banner from '../ui/Banner.svelte';
  import Button from '../ui/Button.svelte';
  import Dialog from '../ui/Dialog.svelte';

  let { groups, active, busy, error, onchoose, onclose }: {
    groups: { groupId: string; groupName: string }[];
    active: string;
    busy: boolean;
    error: string;
    onchoose: (groupId: string) => void;
    onclose: () => void;
  } = $props();

  let picked = $state('');
  const choice = $derived(picked || active);
</script>

<Dialog open={true} title="Add event" {onclose}>
  {#if error}<Banner kind="error">{error}</Banner>{/if}
  <label for="add-to-group">Add it to</label>
  <select id="add-to-group" value={choice} onchange={(e) => (picked = e.currentTarget.value)}>
    {#each groups as g (g.groupId)}<option value={g.groupId}>{g.groupName}</option>{/each}
  </select>
  <p class="quiet">Only the group you choose can see this event. Showing your other groups here does not share anything between them.</p>
  {#snippet actions()}
    <Button variant="secondary" onclick={onclose}>Cancel</Button>
    <Button {busy} onclick={() => onchoose(choice)}>Next</Button>
  {/snippet}
</Dialog>

<style>
  select {
    display: block;
    margin-top: var(--s1);
    min-height: var(--control-min);
  }
  .quiet {
    color: var(--c-muted);
    font-size: var(--font-hint);
  }
</style>
