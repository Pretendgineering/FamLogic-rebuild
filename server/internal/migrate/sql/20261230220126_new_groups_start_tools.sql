-- A newly set up group starts with the built tools the prototype showed straight away: Family meetings, Progress tracker and
-- Screen time (Fuel and mileage and Weather alerts are listed but not built, so they cannot start on). Only groups created from now
-- on; every existing group keeps exactly what its Group Admins chose, and a Group Admin can switch each one off. Screen time on
-- changes nothing for anyone: it only acts on a device a guardian sets up for their child.
CREATE TRIGGER groups_start_with_tools AFTER INSERT ON groups
BEGIN
    INSERT INTO group_tools (group_id, tool_id, enabled, changed_by, changed_at)
    SELECT NEW.id, t.id, 1, 'system', NEW.created_at FROM (SELECT 'meeting' AS id UNION ALL SELECT 'progress' UNION ALL SELECT 'screentime') AS t;
END;
