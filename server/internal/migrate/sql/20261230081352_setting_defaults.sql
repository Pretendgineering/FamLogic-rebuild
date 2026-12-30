-- A Group Admin's default for a personal setting, used for every member who has not chosen for themselves. A member's own
-- choice and a lock both still come first; nothing already chosen changes.
CREATE TABLE setting_defaults (
    group_id   TEXT NOT NULL,
    key        TEXT NOT NULL,
    value      TEXT NOT NULL,
    changed_by TEXT NOT NULL,
    changed_at TEXT NOT NULL,
    PRIMARY KEY (group_id, key)
) STRICT, WITHOUT ROWID;
