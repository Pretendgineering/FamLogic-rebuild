// Camera pop-ups on a shared screen (IDEA-242). Plain rules, kept apart so they can be tested.

/** How long a pop-up stays before the screen goes back to what it was showing. */
export const POPUP_SECONDS = 20;
/** How often the screen asks whether anything happened. */
export const POPUP_ASK_SECONDS = 5;

const kinds: Record<string, string> = {
  person: 'Someone is at',
  car: 'A car is at',
  vehicle: 'A vehicle is at',
  package: 'A package is at',
  doorbell: 'The doorbell was rung at',
  motion: 'Something moved at',
  dog: 'A dog is at',
  cat: 'A cat is at',
};

/** What the pop-up says, in plain words. Any kind of object Frigate names that is not known is said as it is. */
export function popupWords(cameraName: string, label: string): string {
  const lead = kinds[label.toLowerCase()];
  return lead ? `${lead} ${cameraName}` : `${cameraName}: ${label}`;
}

/** The event to show out of those that arrived: the newest, and none while the screen is asleep or quiet. */
export function pickPopup<T extends { id: number }>(events: T[], suppressed: boolean): T | null {
  if (suppressed || events.length === 0) return null;
  return events.reduce((a, b) => (b.id > a.id ? b : a));
}
