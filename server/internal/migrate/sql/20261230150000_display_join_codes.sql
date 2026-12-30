-- A short-lived group invitation shown as a QR code on one shared screen (spec 06AX/06B, IDEA-324).
-- The invitation is an ordinary one that always waits for a Group Admin's approval. The row only
-- lets that one screen show it; it is removed as soon as the invitation is used, expires or is
-- cancelled. The token is kept here, not only hashed, so the screen can draw it, and only for those minutes.
CREATE TABLE display_join_codes (
    display_id    TEXT PRIMARY KEY REFERENCES displays (id),
    invitation_id TEXT NOT NULL REFERENCES invitations (id),
    token         TEXT NOT NULL,
    created_at    TEXT NOT NULL
) STRICT;
