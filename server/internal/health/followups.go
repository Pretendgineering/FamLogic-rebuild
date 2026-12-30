package health

import (
	"context"
	"database/sql"
	"time"

	"github.com/pretendgineering/famlogic/server/internal/notify"
)

// SweepFollowUps tells each person once, on or after the day they chose, that a reminder they set is due. The notice
// carries no words from the note and no word about Health: it only points at the reminder, which they open in the
// app. A note marked done, or one a carer added, sends nothing. It returns how many people it told.
func (s *Service) SweepFollowUps(ctx context.Context, now time.Time) (int, error) {
	if s.Notify == nil || s.DB == nil {
		return 0, nil
	}
	rows, err := s.DB.QueryContext(ctx, `SELECT id FROM groups WHERE archived_at IS NULL ORDER BY id`)
	if err != nil {
		return 0, err
	}
	var groups []string
	for rows.Next() {
		var id string
		if err := rows.Scan(&id); err != nil {
			rows.Close()
			return 0, err
		}
		groups = append(groups, id)
	}
	rows.Close()
	today := now.UTC().Format("2006-01-02")
	told := 0
	for _, group := range groups {
		recs, err := s.Records.ListUnfiltered(ctx, group, Family)
		if err != nil {
			return told, err
		}
		for _, r := range recs {
			if str(r.Payload, "type") != typeAppointment {
				continue
			}
			ap := appointmentOf(r)
			if ap.FollowUp == "" || ap.FollowUp > today || ap.Done {
				continue
			}
			var account string
			var gone int
			err := s.DB.QueryRowContext(ctx, `SELECT account_id, removed_at IS NOT NULL OR (suspended_at IS NOT NULL AND (suspended_until IS NULL OR suspended_until > ?))
				FROM memberships WHERE id = ? AND group_id = ?`, now.UTC().Format(time.RFC3339Nano), r.OwnerID, group).Scan(&account, &gone)
			if err == sql.ErrNoRows || (err == nil && gone != 0) {
				continue
			} else if err != nil {
				return told, err
			}
			var one int
			err = s.DB.QueryRowContext(ctx, `SELECT 1 FROM health_followup_reminders WHERE appointment_id = ? AND follow_up_on = ?`, ap.ID, ap.FollowUp).Scan(&one)
			if err == nil {
				continue
			} else if err != sql.ErrNoRows {
				return told, err
			}
			if _, _, err := s.Notify.Notify(ctx, notify.Notice{GroupID: group, AccountID: account, Category: Family, RecordRef: ap.ID, Priority: notify.Normal}); err != nil {
				return told, err
			}
			if _, err := s.DB.ExecContext(ctx, `INSERT INTO health_followup_reminders (appointment_id, follow_up_on, account_id, group_id, sent_at) VALUES (?, ?, ?, ?, ?)`,
				ap.ID, ap.FollowUp, account, group, now.UTC().Format(time.RFC3339Nano)); err != nil {
				return told, err
			}
			told++
		}
	}
	return told, nil
}
