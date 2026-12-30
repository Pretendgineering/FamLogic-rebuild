-- An optional daily "Who's home for dinner?" poll on the day's dinner (IDEA-128). Off until a planner turns it on;
-- the poll is made as the person who turned it on.
CREATE TABLE meal_dinner_poll (
  group_id TEXT PRIMARY KEY,
  member_id TEXT NOT NULL,
  enabled INTEGER NOT NULL DEFAULT 0,
  ask_hour INTEGER NOT NULL DEFAULT 8,
  close_hour INTEGER NOT NULL DEFAULT 15
);

CREATE TABLE meal_dinner_poll_asked (
  group_id TEXT NOT NULL,
  entry_id TEXT NOT NULL,
  day TEXT NOT NULL,
  PRIMARY KEY (group_id, entry_id)
);
