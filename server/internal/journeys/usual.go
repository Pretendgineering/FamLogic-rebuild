package journeys

import (
	"context"
	"sort"
	"strings"
	"time"

	"github.com/pretendgineering/famlogic/server/internal/records"
)

// Arrival prediction from the family's own data (IDEA-041). There is no routing service and nothing leaves the server:
// the estimate is the usual time of this person's own earlier trips that ended in an arrival at the same destination.
const (
	usualTrips   = 10 // the most recent trips looked at
	usualNeeded  = 3  // fewer than this is not enough to say "usually"
	usualMinimum = 1  // a trip shorter than a minute was a tap, not a journey
)

// Usual is the time a person's trips to one destination usually take. Minutes is zero when there is too little to say.
type Usual struct {
	Minutes int `json:"minutes"`
	Trips   int `json:"trips"`
}

// Usual looks only at the person's own finished trips. It never reads anyone else's, and it reads no positions.
func (s *Service) Usual(ctx context.Context, a records.Actor, destination, placeID string) (Usual, error) {
	if err := s.may(ctx, a); err != nil {
		return Usual{}, err
	}
	me, err := s.member(ctx, a)
	if err != nil {
		return Usual{}, err
	}
	destination = strings.TrimSpace(destination)
	if len(destination) > maxText || len(placeID) > maxText || (destination == "" && placeID == "") {
		return Usual{}, ErrBad
	}
	q := `SELECT started_at, ended_at FROM journeys WHERE owner = ? AND group_id = ? AND status = 'arrived' AND ended_at != '' AND `
	args := []any{me, a.GroupID}
	if placeID != "" {
		q += `place_id = ?`
		args = append(args, placeID)
	} else {
		q += `lower(destination) = lower(?)`
		args = append(args, destination)
	}
	rows, err := s.DB.QueryContext(ctx, q+` ORDER BY ended_at DESC LIMIT ?`, append(args, usualTrips)...)
	if err != nil {
		return Usual{}, err
	}
	defer rows.Close()
	var mins []int
	for rows.Next() {
		var from, to string
		if err := rows.Scan(&from, &to); err != nil {
			return Usual{}, err
		}
		f, e1 := time.Parse(time.RFC3339, from)
		t, e2 := time.Parse(time.RFC3339, to)
		if e1 != nil || e2 != nil {
			continue
		}
		m := int(t.Sub(f).Round(time.Minute) / time.Minute)
		if m >= usualMinimum && m <= MaxMinutes {
			mins = append(mins, m)
		}
	}
	if err := rows.Err(); err != nil {
		return Usual{}, err
	}
	if len(mins) < usualNeeded {
		return Usual{Trips: len(mins)}, nil
	}
	sort.Ints(mins)
	return Usual{Minutes: mins[len(mins)/2], Trips: len(mins)}, nil
}
