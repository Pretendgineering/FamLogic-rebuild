// Package wrapup is the optional end-of-day wrap-up for grown-ups (spec 06AD, prototype parity). A person turns it on
// for themselves and picks an hour. At that hour in their home time zone they get a notice that carries no content;
// the day's summary is read from the app and shows only what that person may already see. It changes nothing.
package wrapup

import (
	"context"
	"database/sql"
	"errors"
	"fmt"
	"time"

	"github.com/pretendgineering/famlogic/server/internal/calendar"
	"github.com/pretendgineering/famlogic/server/internal/jobs"
	"github.com/pretendgineering/famlogic/server/internal/notify"
	"github.com/pretendgineering/famlogic/server/internal/records"
	"github.com/pretendgineering/famlogic/server/internal/tasks"
)

var (
	ErrBad        = errors.New("that wrap-up is not valid")
	ErrNotAllowed = records.ErrNotAllowed
)

// Pref is one person's setting.
type Pref struct {
	Enabled bool
	Hour    int
}

// Summary is the day as one person may see it.
type Summary struct {
	Day       string
	Done      int
	StillDue  int
	Tomorrow  []string
	MoreAfter int
}

// Tasks lists the tasks a person may read; Events the calendar occurrences in a window.
type Tasks interface {
	List(ctx context.Context, a records.Actor, tab string) ([]tasks.Task, error)
}
type Events interface {
	Occurrences(ctx context.Context, a records.Actor, from, to time.Time) ([]calendar.Instance, error)
}
type Notifier interface {
	Notify(ctx context.Context, n notify.Notice) (notify.Outcome, int, error)
}

// Service holds the settings and sends the notices.
type Service struct {
	DB     *sql.DB
	Allow  records.Authorize
	Tasks  Tasks
	Events Events
	Notify Notifier
	// Zone is a person's home time zone; nil means UTC.
	Zone func(ctx context.Context, group, member string) string
	Now  func() time.Time
}

const (
	Job    = "wrapup.send"
	Source = "wrapup.send"
	// RecordRef is what the notice points at; the app opens the wrap-up from it.
	RecordRef = "wrapup"
)

func (s *Service) now() time.Time {
	if s.Now != nil {
		return s.Now()
	}
	return time.Now()
}

// grownUp: a person who may add shared tasks. A younger person's wrap-up is not offered.
func (s *Service) grownUp(ctx context.Context, a records.Actor) bool {
	ok, err := s.Allow(ctx, a.AccountID, a.GroupID, tasks.Family, "create_shared")
	return err == nil && ok
}

func (s *Service) member(ctx context.Context, a records.Actor) (string, error) {
	var id string
	err := s.DB.QueryRowContext(ctx, `SELECT id FROM memberships WHERE group_id = ? AND account_id = ? AND removed_at IS NULL`, a.GroupID, a.AccountID).Scan(&id)
	if errors.Is(err, sql.ErrNoRows) {
		return "", ErrNotAllowed
	}
	return id, err
}

func (s *Service) loc(ctx context.Context, group, member string) *time.Location {
	if s.Zone != nil {
		if l, err := time.LoadLocation(s.Zone(ctx, group, member)); err == nil {
			return l
		}
	}
	return time.UTC
}

// Get returns the caller's setting.
func (s *Service) Get(ctx context.Context, a records.Actor) (Pref, error) {
	if _, err := s.member(ctx, a); err != nil {
		return Pref{}, err
	}
	var p Pref
	err := s.DB.QueryRowContext(ctx, `SELECT hour FROM wrapup_prefs WHERE group_id = ? AND account_id = ?`, a.GroupID, a.AccountID).Scan(&p.Hour)
	if errors.Is(err, sql.ErrNoRows) {
		return Pref{Hour: 20}, nil
	}
	p.Enabled = err == nil
	return p, err
}

// Set turns the caller's wrap-up on or off and chooses the hour (0 to 23).
func (s *Service) Set(ctx context.Context, a records.Actor, in Pref) (Pref, error) {
	if _, err := s.member(ctx, a); err != nil {
		return Pref{}, err
	}
	if in.Hour < 0 || in.Hour > 23 {
		return Pref{}, fmt.Errorf("%w: choose an hour from 0 to 23", ErrBad)
	}
	if !in.Enabled {
		_, err := s.DB.ExecContext(ctx, `DELETE FROM wrapup_prefs WHERE group_id = ? AND account_id = ?`, a.GroupID, a.AccountID)
		return Pref{Hour: in.Hour}, err
	}
	if !s.grownUp(ctx, a) {
		return Pref{}, ErrNotAllowed
	}
	_, err := s.DB.ExecContext(ctx, `INSERT INTO wrapup_prefs (group_id, account_id, hour) VALUES (?, ?, ?)
		ON CONFLICT(group_id, account_id) DO UPDATE SET hour = excluded.hour`, a.GroupID, a.AccountID, in.Hour)
	return in, err
}

