-- Savings goals for stars (S14, spec 06Y, IDEA-104). A person picks one catalog reward to save toward and sees progress against
-- their own balance. The goal is a label on the one ledger, never a second balance: nothing here moves a star. When earmark is on,
-- spending the stars set aside for the goal on something else needs an adult to approve it. Ids and a flag only, no words.
CREATE TABLE star_goals (
    member_id  TEXT NOT NULL PRIMARY KEY REFERENCES memberships(id),
    group_id   TEXT NOT NULL REFERENCES groups(id),
    item_id    TEXT NOT NULL REFERENCES reward_catalog(id),
    earmark    INTEGER NOT NULL DEFAULT 0 CHECK (earmark IN (0, 1)),
    created_at TEXT NOT NULL
) STRICT;
