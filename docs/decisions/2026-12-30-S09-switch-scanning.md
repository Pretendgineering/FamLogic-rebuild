# Switch scanning (web)

| Date | Decision | Where it lives |
|---|---|---|
| 2026-12-30 | Optional single-switch scanning in Appearance, off by default: a highlight steps through the page's buttons and fields every 1, 2, 3 or 5 seconds; Space or Enter (what a one-switch device sends) chooses; Escape pauses and resumes; an open dialog is scanned alone; a text field being typed in is left alone until Escape. Built on the page's own focus so screen readers announce each control. Coordinator's pick under the spec's "compatible single-switch scanning". Two-switch and row-column scanning, and timeouts, are not built. | `web/src/ui/scan.ts`, `web/src/screens/InputSettings.svelte` |
