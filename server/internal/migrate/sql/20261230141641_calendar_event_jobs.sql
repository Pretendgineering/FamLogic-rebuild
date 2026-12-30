-- Jobs on a calendar event (spec 06P, "Assign gives responsibility for specific duties"): short things that need
-- doing for an event, each held by one invited person or open to be taken. A new table only; nothing existing is
-- changed, so a database that already holds data is unaffected.
CREATE TABLE calendar_jobs (
    id         TEXT PRIMARY KEY,
    event_id   TEXT NOT NULL,
    occurrence TEXT NOT NULL DEFAULT '',
    title      TEXT NOT NULL,
    assignee   TEXT NOT NULL DEFAULT '',
    done_at    TEXT NOT NULL DEFAULT '',
    done_by    TEXT NOT NULL DEFAULT '',
    created_by TEXT NOT NULL REFERENCES memberships (id),
    created_at TEXT NOT NULL
) STRICT, WITHOUT ROWID;
CREATE INDEX calendar_jobs_event ON calendar_jobs (event_id, occurrence, created_at);
