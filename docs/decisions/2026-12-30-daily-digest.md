# Daily digest of ordinary updates (03J, IDEA-010)

Date: 30 December 2026. Status: Proposed (engineering picks inside the approved scope).

- Per person and per group, two new settings: `notice.digest.mode` (off, digest only, both; default off) and `notice.digest.when` (morning, evening, both; default evening). Off means nothing changes for anyone.
- Only ordinary updates wait. Important and urgent notices, essential routines and anything that was only going to be counted are never held. In digest-only mode the group's unread count still rises as updates come in.
- Slots are fixed at about 8 am and 6 pm in the person's notification time zone (the same zone as quiet hours). Custom times and several schedules are not built yet.
- A digest is built when it is sent. Each waiting update is checked against the person's current permissions and membership, and anything they can no longer see is left out. A person who is away keeps their digest until they are back. The queue holds only the area and the record id, never the words.
- The digest says only how many updates it holds (and which group), at the person's own preview level, so a Hidden level says only that something arrived. It is not sent while outbound channels are held after a restore, and the demo sends none.
- Not built: per-module digest settings, custom times, links into the digest, Steward summaries.
