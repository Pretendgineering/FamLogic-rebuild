package calendar

import (
	"context"
	"fmt"
	"sort"
	"time"
)

// MaxAvailabilitySpan bounds one availability read (proposed: two weeks).
const MaxAvailabilitySpan = 14 * 24 * time.Hour

// Span is a stretch of time someone is busy.
type Span struct{ Start, End time.Time }

// MemberBusy is when one invitee is busy. It says only that they are, never with what.
type MemberBusy struct {
	MemberID string
	Busy     []Span
}

// Availability compares when the people on an event are free, for picking another time (06Q). Whoever may edit the
// event can ask, for the people on its invitation list and its owner. For each person it merges the timed events they
// are going to or may be going to into busy stretches: no titles, places, calendars or counts, so a private
// appointment shows only as time that is taken. The event itself, events they declined, all-day events and derived
// dates (such as birthdays) do not count (Proposed). It reads each person's own calendar as that person.
func (s *Service) Availability(ctx context.Context, a Actor, eventID string, from, to time.Time) ([]MemberBusy, error) {
	ev, err := s.GetEvent(ctx, a, eventID)
	if err != nil {
		return nil, err
	}
	if err := s.eventCan(ctx, a, ev, "edit_items"); err != nil {
		return nil, err
	}
	if !to.After(from) || to.Sub(from) > MaxAvailabilitySpan {
		return nil, fmt.Errorf("%w: compare up to %d days at a time", ErrBad, int(MaxAvailabilitySpan.Hours()/24))
	}
	set := map[string]bool{}
	if ev.Owner != "" {
		set[ev.Owner] = true
	}
	rows, err := s.DB.QueryContext(ctx, `SELECT member_id FROM calendar_invites WHERE event_id = ? AND occurrence = '' AND response <> 'not_attending'`, eventID)
	if err != nil {
		return nil, err
	}
	for rows.Next() {
		var m string
		if err := rows.Scan(&m); err != nil {
			rows.Close()
			return nil, err
		}
		set[m] = true
	}
	rows.Close()
	members := make([]string, 0, len(set))
	for m := range set {
		members = append(members, m)
	}
	sort.Strings(members)
	out := make([]MemberBusy, 0, len(members))
	for _, m := range members {
		var acc string
		if err := s.DB.QueryRowContext(ctx, `SELECT account_id FROM memberships WHERE id = ? AND group_id = ? AND removed_at IS NULL`, m, a.GroupID).Scan(&acc); err != nil {
			continue // left the group
		}
		declined := map[string]bool{}
		dr, err := s.DB.QueryContext(ctx, `SELECT event_id FROM calendar_invites WHERE member_id = ? AND occurrence = '' AND response = 'not_attending'`, m)
		if err != nil {
			return nil, err
		}
		for dr.Next() {
			var id string
			if err := dr.Scan(&id); err != nil {
				dr.Close()
				return nil, err
			}
			declined[id] = true
		}
		dr.Close()
		insts, err := s.Occurrences(ctx, Actor{AccountID: acc, GroupID: a.GroupID}, from, to)
		if err != nil {
			return nil, err
		}
		var spans []Span
		for _, in := range insts {
			if in.Derived || in.AllDay || in.EventID == eventID || declined[in.EventID] || !in.End.After(from) || !in.Start.Before(to) {
				continue
			}
			spans = append(spans, Span{Start: in.Start, End: in.End})
		}
		out = append(out, MemberBusy{MemberID: m, Busy: mergeSpans(spans)})
	}
	return out, nil
}

func mergeSpans(in []Span) []Span {
	if len(in) == 0 {
		return []Span{}
	}
	sort.Slice(in, func(i, j int) bool { return in[i].Start.Before(in[j].Start) })
	out := []Span{in[0]}
	for _, sp := range in[1:] {
		last := &out[len(out)-1]
		if !sp.Start.After(last.End) {
			if sp.End.After(last.End) {
				last.End = sp.End
			}
			continue
		}
		out = append(out, sp)
	}
	return out
}
