-- A group's parent PIN (spec 06AX/06AZ, "a family parent PIN unlocks settings on a child's device or a display"):
-- one per group, set by a Group Admin and kept hashed like any PIN, plus a count of wrong tries per member so it
-- cannot be guessed. New tables only, so existing databases are unchanged.
CREATE TABLE parent_pins (
  group_id TEXT PRIMARY KEY,
  salt BLOB NOT NULL,
  hash BLOB NOT NULL,
  set_by TEXT NOT NULL,
  updated_at TEXT NOT NULL
);
CREATE TABLE parent_pin_tries (
  group_id TEXT NOT NULL,
  membership_id TEXT NOT NULL,
  failures INTEGER NOT NULL DEFAULT 0,
  locked_until TEXT,
  PRIMARY KEY (group_id, membership_id)
);
