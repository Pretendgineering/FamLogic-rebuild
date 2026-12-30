package journeys

import (
	"context"
	"time"

	"github.com/pretendgineering/famlogic/server/internal/records"
)

// Past is one finished journey of mine, for filtering my own location history to the time of a trip.
type Past struct {
	ID          string `json:"id"`
	Destination string `json:"destination"`
	StartedAt   string `json:"startedAt"`
	EndedAt     string `json:"endedAt"`
	Status      string `json:"status"`
}

// PastOn lists my journeys that began on a UTC day and have ended. Only mine: the time window of someone else's trip is not
// something a history grant opens.
func (s *Service) PastOn(ctx context.Context, a records.Actor, day string) ([]Past, error) {
	d, err := time.Parse("2006-01-02", day)
	if err != nil {
		return nil, ErrBad
	}
	if err := s.may(ctx, a); err != nil {
		return nil, err
	}
	me, err := s.member(ctx, a)
	if err != nil {
		return nil, err
	}
	rows, err := s.DB.QueryContext(ctx, `SELECT id, destination, started_at, ended_at, status FROM journeys
		WHERE owner = ? AND group_id = ? AND status != 'active' AND ended_at != '' AND started_at >= ? AND started_at < ? ORDER BY started_at, id`,
		me, a.GroupID, stamp(d), stamp(d.AddDate(0, 0, 1)))
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	out := []Past{}
	for rows.Next() {
		var p Past
		if err := rows.Scan(&p.ID, &p.Destination, &p.StartedAt, &p.EndedAt, &p.Status); err != nil {
			return nil, err
		}
		out = append(out, p)
	}
	return out, rows.Err()
}
