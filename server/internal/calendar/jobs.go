package calendar

import (
	"context"
	"database/sql"
	"fmt"
	"strings"
	"time"
	"unicode/utf8"

	"github.com/pretendgineering/famlogic/server/internal/ids"
)

// Jobs on an event (spec 06P "Assign gives responsibility for specific duties", Proposed): short things that need
// doing for an event ("bring the cups"), for the whole event or for one date of a repeating one. Each job is held
// by one invited person or is open for an invitee to take. People who may edit the event add, rename, assign and
// remove jobs; an invitee may take an open job, give back their own, and tick their own as done; an editor may tick
// any. Seeing the jobs is the same audience as seeing who was asked (the organisers and the invitees), and a job
// grants nothing: its holder is already someone invited. Nobody is notified (Notify is its own control).
const (
	MaxJobsPerDate  = 20
	MaxJobTitleRune = 100
)

// Job is one thing to do.
type Job struct {
	ID         string
	EventID    string
	Occurrence string // empty for the whole event
	Title      string
	Assignee   string // membership id, empty while open
	DoneAt     time.Time
	DoneBy     string
	CreatedBy  string
}

func (j Job) Done() bool { return !j.DoneAt.IsZero() }

func cleanJobTitle(t string) (string, error) {
	t = strings.TrimSpace(t)
	if t == "" || utf8.RuneCountInString(t) > MaxJobTitleRune || strings.ContainsRune(t, 0) || strings.ContainsAny(t, "\r\n") {
		return "", fmt.Errorf("%w: give the job a short name of up to %d characters", ErrBad, MaxJobTitleRune)
	}
	return t, nil
}

// jobAudience says whether the actor may read the jobs: the invitees, and the people who may edit the event.
func (s *Service) jobAudience(ctx context.Context, a Actor, eventID string) (Event, bool, string, error) {
	ev, err := s.GetEvent(ctx, a, eventID)
	if err != nil {
		return Event{}, false, "", err
	}
	me, err := s.membership(ctx, a)
	if err != nil {
		return Event{}, false, "", err
	}
	invited, err := s.isInvited(ctx, eventID, me)
	if err != nil {
		return Event{}, false, "", err
	}
	editor := s.eventCan(ctx, a, ev, "edit_items") == nil
	if !invited && !editor {
		return Event{}, false, "", ErrNotAllowed
	}
	return ev, editor, me, nil
}

// Jobs lists the jobs of an event.
func (s *Service) Jobs(ctx context.Context, a Actor, eventID string) ([]Job, error) {
	if _, _, _, err := s.jobAudience(ctx, a, eventID); err != nil {
		return nil, err
	}
	rows, err := s.DB.QueryContext(ctx, `SELECT id, occurrence, title, assignee, done_at, done_by, created_by FROM calendar_jobs WHERE event_id = ? ORDER BY occurrence, created_at, id`, eventID)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	out := []Job{}
	for rows.Next() {
		j := Job{EventID: eventID}
		var done string
		if err := rows.Scan(&j.ID, &j.Occurrence, &j.Title, &j.Assignee, &done, &j.DoneBy, &j.CreatedBy); err != nil {
			return nil, err
		}
		if done != "" {
			j.DoneAt, _ = time.Parse(time.RFC3339Nano, done)
		}
		out = append(out, j)
	}
	return out, rows.Err()
}

// checkDate makes sure the date fits the event: a repeating event's jobs belong to one of its dates.
func checkJobDate(ev Event, occurrence string) error {
	repeats := ev.Rule != "" || len(ev.RDates) > 0
	if occurrence != "" && (!repeats || !ev.isOccurrence(occurrence)) {
		return fmt.Errorf("%w: %s is not one of this event's dates", ErrBad, occurrence)
	}
	if occurrence == "" && repeats {
		return fmt.Errorf("%w: choose which date of the repeating event", ErrBad)
	}
	return nil
}

// AddJob adds a job, optionally held by an invited person.
func (s *Service) AddJob(ctx context.Context, a Actor, eventID, occurrence, title, assignee string) (Job, error) {
	ev, editor, me, err := s.jobAudience(ctx, a, eventID)
	if err != nil {
		return Job{}, err
	}
	if !editor {
		return Job{}, ErrNotAllowed
	}
	title, err = cleanJobTitle(title)
	if err != nil {
		return Job{}, err
	}
	if err := checkJobDate(ev, occurrence); err != nil {
		return Job{}, err
	}
	if assignee != "" {
		if ok, err := s.isInvited(ctx, eventID, assignee); err != nil {
			return Job{}, err
		} else if !ok {
			return Job{}, fmt.Errorf("%w: only someone invited can hold a job", ErrBad)
		}
	}
	var n int
	if err := s.DB.QueryRowContext(ctx, `SELECT COUNT(*) FROM calendar_jobs WHERE event_id = ? AND occurrence = ?`, eventID, occurrence).Scan(&n); err != nil {
		return Job{}, err
	}
	if n >= MaxJobsPerDate {
		return Job{}, fmt.Errorf("%w: up to %d jobs for one date", ErrBad, MaxJobsPerDate)
	}
	id := ids.New("jb", s.now())
	if _, err := s.DB.ExecContext(ctx, `INSERT INTO calendar_jobs (id, event_id, occurrence, title, assignee, created_by, created_at) VALUES (?, ?, ?, ?, ?, ?, ?)`,
		id, eventID, occurrence, title, assignee, me, s.now().UTC().Format(time.RFC3339Nano)); err != nil {
		return Job{}, err
	}
	return Job{ID: id, EventID: eventID, Occurrence: occurrence, Title: title, Assignee: assignee, CreatedBy: me}, nil
}

