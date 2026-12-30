package calendar

import (
	"context"
	"database/sql"
	"fmt"
	"time"

	"github.com/pretendgineering/famlogic/server/internal/jobs"
)

// Attendance (spec 06Q "attendance tracking", Proposed): after an event has started, the people who may edit it can
// note which invitees came and which did not, for the whole event or for one date of a repeating one. It is a
// private note for the organisers: invitees, and anyone who can merely see the event, never read it (not even
// their own mark), nobody is told, and it changes nothing else (an RSVP stays as answered). A mark can be cleared.
const (
	AttendedCame   = "came"
	AttendedDidNot = "did_not_come"
)

// Attendance is one organiser's note about one invitee at one date.
type Attendance struct {
	MemberID   string
	Occurrence string // empty for the whole event
	Status     string
	MarkedBy   string
	MarkedAt   time.Time
}

// startOf is when the event, or one date of it, begins, as an instant.
func (e Event) startOf(occurrence string) (time.Time, error) {
	key := occurrence
	if key == "" {
		key = e.Start
		if e.AllDay || len(key) == len("2006-01-02") {
			key += "T00:00:00"
		}
	}
	k, err := jobs.ParseLocal(key)
	if err != nil {
		return time.Time{}, err
	}
	sc, err := e.schedule()
	if err != nil {
		return time.Time{}, err
	}
	return k.In(sc.Zone), nil
}

// SetAttendance records, changes or (with an empty status) clears the mark for one invitee.
func (s *Service) SetAttendance(ctx context.Context, a Actor, eventID, occurrence, memberID, status string) error {
	if status != "" && status != AttendedCame && status != AttendedDidNot {
		return fmt.Errorf("%w: mark came or did not come, or clear it", ErrBad)
	}
	ev, err := s.GetEvent(ctx, a, eventID)
	if err != nil {
		return err
	}
	if err := s.eventCan(ctx, a, ev, "edit_items"); err != nil {
		return ErrNotAllowed
	}
	if occurrence != "" && (ev.Rule == "" && len(ev.RDates) == 0 || !ev.isOccurrence(occurrence)) {
		return fmt.Errorf("%w: %s is not one of this event's dates", ErrBad, occurrence)
	}
	if occurrence == "" && (ev.Rule != "" || len(ev.RDates) > 0) {
		return fmt.Errorf("%w: choose which date of the repeating event", ErrBad)
	}
	start, err := ev.startOf(occurrence)
	if err != nil {
		return err
	}
	if s.now().Before(start) {
		return fmt.Errorf("%w: attendance can be noted once the event has started", ErrBad)
	}
	if ok, err := s.isInvited(ctx, eventID, memberID); err != nil {
		return err
	} else if !ok {
		return fmt.Errorf("%w: only someone invited can be marked", ErrBad)
	}
	if status == "" {
		_, err = s.DB.ExecContext(ctx, `DELETE FROM calendar_attendance WHERE event_id = ? AND member_id = ? AND occurrence = ?`, eventID, memberID, occurrence)
		return err
	}
	me, err := s.membership(ctx, a)
	if err != nil {
		return err
	}
	_, err = s.DB.ExecContext(ctx, `INSERT INTO calendar_attendance (event_id, member_id, occurrence, status, marked_by, marked_at) VALUES (?, ?, ?, ?, ?, ?)
		ON CONFLICT (event_id, member_id, occurrence) DO UPDATE SET status = excluded.status, marked_by = excluded.marked_by, marked_at = excluded.marked_at`,
		eventID, memberID, occurrence, status, me, s.now().UTC().Format(time.RFC3339Nano))
	return err
}

// Attendance lists the marks on an event, for the people who may edit it. Nobody else reads them.
func (s *Service) Attendance(ctx context.Context, a Actor, eventID string) ([]Attendance, error) {
	ev, err := s.GetEvent(ctx, a, eventID)
	if err != nil {
		return nil, err
	}
	if err := s.eventCan(ctx, a, ev, "edit_items"); err != nil {
		return nil, ErrNotAllowed
	}
	rows, err := s.DB.QueryContext(ctx, `SELECT member_id, occurrence, status, marked_by, marked_at FROM calendar_attendance WHERE event_id = ? ORDER BY occurrence, member_id`, eventID)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	out := []Attendance{}
	for rows.Next() {
		var x Attendance
		var at sql.NullString
		if err := rows.Scan(&x.MemberID, &x.Occurrence, &x.Status, &x.MarkedBy, &at); err != nil {
			return nil, err
		}
		if at.Valid {
			x.MarkedAt, _ = time.Parse(time.RFC3339Nano, at.String)
		}
		out = append(out, x)
	}
	return out, rows.Err()
}
