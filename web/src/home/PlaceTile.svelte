<script lang="ts">
  // Put one tile exactly where it should go by typing or choosing its page, column, row and size.
  // An alternative to dragging and the Alt + arrow keys, for people who cannot drag (XC-ACCESS, IDEA-384).
  import { untrack } from 'svelte';
  import Button from '../ui/Button.svelte';
  import Dialog from '../ui/Dialog.svelte';
  import type { Item, Layout } from './grid';

  let { name, item, layout, pages, sizes, onplace, onclose }: {
    name: string;
    item: Item;
    layout: Layout;
    pages: number;
    sizes: string[];
    onplace: (p: { col: number; row: number; w: number; h: number }) => void;
    onclose: () => void;
  } = $props();

  // Opened fresh for one tile, so its starting values are read once.
  const start = untrack(() => item);
  const rows = untrack(() => layout.pageRows);
  const cols = untrack(() => layout.columns);
  const offered = untrack(() => (sizes.includes(`${start.w}x${start.h}`) ? sizes : [`${start.w}x${start.h}`, ...sizes]));
  let page = $state(Math.floor(start.row / rows) + 1);
  let col = $state(start.col + 1);
  let row = $state((start.row % rows) + 1);
  let size = $state(`${start.w}x${start.h}`);

  const whole = (n: number, lo: number, hi: number) => Math.max(lo, Math.min(hi, Number.isFinite(n) ? Math.round(n) : lo));
  function save() {
    const [w, h] = size.split('x').map(Number);
    const p = whole(page, 1, Math.max(pages, 1));
    onplace({ col: whole(col, 1, cols) - 1, row: (p - 1) * rows + whole(row, 1, rows) - 1, w, h });
  }
</script>

<Dialog open={true} title={`Place ${name}`} {onclose}>
  <p class="hint">Choose where this tile goes. A tile in the way moves down. Dragging and Alt with an arrow key still work.</p>
  <div class="grid">
    <label>Page<input type="number" inputmode="numeric" min="1" max={pages} bind:value={page} /></label>
    <label>Column (1 to {cols})<input type="number" inputmode="numeric" min="1" max={cols} bind:value={col} /></label>
    <label>Row (1 to {rows})<input type="number" inputmode="numeric" min="1" max={rows} bind:value={row} /></label>
    <label>
      Size
      <select bind:value={size}>
        {#each offered as s (s)}<option value={s}>{s.replace('x', ' wide by ')} high</option>{/each}
      </select>
    </label>
  </div>
  {#snippet actions()}
    <Button variant="secondary" onclick={onclose}>Cancel</Button>
    <Button onclick={save}>Place tile</Button>
  {/snippet}
</Dialog>

<style>
  .hint { margin: 0 0 var(--s3); color: var(--c-muted); font-size: var(--font-hint); }
  .grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: var(--s3); }
  label { display: grid; grid-template-columns: minmax(0, 1fr); gap: var(--s1); font-size: var(--font-hint); }
  input, select { font: inherit; min-height: var(--control-min); border: 2px solid transparent; border-radius: var(--r-field); background: var(--c-surface-2); color: var(--c-text); padding: 0 var(--s2); max-width: 100%; }
</style>
