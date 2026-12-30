package journeys

import (
	"context"
	"time"

	"github.com/pretendgineering/famlogic/server/internal/records"
)

// LeaveAgainAfter is how long after one automatic start the same trip stays quiet, so standing on the edge of a place never
// starts it twice.
const LeaveAgainAfter = 60 * time.Minute

// Left is told that a person has settled outside a saved place they were at. Every saved trip of theirs that is set to start on leaving
// it starts now, exactly as if they had tapped it: the same people are told, with the same grants, and nothing more. A trip does
// not start again while one from it is still going or began within the last hour.
func (s *Service) Left(ctx context.Context, a records.Actor, member, place string) error {
	rows, err := s.DB.QueryContext(ctx, `SELECT id, auto_started_at FROM saved_journeys WHERE owner = ? AND group_id = ? AND starts_on_leaving = ? AND removed_at IS NULL`, member, a.GroupID, place)
	if err != nil {
		return err
	}
	type due struct{ id, last string }
	var list []due
	for rows.Next() {
		var d due
		if err := rows.Scan(&d.id, &d.last); err != nil {
			rows.Close()
			return err
		}
		list = append(list, d)
	}
	rows.Close()
	for _, d := range list {
		if d.last != "" && s.now().Sub(parse(d.last)) < LeaveAgainAfter {
			continue
		}
		var active int
		x, err := s.loadSaved(ctx, member, a.GroupID, d.id)
		if err != nil {
			continue
		}
		if err := s.DB.QueryRowContext(ctx, `SELECT COUNT(*) FROM journeys WHERE owner = ? AND status = 'active' AND destination = ?`, member, x.Destination).Scan(&active); err != nil {
			return err
		}
		if active > 0 {
			continue
		}
		if _, err := s.DB.ExecContext(ctx, `UPDATE saved_journeys SET auto_started_at = ? WHERE id = ?`, stamp(s.now()), d.id); err != nil {
			return err
		}
		if _, err := s.StartSaved(ctx, a, d.id); err != nil {
			continue // a trip that cannot start now (a recipient left, the right was withdrawn) is left alone
		}
	}
	return nil
}
