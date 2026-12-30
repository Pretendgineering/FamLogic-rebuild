package calendar

import (
	"context"
	"database/sql"

	"github.com/pretendgineering/famlogic/server/internal/policy"
	"github.com/pretendgineering/famlogic/server/internal/records"
)

const backfillKey = "family_calendar_backfill"

// BackfillFamilyCalendars gives a shared Family calendar to each group that has never had a calendar of any
// kind, once per database. A new group gets one when it is made; this is for the groups that were made before
// that, so their first day is not a dead end. It only adds one record and touches no existing row.
//
// Groups with any sign of a calendar are skipped, deleted ones included (a family that removed theirs on
// purpose does not get one back): any calendar record of the group, even deleted, or any audit entry about a
// calendar. The marker is written at the end of the first run, so the step never runs again, and a calendar
// deleted later stays deleted. It returns how many groups gained one.
func (s *Service) BackfillFamilyCalendars(ctx context.Context) (int, error) {
	var done int
	if err := s.DB.QueryRowContext(ctx, `SELECT COUNT(*) FROM app_meta WHERE key = ?`, backfillKey).Scan(&done); err != nil {
		return 0, err
	}
	if done > 0 {
		return 0, nil
	}
	rows, err := s.DB.QueryContext(ctx, `SELECT g.id,
			(SELECT m.account_id FROM memberships m WHERE m.group_id = g.id AND m.is_group_admin = 1 AND m.removed_at IS NULL
				AND m.suspended_at IS NULL ORDER BY m.created_at, m.id LIMIT 1)
		FROM groups g
		WHERE g.archived_at IS NULL
		AND NOT EXISTS (SELECT 1 FROM records r WHERE r.group_id = g.id AND r.family = ?)
		AND NOT EXISTS (SELECT 1 FROM audit_log a WHERE a.group_id = g.id AND (a.action LIKE '%calendar%' OR a.target LIKE '%calendar%'))
		ORDER BY g.id`, Family)
	if err != nil {
		return 0, err
	}
	type todo struct{ group, admin string }
	var work []todo
	for rows.Next() {
		var g string
		var admin sql.NullString
		if err := rows.Scan(&g, &admin); err != nil {
			rows.Close()
			return 0, err
		}
		if admin.Valid {
			work = append(work, todo{g, admin.String})
		}
	}
	rows.Close()
	if err := rows.Err(); err != nil {
		return 0, err
	}
	made := 0
	for _, w := range work {
		a := records.Actor{AccountID: w.admin, GroupID: w.group}
		if _, err := s.CreateCalendar(ctx, a, CalendarInput{Name: "Family", Color: "blue", Audience: &policy.Audience{Kind: policy.AudienceEveryone}, ChangeID: "family-calendar:" + w.group}); err != nil {
			continue // best effort: this group keeps working without one, and has no marker of its own to retry
		}
		made++
	}
	_, err = s.DB.ExecContext(ctx, `INSERT INTO app_meta (key, value) VALUES (?, 'done') ON CONFLICT (key) DO NOTHING`, backfillKey)
	return made, err
}
