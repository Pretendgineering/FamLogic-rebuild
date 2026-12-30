<script lang="ts">
  // How text is drawn (XC-ACCESS, IDEA-381): letter shapes, size, spacing, weight, alignment and line length.
  // Each choice shows at once, here and everywhere, and is kept in this browser.
  import { VISION_EVENT, applyVision, readVision, saveVision, visionIds, type Vision } from '../ui/vision';
  import { visionLabels, visionNotes } from '../ui/themes.gen';
  import { READING_EVENT, applyReading, defaultReading, isStandard, readReading, saveReading, type Reading } from '../ui/reading';
  let r = $state<Reading>(readReading(localStorage));
  function change() {
    saveReading(localStorage, r);
    applyReading(document.documentElement, r);
    window.dispatchEvent(new Event(READING_EVENT));
  }
  function reset() {
    r = { ...defaultReading };
    change();
    vision = 'standard';
    changeVision();
  }

  // ---- colours for colour vision ----
  let vision = $state<Vision>(readVision(localStorage));
  const visionName = (v: Vision) => (v === 'standard' ? 'Standard' : v === 'mono' ? 'Black and white' : visionLabels[v]);
  const visionNote = (v: Vision) => (v === 'standard' ? "The theme's own colours." : v === 'mono' ? 'Everything in greys.' : visionNotes[v]);
  function changeVision() {
    saveVision(localStorage, vision);
    applyVision(document.documentElement, vision);
    window.dispatchEvent(new Event(VISION_EVENT));
  }
</script>

<p class="section-label head">Reading</p>
<p class="hint">Make text easier to read. Each choice shows at once, here and everywhere. This browser only. Some people find the other letter shapes easier to read; try them and keep what helps.</p>
<div class="grid">
  <label>
    Letters
    <select bind:value={r.font} onchange={change}>
      <option value="standard">Standard</option>
      <option value="clear">Atkinson Hyperlegible (clear letters)</option>
      <option value="dyslexia">OpenDyslexic (weighted letters)</option>
    </select>
  </label>
  <label>
    Text size
    <select bind:value={r.size} onchange={change}>
      <option value="standard">Standard</option>
      <option value="larger">Larger</option>
      <option value="largest">Largest</option>
    </select>
  </label>
  <label>
    Spacing
    <select bind:value={r.spacing} onchange={change}>
      <option value="standard">Standard</option>
      <option value="wide">Wide</option>
      <option value="wider">Wider</option>
    </select>
  </label>
  <label>
    Weight
    <select bind:value={r.weight} onchange={change}>
      <option value="standard">Standard</option>
      <option value="bold">Bolder</option>
    </select>
  </label>
  <label>
    Alignment
    <select bind:value={r.align} onchange={change}>
      <option value="standard">Standard</option>
      <option value="left">Always from the left</option>
    </select>
  </label>
  <label>
    Line length
    <select bind:value={r.width} onchange={change}>
      <option value="standard">Standard</option>
      <option value="narrow">Narrower</option>
    </select>
  </label>
</div>
<p class="section-label head">Colours for colour vision</p>
<p class="hint">These sit on top of the colours you chose above and keep the main colours easy to tell apart. Nothing in FamLogic depends on colour alone. This browser only. They do not change the High contrast theme.</p>
<div class="grid">
  <label>
    Palette
    <select bind:value={vision} onchange={changeVision}>
      {#each visionIds as v (v)}<option value={v}>{visionName(v)}</option>{/each}
    </select>
  </label>
</div>
<p class="hint">{visionNote(vision)}</p>
<div class="swatches" aria-hidden="true"><span class="sw" style:background="var(--c-accent)"></span><span class="sw" style:background="var(--c-secondary)"></span><span class="sw" style:background="var(--c-danger)"></span></div>
<div class="preview" aria-label="Preview">
  <h3 class="ptitle">Dinner on Thursday</h3>
  <p>Sam is cooking pasta at six. Robin has swimming until half past five, so Jules will bring them home first. Bring the green bag.</p>
</div>
<div><button type="button" class="reset" onclick={reset} disabled={isStandard(r) && vision === 'standard'}>Back to standard</button></div>

<style>
  .head { margin: var(--s5) 0 var(--s2); }
  .hint { margin: 0 0 var(--s2); color: var(--c-muted); font-size: var(--font-hint); }
  .grid { display: flex; flex-wrap: wrap; gap: var(--s3); font-size: var(--font-hint); }
  label { display: grid; grid-template-columns: minmax(0, 1fr); gap: var(--s1); }
  select { font: inherit; min-height: var(--control-min); border: 2px solid transparent; border-radius: var(--r-field); background: var(--c-surface-2); color: var(--c-text); padding: 0 var(--s2); max-width: 100%; }
  .preview { margin: var(--s3) 0; padding: var(--s3) var(--s4); background: var(--c-surface-2); border-radius: var(--r-card); max-width: 36rem; }
  .ptitle { margin: 0 0 var(--s1); font-size: var(--font-card); }
  .preview p { margin: 0; }
  .swatches { display: flex; gap: var(--s2); margin: 0 0 var(--s2); }
  .sw { width: 3rem; height: 1.5rem; border-radius: 999px; border: 1px solid var(--c-line); }
  .reset { font: inherit; font-weight: 600; min-height: var(--control-min); padding: 0 var(--s3); border: 2px solid var(--c-line); border-radius: 999px; background: none; color: var(--c-text); cursor: pointer; }
  .reset:disabled { opacity: 0.55; cursor: default; }
</style>
