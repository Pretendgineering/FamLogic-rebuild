-- Camera pop-ups on a shared screen (IDEA-242). A grant to show a camera is not a grant to pop it up:
-- an admin turns that on for one camera on one screen, and it starts off. Each alert is also kept for
-- a few minutes so a screen can ask what it missed; no picture is ever stored.
ALTER TABLE camera_display_grants ADD COLUMN popup INTEGER NOT NULL DEFAULT 0;

CREATE TABLE camera_screen_events (
    id        INTEGER PRIMARY KEY AUTOINCREMENT,
    camera_id TEXT NOT NULL REFERENCES cameras (id) ON DELETE CASCADE,
    label     TEXT NOT NULL,
    at        TEXT NOT NULL
) STRICT;
