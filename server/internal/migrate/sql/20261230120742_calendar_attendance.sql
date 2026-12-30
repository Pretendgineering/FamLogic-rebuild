-- Attendance notes for calendar events (06Q): which invitees came, noted by the people who may edit the event after
-- it has started. A new table only; nothing existing is changed, so a database that already holds data is
-- unaffected. The invitation rows are not touched, so an RSVP stays as answered.
CREATE TABLE calendar_attendance (
    event_id   TEXT NOT NULL,
    member_id  TEXT NOT NULL REFERENCES memberships (id),
    occurrence TEXT NOT NULL DEFAULT '',
    status     TEXT NOT NULL CHECK (status IN ('came', 'did_not_come')),
    marked_by  TEXT NOT NULL REFERENCES memberships (id),
    marked_at  TEXT NOT NULL,
    PRIMARY KEY (event_id, member_id, occurrence)
) STRICT, WITHOUT ROWID;
