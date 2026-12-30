import { appLocale } from './locale.svelte';
// The person's own clock style (the "display.clock_style" setting): "12" (the default, as the clock always was),
// "24", or "phone" to follow the device.

export type ClockStyle = 'phone' | '12' | '24';

export const readClockStyle = (value: unknown): ClockStyle => (value === '24' || value === 'phone' ? value : '12');

// hour12 for Intl: true for the 12-hour clock, false for 24, and undefined to let the device decide.
export const hour12For = (style: ClockStyle): boolean | undefined => (style === '12' ? true : style === '24' ? false : undefined);

// Whether a clock shows 24 hours. A tile's own choice wins over the person's style, and the phone's way is the
// fallback.
export const hour24For = (style: ClockStyle, tileChoice: boolean | undefined, deviceIs24: boolean): boolean =>
  tileChoice !== undefined ? tileChoice : style === 'phone' ? deviceIs24 : style === '24';

export const deviceUses24 = (): boolean => {
  try {
    return new Intl.DateTimeFormat(appLocale(), { hour: 'numeric' }).resolvedOptions().hourCycle?.startsWith('h2') === true;
  } catch {
    return false;
  }
};
