# Interface strings: how to add them

The web app is written in English and is ready for other languages (spec XC-LANG, IDEA-382). Only English has to be complete for launch.

- **New screens may use `t()`; old screens move over later.** Stage 2 of languages moves the rest, once the feature work slows down. Don't move a screen another thread is changing.
- **Add the words to `web/src/i18n/en.ts`** under a key `screen.thing`, then use `t('screen.thing')` (import from `../i18n`). Put `{name}` placeholders in the text and pass them as `t('screen.thing', { name })`; never join pieces of a sentence in code, because other languages order words differently.
- **Plurals:** write `screen.items.one` and `screen.items.other` (and `zero`, `two`, `few`, `many` where a language needs them) and call `plural('screen.items', n)`; `{n}` is filled for you.
- **Fallback:** a language only needs the keys it has. A missing key shows the English words, never a blank or the key. `addCatalog('es', {...})` adds a translation and `setLanguage('es')` selects it (the person's own choice arrives with stage 2).
- **Family content is never translated here.** Messages, notes, names and records stay as written.
- **Copy rules still apply** ([`Copy.md`](Copy.md)): plain words, no emoji, empty and error lines worded the same on web and Android.
- Region and formats (dates, times, numbers, week start) are separate: pass `appLocale()` to `Intl` (Style Guide §9).

Example: `web/src/screens/RegionSettings.svelte`.
