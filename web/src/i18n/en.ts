// English, the language every screen is written in and the fallback for every other language.
// A key is `screen.thing`. Values may hold {name} placeholders. Plural forms use `one`/`other` (and more
// where a language needs them) under the same key, see `plural` in `i18n/index.ts`.
export const en = {
  'region.title': 'Region and formats',
  'region.hint': 'How dates, times and numbers are written. Words in the app stay in English for now.',
  'region.region': 'Region',
  'region.device': 'Same as this device',
  'region.week': 'Week starts on',
  'region.week.region': 'Follow the region',
  'region.week.sunday': 'Sunday',
  'region.week.monday': 'Monday',
  'region.week.saturday': 'Saturday',
  'region.sample': 'Looks like: {date} · {number}',
  'common.reset': 'Back to standard',
} as const;
export type MessageKey = keyof typeof en;
