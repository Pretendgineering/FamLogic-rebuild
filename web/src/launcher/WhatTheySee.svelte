<script lang="ts">
  // "What does Sam see?" (spec 06AZ, IDEA-321). A guardian picks a moment and sees what the child's launcher
  // would allow then, and why, from the rules and the child's real Timeline, Wake Up Clock and routines.
  // It only reads: it records nothing the device used, changes no rule, and shows nothing private.
  import { Api, ApiError, type LauncherDevice, type LauncherEvaluation, type LauncherPolicy } from '../api/client';
  import Banner from '../ui/Banner.svelte';
  import Button from '../ui/Button.svelte';
  import Dialog from '../ui/Dialog.svelte';
  import { levelSays } from './words';

  let { api, groupId, device, policy, who, onclose }: { api: Api; groupId: string; device: LauncherDevice; policy: LauncherPolicy; who: string; onclose: () => void } = $props();

  // A date and time in this browser's own zone, to the minute.
  const local = (d: Date) => new Date(d.getTime() - d.getTimezoneOffset() * 60000).toISOString().slice(0, 16);
  let when = $state(local(new Date()));
  let result = $state<LauncherEvaluation | null>(null);
  let error = $state('');
  let busy = $state(false);

  // The apps the rules name, the ones always left open, and a stand-in for every other app.
  const OTHER = 'any.other.app';
  const apps = $derived([...new Set([...(policy.apps ?? []).map((a) => a.app), ...(policy.essentials ?? []), OTHER])]);
  const label = (id: string) => (id === OTHER ? 'Any other app' : policy.apps?.find((a) => a.app === id)?.label || id);

  async function look() {
    busy = true;
    error = '';
    try {
      const at = when ? new Date(when).toISOString() : undefined;
      result = await api.evaluateLauncher(groupId, device.id, apps, at);
    } catch (e) {
      error = e instanceof ApiError ? e.message : 'That did not work.';
    } finally {
      busy = false;
    }
  }

  const timeWords = $derived(!result ? '' : result.global.bedtime ? 'It is bedtime.' : result.global.windDown ? 'Bedtime is soon.' : result.global.school ? 'It is school time.' : 'An ordinary time of day.');
</script>

<Dialog open={true} title="What does {who} see?" {onclose}>
  <p class="quiet">This shows what {device.name} would allow at the time you choose, from the rules and {who}'s Timeline, Wake Up Clock and routines. It only looks. It changes nothing and records no use.</p>
  <label class="f">At
    <input type="datetime-local" bind:value={when} />
  </label>
  {#if error}<Banner kind="error">{error}</Banner>{/if}
  {#if result}
    <p class="state" role="status">{timeWords} {levelSays(result.device.level)}</p>
    <ul class="apps">
      {#each result.decisions as d (d.app)}
        <li>
          <strong>{label(d.app)}</strong>
          <span class="verdict" data-open={d.allowed}>{d.allowed ? (d.essential ? 'Open (always open)' : 'Open') : 'Closed'}</span>
          {#each d.reasons ?? [] as r (r.code + r.words)}<span class="why">{r.words}</span>{/each}
        </li>
      {/each}
    </ul>
  {/if}
  {#snippet actions()}
    <Button variant="secondary" onclick={onclose}>Close</Button>
    <Button {busy} onclick={() => void look()}>{result ? 'Look again' : 'Look'}</Button>
  {/snippet}
</Dialog>

<style>
  .quiet { color: var(--c-muted); font-size: var(--font-hint); margin: 0; }
  .f { display: grid; gap: var(--s1); font-weight: 600; }
  input { font: inherit; min-height: var(--control-min); box-sizing: border-box; border: 2px solid var(--c-line); border-radius: var(--r-field); background: var(--c-surface); color: var(--c-text); padding: 0 var(--s2); }
  .state { margin: var(--s2) 0; font-weight: 700; }
  .apps { list-style: none; margin: 0; padding: 0; display: grid; gap: var(--s2); }
  .apps li { display: grid; gap: var(--s1); border: 1px solid var(--c-line); border-radius: var(--r-field); padding: var(--s2); background: var(--c-surface); }
  .verdict { font-weight: 700; }
  .verdict[data-open='false'] { color: var(--c-danger, var(--c-text)); }
  .why { color: var(--c-muted); font-size: var(--font-hint); }
</style>
