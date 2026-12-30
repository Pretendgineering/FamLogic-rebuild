// The person's clock style in the group they are looking at ("12", "24" or "phone"), kept where every screen
// that shows a time can read it. SignedIn sets it when the group changes and Settings sets it when the person
// chooses. Reading it inside a screen keeps that screen up to date.
import { hour12For, type ClockStyle } from './clockStyle';

let style = $state<ClockStyle>('12');

export const setClockPref = (s: ClockStyle): void => {
  style = s;
};

// Pass as `hour12` to Intl and toLocale...String: true for 12-hour, false for 24-hour, undefined to follow the device.
export const clockHour12 = (): boolean | undefined => hour12For(style);
