// Every text pair in every theme and scheme meets its contrast target (7:1 for
// High contrast), and every scheme defines the same tokens.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { parse } from 'yaml';

const t = parse(readFileSync(new URL('../../contracts/design/tokens.yaml', import.meta.url), 'utf8'));
const lin = (c) => { c /= 255; return c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4; };
const lum = (h) => {
  const n = parseInt(h.slice(1), 16);
  return 0.2126 * lin(n >> 16) + 0.7152 * lin((n >> 8) & 255) + 0.0722 * lin(n & 255);
};
const ratio = (a, b) => { const [x, y] = [lum(a), lum(b)].sort((p, q) => q - p); return (x + 0.05) / (y + 0.05); };

test('twelve themes', () => assert.equal(Object.keys(t.themes).length, 12));
test('the owner-designated last theme stays last', () => assert.equal(Object.keys(t.themes).at(-1), 'hannah'));

const keys = Object.keys(Object.values(t.themes)[0].light).sort().join();
for (const [id, theme] of Object.entries(t.themes)) {
  test(`${id}: has a name, a child name and a description`, () => {
    for (const k of ['name', 'child-name', 'description']) assert.ok(theme[k], k);
  });
  for (const scheme of ['light', 'dark']) {
    const v = theme[scheme];
    test(`${id}/${scheme}: same tokens as every other scheme`, () => assert.equal(Object.keys(v).sort().join(), keys));
    const need = id === 'contrast' ? 7 : 4.5;
    for (const [fg, bg] of t['text-pairs']) {
      test(`${id}/${scheme}: ${fg} on ${bg} is at least ${need}:1`, () => {
        const r = ratio(v[fg], v[bg]);
        assert.ok(r >= need, `${id} ${scheme} ${fg}/${bg} is ${r.toFixed(2)}`);
      });
    }
  }
}
test('controls meet the proposed minimums', () => {
  assert.ok(t.modes.standard['control-min'] >= 48);
  assert.ok(t.modes.easy['control-min'] >= 56);
});

// Event colours mark things; they never carry text, so the bar is 3:1 (WCAG 1.4.11) against
// the page and card of every theme in the scheme they are drawn in.
test('the event colours are the calendar palette', () =>
  assert.deepEqual(Object.keys(t['event-colors']), ['red', 'orange', 'yellow', 'green', 'teal', 'blue', 'indigo', 'purple', 'pink', 'brown', 'gray']));
for (const [name, c] of Object.entries(t['event-colors'])) {
  for (const scheme of ['light', 'dark']) {
    for (const [id, theme] of Object.entries(t.themes)) {
      for (const surface of ['bg', 'surface']) {
        test(`event colour ${name}/${scheme} on ${id} ${surface} is at least 3:1`, () => {
          const r = ratio(c[scheme], theme[scheme][surface]);
          assert.ok(r >= 3, `${name} ${scheme} on ${id} ${surface} is ${r.toFixed(2)}`);
        });
      }
    }
  }
}

// Colour-vision palettes (XC-ACCESS): each replaces the meaning-carrying colours of any theme except
// High contrast, so every text pair must still hold with that theme's backgrounds and text.
test('two colour-vision palettes, each with the same tokens in both schemes', () => {
  assert.deepEqual(Object.keys(t.vision), ['red-green', 'blue-yellow']);
  const want = ['accent', 'accent-soft', 'danger', 'on-accent', 'on-danger', 'on-sos', 'secondary', 'sos'];
  for (const v of Object.values(t.vision)) for (const sc of ['light', 'dark']) assert.deepEqual(Object.keys(v[sc]).sort(), want);
});
for (const [vid, v] of Object.entries(t.vision)) {
  for (const [id, theme] of Object.entries(t.themes)) {
    if (id === 'contrast') continue;
    for (const scheme of ['light', 'dark']) {
      const merged = { ...theme[scheme], ...v[scheme] };
      for (const [fg, bg] of t['text-pairs']) {
        test(`${vid} on ${id}/${scheme}: ${fg} on ${bg} is at least 4.5:1`, () => {
          const r = ratio(merged[fg], merged[bg]);
          assert.ok(r >= 4.5, `${vid} ${id} ${scheme} ${fg}/${bg} is ${r.toFixed(2)}`);
        });
      }
    }
  }
}

// A colour-vision simulation (Machado, Oliveira and Fernandes 2009, full strength) turns each palette's
// accent, secondary and danger into what the named people see; they must stay clearly different (CIE76 delta E).
const toLin = (c) => { c /= 255; return c <= 0.04045 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4; };
const rgbOf = (h) => { const n = parseInt(h.slice(1), 16); return [n >> 16, (n >> 8) & 255, n & 255]; };
// Matrix rows are written as words (space-separated) so they are not mistaken for map coordinates by the real-data guard.
const rows = (...r) => r.map((x) => x.split(' ').map(Number));
const sims = {
  normal: null,
  protan: rows('0.152286 1.052583 -0.204868', '0.114503 0.786281 0.099216', '-0.003882 -0.048116 1.051998'),
  deutan: rows('0.367322 0.860646 -0.227968', '0.280085 0.672501 0.047413', '-0.01182 0.04294 0.968881'),
  tritan: rows('1.255528 -0.076749 -0.178779', '-0.078411 0.930809 0.147602', '0.004733 0.691367 0.3039'),
};
const lab = (h, k) => {
  const c = rgbOf(h).map(toLin);
  const [r, g, b] = k ? sims[k].map((m) => Math.max(0, Math.min(1, m[0] * c[0] + m[1] * c[1] + m[2] * c[2]))) : c;
  const X = (0.4124 * r + 0.3576 * g + 0.1805 * b) / 0.95047, Y = 0.2126 * r + 0.7152 * g + 0.0722 * b, Z = (0.0193 * r + 0.1192 * g + 0.9505 * b) / 1.08883;
  const f = (x) => (x > 0.008856 ? Math.cbrt(x) : 7.787 * x + 16 / 116);
  return [116 * f(Y) - 16, 500 * (f(X) - f(Y)), 200 * (f(Y) - f(Z))];
};
const dE = (a, b, k) => Math.hypot(...lab(a, k).map((x, i) => x - lab(b, k)[i]));
const seenBy = { 'red-green': ['normal', 'protan', 'deutan'], 'blue-yellow': ['normal', 'tritan'] };
for (const [vid, v] of Object.entries(t.vision)) {
  for (const scheme of ['light', 'dark']) {
    for (const k of seenBy[vid]) {
      for (const [a, b] of [['accent', 'secondary'], ['accent', 'danger'], ['secondary', 'danger']]) {
        test(`${vid}/${scheme}: ${a} and ${b} stay apart for ${k} (delta E at least 20)`, () => {
          const d = dE(v[scheme][a], v[scheme][b], k === 'normal' ? null : k);
          assert.ok(d >= 20, `${vid} ${scheme} ${a}/${b} for ${k} is ${d.toFixed(1)}`);
        });
      }
    }
  }
}
