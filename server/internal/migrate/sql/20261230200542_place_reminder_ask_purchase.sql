-- A leave reminder may ask "what did you buy?" (prototype parity). Existing reminders keep asking nothing.
ALTER TABLE place_reminders ADD COLUMN ask_purchase INTEGER NOT NULL DEFAULT 0;
