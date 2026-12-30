-- Recurring checklist resets (S11, spec 06V, IDEA-109). A checklist can start a fresh round on a schedule, by kind of day, or when a
-- person resets it early. The finished round is kept: what was ticked, by whom and when. Rounds only ever grow; nothing is rewritten.
CREATE TABLE checklist_resets (
    task_id        TEXT NOT NULL PRIMARY KEY,
    group_id       TEXT NOT NULL,
    set_by         TEXT NOT NULL,            -- the account the reset acts as, so it can only do what that person may
    rule           TEXT NOT NULL,
    start_local    TEXT NOT NULL,
    zone           TEXT NOT NULL,
    only_kinds     TEXT NOT NULL DEFAULT '[]',
    except_kinds   TEXT NOT NULL DEFAULT '[]',
    carry_over     INTEGER NOT NULL DEFAULT 0,
    round          INTEGER NOT NULL DEFAULT 1,
    round_started  TEXT NOT NULL,
    last_key       TEXT NOT NULL DEFAULT '', -- the occurrence that last reset it, so a retry never resets twice
    carried        INTEGER NOT NULL DEFAULT 0,
    updated_at     TEXT NOT NULL
) STRICT;

CREATE TABLE checklist_rounds (
    task_id     TEXT NOT NULL,
    round       INTEGER NOT NULL,
    group_id    TEXT NOT NULL,
    started_at  TEXT NOT NULL,
    ended_at    TEXT NOT NULL,
    how         TEXT NOT NULL,               -- schedule or manual
    done        INTEGER NOT NULL,
    total       INTEGER NOT NULL,
    items       TEXT NOT NULL,               -- JSON: id, text, done, by, at
    PRIMARY KEY (task_id, round)
) STRICT;
