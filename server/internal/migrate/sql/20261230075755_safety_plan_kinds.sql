-- An arrival window can be limited to certain kinds of day (spec 06H, XC-DAYPROFILES): only on these, or never on these.
-- Both are JSON lists of day profile ids; an empty list means every day, as before. Away mode never switches a window off.
ALTER TABLE safety_plans ADD COLUMN only_kinds TEXT NOT NULL DEFAULT '[]';
ALTER TABLE safety_plans ADD COLUMN except_kinds TEXT NOT NULL DEFAULT '[]';
