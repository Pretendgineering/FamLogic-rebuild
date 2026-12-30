-- The yearly privacy check-up (S19, spec 06F, IDEA-320). Only when each person last finished it is kept; what it shows is read fresh
-- from the settings each time, so it can never be out of date and holds no copy of anyone's choices.
CREATE TABLE privacy_checkups (
    membership_id TEXT NOT NULL PRIMARY KEY,
    group_id      TEXT NOT NULL,
    last_done_at  TEXT NOT NULL
) STRICT;
