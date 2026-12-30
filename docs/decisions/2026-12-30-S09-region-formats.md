# Region and formats (languages, stage 1)

| Date | Decision | Where it lives |
|---|---|---|
| 2026-12-30 | Languages are built in stages. Stage 1: Settings, Appearance, Region and formats: one region (or the device's) drives every date, time and number, and the week start (Calendar). Kept in this browser for now; saving it per person on the server comes with the language choice. The region list is short and fixed; right-to-left regions join it with their interface languages. Later: 2 central strings and a language per person and per shared display with English fallback; 3 right-to-left layouts; 4 a way to contribute translations. Coordinator's order, not yet seen by Taylor. | `web/src/lib/locale.ts`, `locale.svelte.ts`, `web/src/screens/RegionSettings.svelte` |
