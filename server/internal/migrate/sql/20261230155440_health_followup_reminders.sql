-- Follow-up reminders from visit notes (S29, spec 06AS, IDEA-164): one row per note and follow-up day, so the
-- reminder is sent once and a restart or a second sweep never tells anyone twice. A new follow-up day starts
-- again. Nothing from the note is copied here.
CREATE TABLE health_followup_reminders (
    appointment_id TEXT NOT NULL,
    follow_up_on   TEXT NOT NULL,
    account_id     TEXT NOT NULL,
    group_id       TEXT NOT NULL REFERENCES groups(id),
    sent_at        TEXT NOT NULL,
    PRIMARY KEY (appointment_id, follow_up_on)
) STRICT;