// Today builds the caller's summary for their own current day.
func (s *Service) Today(ctx context.Context, a records.Actor) (Summary, error) {
	mid, err := s.member(ctx, a)
	if err != nil {
		return Summary{}, err
	}
	if !s.grownUp(ctx, a) {
		return Summary{}, ErrNotAllowed
	}
	loc := s.loc(ctx, a.GroupID, mid)
	now := s.now().In(loc)
	day := now.Format("2006-01-02")
	out := Summary{Day: day}
	for _, tab := range []string{"tasks", "chores"} {
		list, err := s.Tasks.List(ctx, a, tab)
		if err != nil {
			continue // a tool that is off, or a tab the person may not read, is left out
		}
		for _, t := range list {
			if t.Status == tasks.StatusDone {
				if at, err := time.Parse(time.RFC3339, t.CompletedAt); err == nil && at.In(loc).Format("2006-01-02") == day {
					out.Done++
				}
				continue
			}
			if len(t.Due) >= 10 && t.Due[:10] <= day {
				out.StillDue++
			}
		}
	}
	if s.Events != nil {
		from := time.Date(now.Year(), now.Month(), now.Day(), 0, 0, 0, 0, loc).AddDate(0, 0, 1)
		if inst, err := s.Events.Occurrences(ctx, a, from, from.AddDate(0, 0, 1)); err == nil {
			for _, i := range inst {
				if len(out.Tomorrow) < 3 {
					out.Tomorrow = append(out.Tomorrow, i.Title)
				} else {
					out.MoreAfter++
				}
			}
		}
	}
	return out, nil
}

// Send tells each person whose hour it is, once a day, in their own zone. A person who may no longer
// add shared tasks, or has left, gets nothing. It returns how many notices it sent.
func (s *Service) Send(ctx context.Context) (int, error) {
	if s.Notify == nil {
		return 0, nil
	}
	rows, err := s.DB.QueryContext(ctx, `SELECT p.group_id, p.account_id, m.id, p.hour FROM wrapup_prefs p
		JOIN memberships m ON m.group_id = p.group_id AND m.account_id = p.account_id AND m.removed_at IS NULL`)
	if err != nil {
		return 0, err
	}
	type want struct {
		group, account, member string
		hour                   int
	}
	var all []want
	for rows.Next() {
		var w want
		if err := rows.Scan(&w.group, &w.account, &w.member, &w.hour); err != nil {
			rows.Close()
			return 0, err
		}
		all = append(all, w)
	}
	rows.Close()
	sent := 0
	for _, w := range all {
		now := s.now().In(s.loc(ctx, w.group, w.member))
		if now.Hour() != w.hour {
			continue
		}
		day := now.Format("2006-01-02")
		res, err := s.DB.ExecContext(ctx, `INSERT INTO wrapup_sent (group_id, account_id, day) VALUES (?, ?, ?)
			ON CONFLICT(group_id, account_id) DO UPDATE SET day = excluded.day WHERE wrapup_sent.day < excluded.day`, w.group, w.account, day)
		if err != nil {
			return sent, err
		}
		if n, _ := res.RowsAffected(); n == 0 {
			continue // already told today
		}
		a := records.Actor{AccountID: w.account, GroupID: w.group}
		if !s.grownUp(ctx, a) {
			continue
		}
		if _, _, err := s.Notify.Notify(ctx, notify.Notice{GroupID: w.group, AccountID: w.account, Category: tasks.Family, RecordRef: RecordRef, Priority: notify.Normal, Preview: "How today went"}); err != nil {
			return sent, err
		}
		sent++
	}
	return sent, nil
}

// Register adds the hourly job to the engine; call it before the loop starts.
func (s *Service) Register(e *jobs.Engine) {
	e.Register(Job, func(ctx context.Context, r jobs.Run) error {
		_, err := s.Send(ctx)
		return err
	})
}

// EnsureSource creates or refreshes the hourly sweep. One missed while the server was down runs once.
func EnsureSource(ctx context.Context, e *jobs.Engine) error {
	return e.Put(ctx, jobs.Source{Key: Source, Kind: Job, Start: "2026-01-01T00:00:00", Zone: "UTC",
		Rule: "FREQ=DAILY;BYHOUR=0,1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16,17,18,19,20,21,22,23;BYMINUTE=0", CatchUp: jobs.RunOnce, Grace: 30 * time.Minute})
}
