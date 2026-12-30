-- Chat sends that carry a change id (S18). A phone that queues messages offline sends each with the id it made, so a repeat of the
-- same send returns the original instead of posting twice. Only the id of the thing sent is kept here, never its words.
CREATE TABLE chat_changes (
    membership_id TEXT NOT NULL,
    change_id     TEXT NOT NULL,
    kind          TEXT NOT NULL,            -- message or scheduled
    group_id      TEXT NOT NULL,
    ref_id        TEXT NOT NULL DEFAULT '', -- empty while the first send is still being made
    created_at    TEXT NOT NULL,
    PRIMARY KEY (membership_id, change_id, kind)
) STRICT;
