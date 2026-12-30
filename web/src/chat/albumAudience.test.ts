import { describe, expect, it } from 'vitest';
import { addable, albumSeenBy } from './albumAudience';

describe('adding a chat picture to an album', () => {
  it('says who will see it before anything is copied', () => {
    expect(albumSeenBy({ private: true }, 'Cedar')).toBe('Only you can see it.');
    expect(albumSeenBy({ private: false }, 'Cedar')).toContain('Everyone in Cedar can see it');
  });
  it('offers only albums the person may add to', () => {
    expect(addable([{ canAdd: true, n: 1 }, { canAdd: false, n: 2 }])).toEqual([{ canAdd: true, n: 1 }]);
  });
});
