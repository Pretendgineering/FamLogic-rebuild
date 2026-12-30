import { describe, expect, it } from 'vitest';
import { pickPopup, popupWords } from './cameraPopup';

describe('camera pop-ups', () => {
  it('says what happened in plain words', () => {
    expect(popupWords('Front door', 'person')).toBe('Someone is at Front door');
    expect(popupWords('Front door', 'doorbell')).toBe('The doorbell was rung at Front door');
    expect(popupWords('Garage', 'Raccoon')).toBe('Garage: Raccoon');
  });
  it('shows the newest event, and none while the screen is asleep or quiet', () => {
    const e = [{ id: 3 }, { id: 9 }, { id: 5 }];
    expect(pickPopup(e, false)?.id).toBe(9);
    expect(pickPopup(e, true)).toBeNull();
    expect(pickPopup([], false)).toBeNull();
  });
});
