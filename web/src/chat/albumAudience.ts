// What a person is told before a chat picture is copied into an album (IDEA-066): who will be able to see it.
// The copy takes the album's audience, not the chat's, so it is said plainly first.
import type { Album } from '../api/client';

export function albumSeenBy(a: Pick<Album, 'private'>, groupName: string): string {
  return a.private ? 'Only you can see it.' : `Everyone in ${groupName} can see it, and it can show on screens the group has set up for that album.`;
}

/** Albums a person may add to; the server decides again when they do. */
export const addable = <T extends Pick<Album, 'canAdd'>>(list: T[]): T[] => list.filter((a) => a.canAdd);
