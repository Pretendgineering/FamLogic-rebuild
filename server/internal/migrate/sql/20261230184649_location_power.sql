-- Battery-aware sharing (S19, spec 06F, IDEA-043): a person's own battery-saving plan and the optional low-battery note to the people who
-- already see their battery. Nothing here shares anything new: the note only goes to people the person already shares battery with.
CREATE TABLE location_power (
    membership_id TEXT NOT NULL PRIMARY KEY,
    group_id      TEXT NOT NULL,
    low_percent   INTEGER NOT NULL DEFAULT 20,
    critical_percent INTEGER NOT NULL DEFAULT 10,
    saver         TEXT NOT NULL DEFAULT 'off' CHECK (saver IN ('off', 'saver', 'minimal')),
    min_interval_sec INTEGER NOT NULL DEFAULT 0,
    low_alert     INTEGER NOT NULL DEFAULT 0 CHECK (low_alert IN (0, 1)),
    told          INTEGER NOT NULL DEFAULT 0,    -- 0 none, 1 told low, 2 told critical; reset when charging or recovered
    updated_at    TEXT NOT NULL
) STRICT;
