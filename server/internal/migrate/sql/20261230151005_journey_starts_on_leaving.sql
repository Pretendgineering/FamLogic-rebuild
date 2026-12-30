-- Saved journeys can start by themselves when their owner leaves a saved place (S19, spec journeys, IDEA-042 departure automation).
-- It is opt in, per saved trip, and starts the same trip the person would start by hand: only the people they chose are told.
ALTER TABLE saved_journeys ADD COLUMN starts_on_leaving TEXT NOT NULL DEFAULT '';
ALTER TABLE saved_journeys ADD COLUMN auto_started_at TEXT NOT NULL DEFAULT '';
