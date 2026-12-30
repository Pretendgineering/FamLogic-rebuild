<script lang="ts">
  // How controls are reached and pressed (XC-ACCESS, input, IDEA-384). Each choice shows at once and is kept in this browser.
  import { INPUT_EVENT, applyInput, defaultInput, isStandardInput, readInput, saveInput, type Input } from '../ui/input';
  let i = $state<Input>(readInput(localStorage));
  function change() {
    saveInput(localStorage, i);
    applyInput(document.documentElement, i);
    window.dispatchEvent(new Event(INPUT_EVENT));
  }
  function reset() {
    i = { ...defaultInput };
    change();
  }
</script>

<p class="section-label head">Touch and keyboard</p>
<p class="hint">Make controls easier to reach and press. Each choice shows at once, here and everywhere. This browser only.</p>
<div class="grid">
  <label>
    Size of buttons and fields
    <select bind:value={i.targets} onchange={change}>
      <option value="standard">Standard</option>
      <option value="larger">Larger</option>
      <option value="largest">Largest</option>
    </select>
  </label>
  <label>
    Keyboard focus ring
    <select bind:value={i.focus} onchange={change}>
      <option value="standard">Standard</option>
      <option value="thick">Thick</option>
    </select>
  </label>
  <label>
    Switch scanning
    <select bind:value={i.scan} onchange={change}>
      <option value="off">Off</option>
      <option value="1">Every second</option>
      <option value="2">Every 2 seconds</option>
      <option value="3">Every 3 seconds</option>
      <option value="5">Every 5 seconds</option>
    </select>
  </label>
</div>
{#if i.scan !== 'off'}
  <p class="hint">A highlight steps through the buttons and fields by itself. Press Space or Enter, or your switch, to choose the highlighted one. Escape pauses and starts it again.</p>
{/if}
<label class="switch-label opt">
  <input type="checkbox" bind:checked={i.guard} onchange={change} />
  <span>Ignore a quick second press of the same button</span>
</label>
<label class="switch-label opt">
  <input type="checkbox" bind:checked={i.calm} onchange={change} />
  <span>No movement on screen, even if my device allows it</span>
</label>
<div><button type="button" class="reset" onclick={reset} disabled={isStandardInput(i)}>Back to standard</button></div>

<style>
  .head { margin: var(--s5) 0 var(--s2); }
  .hint { margin: 0 0 var(--s2); color: var(--c-muted); font-size: var(--font-hint); }
  .grid { display: flex; flex-wrap: wrap; gap: var(--s3); font-size: var(--font-hint); margin-bottom: var(--s2); }
  .opt { display: flex; align-items: center; gap: var(--s3); min-height: var(--control-min); margin-bottom: var(--s1); }
  label:not(.opt) { display: grid; grid-template-columns: minmax(0, 1fr); gap: var(--s1); }
  select { font: inherit; min-height: var(--control-min); border: 2px solid transparent; border-radius: var(--r-field); background: var(--c-surface-2); color: var(--c-text); padding: 0 var(--s2); max-width: 100%; }
  .reset { font: inherit; font-weight: 600; min-height: var(--control-min); padding: 0 var(--s3); border: 2px solid var(--c-line); border-radius: 999px; background: none; color: var(--c-text); cursor: pointer; }
  .reset:disabled { opacity: 0.55; cursor: default; }
</style>
