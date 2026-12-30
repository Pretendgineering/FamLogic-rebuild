-- A routine for everyone can be shown on a shared screen; off until someone who may edit it turns it on.
ALTER TABLE routines ADD COLUMN on_screens INTEGER NOT NULL DEFAULT 0;
