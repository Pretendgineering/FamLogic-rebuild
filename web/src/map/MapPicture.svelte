<script lang="ts">
  // A map picture, only when the server admin has switched map pictures on. The pictures come
  // straight from the tile address, so the tile server learns this device's address and roughly the
  // area shown. The list under it says the same in words, so nothing depends on the picture.
  import { plan, tileUrl, type Pt } from './tiles';

  // A route is drawn as a line with a marker at the chosen moment; the words under it say the same.
  let { points, template, attribution, path = [], cursor = -1 }: { points: Pt[]; template: string; attribution: string; path?: Pt[]; cursor?: number } = $props();
  const p = $derived(plan(points, path));
  const here = $derived(p && cursor >= 0 && cursor < p.trail.length ? p.trail[cursor] : null);
</script>

{#if p}
  <figure class="pic" aria-label="Map picture">
    <div class="frame" style="aspect-ratio: 1 / 1" aria-hidden="true">
      <div class="grid" style="width: {p.size}px; height: {p.size}px">
        {#each p.tiles as t (t.left + ':' + t.top)}
          <img src={tileUrl(template, p.zoom, t.x, t.y)} alt="" width="256" height="256" loading="lazy" referrerpolicy="no-referrer" style="left: {t.left}px; top: {t.top}px" />
        {/each}
        {#if p.trail.length > 1}
          <svg class="trail" width={p.size} height={p.size} viewBox="0 0 {p.size} {p.size}"><polyline points={p.trail.map((t) => `${t.left},${t.top}`).join(' ')} /></svg>
        {/if}
        {#if here}<span class="pin" style="left: {here.left}px; top: {here.top}px"><span class="dot now"></span><span class="tag">{here.label}</span></span>{/if}
        {#each p.pins as pin (pin.label)}
          <span class="pin" style="left: {pin.left}px; top: {pin.top}px"><span class="dot"></span><span class="tag">{pin.label}</span></span>
        {/each}
      </div>
    </div>
    <figcaption>{attribution}</figcaption>
  </figure>
{/if}

<style>
  .pic { margin: 0; display: grid; gap: var(--s1); min-width: 0; }
  .frame { position: relative; overflow: hidden; border: 1px solid var(--c-line); border-radius: var(--r-field); width: 100%; max-width: 32rem; container-type: inline-size; }
  .grid { position: absolute; left: 50%; top: 50%; transform: translate(-50%, -50%); }
  img { position: absolute; display: block; }
  .trail { position: absolute; left: 0; top: 0; pointer-events: none; }
  .trail polyline { fill: none; stroke: var(--c-accent); stroke-width: 4; stroke-linejoin: round; stroke-linecap: round; opacity: 0.8; }
  .dot.now { width: 18px; height: 18px; background: var(--c-secondary); }
  .pin { position: absolute; transform: translate(-50%, -100%); display: grid; justify-items: center; }
  .dot { width: 14px; height: 14px; border-radius: 50%; background: var(--c-accent); border: 2px solid var(--c-surface); }
  .tag { background: var(--c-surface); color: var(--c-text); border: 1px solid var(--c-line); border-radius: var(--r-field); padding: 0 var(--s1); font-size: var(--font-hint); white-space: nowrap; }
  figcaption { color: var(--c-muted); font-size: var(--font-hint); }
</style>
