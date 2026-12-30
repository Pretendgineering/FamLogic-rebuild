-- An optional end-of-day wrap-up, one person at a time. A person with a row here gets a notice at their chosen hour
-- in their home time zone; the notice holds no content, and the summary is read from the app. Nobody has a row until
-- they turn it on, so existing data is untouched.
CREATE TABLE wrapup_prefs (
  group_id TEXT NOT NULL,
  account_id TEXT NOT NULL,
  hour INTEGER NOT NULL DEFAULT 20,
  PRIMARY KEY (group_id, account_id)
);

CREATE TABLE wrapup_sent (
  group_id TEXT NOT NULL,
  account_id TEXT NOT NULL,
  day TEXT NOT NULL,
  PRIMARY KEY (group_id, account_id)
);
