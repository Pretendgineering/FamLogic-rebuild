<script lang="ts">
  // Regional formats (XC-LANG, IDEA-382): how dates, times and numbers are written, and which day a week starts on.
  // Kept in this browser. It never changes what anyone has written, only how it is shown.
  import { t } from '../i18n';
  import { regions, defaultLocalePrefs, type LocalePrefs } from '../lib/locale';
  import { localePrefs, setLocalePrefs } from '../lib/locale.svelte';
  let p = $state<LocalePrefs>({ ...localePrefs() });
  const change = () => setLocalePrefs(p);
  const reset = () => {
    p = { ...defaultLocalePrefs };
    change();
  };
  const sample = $derived(new Date(2026, 11, 28, 15, 5).toLocaleString(p.region === 'device' ? undefined : p.region, { dateStyle: 'full', timeStyle: 'short' }));
  const number = $derived((1234567.5).toLocaleString(p.region === 'device' ? undefined : p.region));
</script>

<p class="section-label head">{t('region.title')}</p>
<p class="hint">{t('region.hint')}</p>
<div class="grid">
  <label>
    {t('region.region')}
    <select bind:value={p.region} onchange={change}>
      <option value="device">{t('region.device')}</option>
      {#each regions as r (r.tag)}<option value={r.tag}>{r.label}</option>{/each}
    </select>
  </label>
  <label>
    {t('region.week')}
    <select bind:value={p.week} onchange={change}>
      <option value="region">{t('region.week.region')}</option>
      <option value="0">{t('region.week.sunday')}</option>
      <option value="1">{t('region.week.monday')}</option>
      <option value="6">{t('region.week.saturday')}</option>
    </select>
  </label>
</div>
<p class="sample" aria-live="polite">{t('region.sample', { date: sample, number })}</p>
<div><button type="button" class="reset" onclick={reset} disabled={p.region === 'device' && p.week === 'region'}>{t('common.reset')}</button></div>

<style>
  .head { margin: var(--s5) 0 var(--s2); }
  .hint, .sample { margin: 0 0 var(--s2); color: var(--c-muted); font-size: var(--font-hint); }
  .grid { display: flex; flex-wrap: wrap; gap: var(--s3); font-size: var(--font-hint); margin-bottom: var(--s2); }
  label { display: grid; grid-template-columns: minmax(0, 1fr); gap: var(--s1); }
  select { font: inherit; min-height: var(--control-min); border: 2px solid transparent; border-radius: var(--r-field); background: var(--c-surface-2); color: var(--c-text); padding: 0 var(--s2); max-width: 100%; }
  .reset { font: inherit; font-weight: 600; min-height: var(--control-min); padding: 0 var(--s3); border: 2px solid var(--c-line); border-radius: 999px; background: none; color: var(--c-text); cursor: pointer; }
  .reset:disabled { opacity: 0.55; cursor: default; }
</style>