// JobChange is what an editor may change; a nil field is left as it is, and an empty Assignee gives the job back.
type JobChange struct {
	Title    *string
	Assignee *string
}

func (s *Service) loadJob(ctx context.Context, eventID, jobID string) (Job, error) {
	j := Job{ID: jobID, EventID: eventID}
	var done string
	err := s.DB.QueryRowContext(ctx, `SELECT occurrence, title, assignee, done_at, done_by, created_by FROM calendar_jobs WHERE id = ? AND event_id = ?`, jobID, eventID).
		Scan(&j.Occurrence, &j.Title, &j.Assignee, &done, &j.DoneBy, &j.CreatedBy)
	if err == sql.ErrNoRows {
		return Job{}, ErrNotFound
	}
	if err != nil {
		return Job{}, err
	}
	if done != "" {
		j.DoneAt, _ = time.Parse(time.RFC3339Nano, done)
	}
	return j, nil
}

// EditJob renames a job or hands it to someone else (editors only).
func (s *Service) EditJob(ctx context.Context, a Actor, eventID, jobID string, c JobChange) error {
	_, editor, _, err := s.jobAudience(ctx, a, eventID)
	if err != nil {
		return err
	}
	if !editor {
		return ErrNotAllowed
	}
	j, err := s.loadJob(ctx, eventID, jobID)
	if err != nil {
		return err
	}
	if c.Title != nil {
		t, err := cleanJobTitle(*c.Title)
		if err != nil {
			return err
		}
		j.Title = t
	}
	if c.Assignee != nil {
		if *c.Assignee != "" {
			if ok, err := s.isInvited(ctx, eventID, *c.Assignee); err != nil {
				return err
			} else if !ok {
				return fmt.Errorf("%w: only someone invited can hold a job", ErrBad)
			}
		}
		if *c.Assignee != j.Assignee {
			// A new holder starts fresh: the job is not done for them yet.
			j.DoneAt, j.DoneBy = time.Time{}, ""
		}
		j.Assignee = *c.Assignee
	}
	done := ""
	if !j.DoneAt.IsZero() {
		done = j.DoneAt.UTC().Format(time.RFC3339Nano)
	}
	_, err = s.DB.ExecContext(ctx, `UPDATE calendar_jobs SET title = ?, assignee = ?, done_at = ?, done_by = ? WHERE id = ?`, j.Title, j.Assignee, done, j.DoneBy, jobID)
	return err
}

// TakeJob lets an invitee (or an editor) take an open job, or give their own back.
func (s *Service) TakeJob(ctx context.Context, a Actor, eventID, jobID string, take bool) error {
	_, editor, me, err := s.jobAudience(ctx, a, eventID)
	if err != nil {
		return err
	}
	invited, err := s.isInvited(ctx, eventID, me)
	if err != nil {
		return err
	}
	if !invited {
		return fmt.Errorf("%w: only someone invited can take a job", ErrBad)
	}
	j, err := s.loadJob(ctx, eventID, jobID)
	if err != nil {
		return err
	}
	if take {
		if j.Assignee != "" && j.Assignee != me {
			return fmt.Errorf("%w: somebody already has that job", ErrBad)
		}
		_, err = s.DB.ExecContext(ctx, `UPDATE calendar_jobs SET assignee = ? WHERE id = ?`, me, jobID)
		return err
	}
	if j.Assignee != me && !editor {
		return ErrNotAllowed
	}
	_, err = s.DB.ExecContext(ctx, `UPDATE calendar_jobs SET assignee = '', done_at = '', done_by = '' WHERE id = ?`, jobID)
	return err
}

// SetJobDone ticks a job or takes the tick away: the holder or an editor.
func (s *Service) SetJobDone(ctx context.Context, a Actor, eventID, jobID string, done bool) error {
	_, editor, me, err := s.jobAudience(ctx, a, eventID)
	if err != nil {
		return err
	}
	j, err := s.loadJob(ctx, eventID, jobID)
	if err != nil {
		return err
	}
	if j.Assignee != me && !editor {
		return ErrNotAllowed
	}
	if done {
		_, err = s.DB.ExecContext(ctx, `UPDATE calendar_jobs SET done_at = ?, done_by = ? WHERE id = ?`, s.now().UTC().Format(time.RFC3339Nano), me, jobID)
		return err
	}
	_, err = s.DB.ExecContext(ctx, `UPDATE calendar_jobs SET done_at = '', done_by = '' WHERE id = ?`, jobID)
	return err
}

// DeleteJob removes a job (editors only).
func (s *Service) DeleteJob(ctx context.Context, a Actor, eventID, jobID string) error {
	_, editor, _, err := s.jobAudience(ctx, a, eventID)
	if err != nil {
		return err
	}
	if !editor {
		return ErrNotAllowed
	}
	if _, err := s.loadJob(ctx, eventID, jobID); err != nil {
		return err
	}
	_, err = s.DB.ExecContext(ctx, `DELETE FROM calendar_jobs WHERE id = ?`, jobID)
	return err
}
