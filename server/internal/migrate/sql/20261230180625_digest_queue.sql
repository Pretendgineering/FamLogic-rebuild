-- Ordinary updates held for a person's digest (03J, IDEA-010). A row holds only what it is about (the area and the
-- record), never its words. Digests are built when they are sent, so a row is checked against current permissions then.
CREATE TABLE digest_queue (
  id         TEXT PRIMARY KEY,
  group_id   TEXT NOT NULL,
  account_id TEXT NOT NULL,
  category   TEXT NOT NULL,
  record_ref TEXT NOT NULL,
  created_at TEXT NOT NULL,
  settled_at TEXT,
  state      TEXT NOT NULL DEFAULT 'waiting' CHECK (state IN ('waiting', 'sent', 'dropped'))
);
CREATE INDEX digest_queue_waiting ON digest_queue (group_id, account_id) WHERE state = 'waiting';

-- Which slot ("morning" or "evening") of which local day has been sent to whom, so a slot goes out once.
CREATE TABLE digest_slots (
  group_id   TEXT NOT NULL,
  account_id TEXT NOT NULL,
  slot       TEXT NOT NULL,
  day        TEXT NOT NULL,
  PRIMARY KEY (group_id, account_id, slot, day)
);
