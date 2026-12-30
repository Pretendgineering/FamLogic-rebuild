-- Feed post retention (S21, spec 06N): a group may choose to remove posts after a period. Off by default:
-- post_days 0 keeps posts for good, and every existing group keeps that. A change that removes more waits a week
-- (post_removals_from) before anything is removed. Only adds columns with safe defaults; no row is touched.
ALTER TABLE feed_settings ADD COLUMN post_days INTEGER NOT NULL DEFAULT 0;
ALTER TABLE feed_settings ADD COLUMN post_removals_from TEXT NOT NULL DEFAULT '';
