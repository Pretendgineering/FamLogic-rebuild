<script lang="ts">
  // A Group Admin's default for a personal setting. People use it until they choose for themselves,
  // and a person's own choice always comes first. The server decides what each setting allows.
  import { onMount } from 'svelte';
  import { Api, ApiError, type GroupMembership, type GroupSettingDefault } from '../api/client';
  import Banner from '../ui/Banner.svelte';

  let { api, group }: { api: Api; group: GroupMembership } = $props();
  let list = $state<GroupSettingDefault[]>([]);
  let loaded = $state(false);
  let error = $state('');
  let saved = $state('');

  const NONE = '__none__';
  // Words for the values of settings that have a plain name; anything else shows the value itself.
  const words: Record<string, Record<string, string>> = {
    'display.clock_style': { '12': '12-hour', '24': '24-hour', phone: "Each person's device" },
    'display.undo_seconds': { '5': '5 seconds', '8': '8 seconds', '15': '15 seconds', '30': '30 seconds' },
  };
  const valueLabel = (key: string, v: unknown): string => {
    if (typeof v === 'boolean') return v ? 'On' : 'Off';
    return words[key]?.[String(v)] ?? String(v);
  };
  // Only a choose-one or an on and off setting can be set from here.
  const choices = (s: GroupSettingDefault): unknown[] => (s.type === 'boolean' ? [true, false] : s.type === 'enum' && s.allowed ? s.allowed : []);
  const editable = $derived(list.filter((s) => choices(s).length > 0));
  const current = (s: GroupSettingDefault): string => (s.value === undefined || s.value === null ? NONE : String(s.value));

  async function load() {
    try {
      list = (await api.groupSettingDefaults(group.groupId)).settings;
      error = '';
    } catch (e) {
      error = e instanceof ApiError ? e.message : 'Could not load the group defaults.';
    } finally {
      loaded = true;
    }
  }
  async function pick(s: GroupSettingDefault, raw: string) {
    saved = '';
    try {
      const next = raw === NONE
        ? await api.clearGroupSettingDefault(group.groupId, s.key)
        : await api.setGroupSettingDefault(group.groupId, s.key, s.type === 'boolean' ? raw === 'true' : (choices(s).find((c) => String(c) === raw) as string));
      list = list.map((x) => (x.key === s.key ? next : x));
      error = '';
      saved = `${s.label}: ${raw === NONE ? 'no group default' : valueLabel(s.key, next.value)}.`;
    } catch (e) {
      error = e instanceof ApiError ? e.message : 'Could not save the group default.';
      await load();
    }
  }
  onMount(() => void load());
</script>

{#if loaded && editable.length > 0}
  <section class="gd" aria-labelledby="gd-title">
    <p class="section-label" id="gd-title">Defaults for {group.groupName}</p>
    <p class="note">People in this group use these until they choose for themselves. A person's own choice always comes first.</p>
    {#if error}<Banner kind="error">{error}</Banner>{/if}
    {#each editable as s (s.key)}
      <label class="row">
        <span>{s.label}</span>
        <select value={current(s)} onchange={(e) => void pick(s, e.currentTarget.value)}>
          <option value={NONE}>No group default ({valueLabel(s.key, s.catalogDefault)})</option>
          {#each choices(s) as c (String(c))}<option value={String(c)}>{valueLabel(s.key, c)}</option>{/each}
        </select>
      </label>
    {/each}
    <p class="sr" role="status">{saved}</p>
  </section>
{:else if loaded && error}
  <Banner kind="error">{error}</Banner>
{/if}

<style>
  .gd { display: grid; gap: var(--s2); margin-top: var(--s5); }
  .note { margin: 0; color: var(--c-muted); font-size: var(--font-hint); }
  .row { display: grid; grid-template-columns: minmax(0, 1fr); gap: var(--s1); max-width: min(28rem, 100%); }
  .sr { position: absolute; width: 1px; height: 1px; overflow: hidden; clip: rect(0 0 0 0); margin: 0; }
</style>
