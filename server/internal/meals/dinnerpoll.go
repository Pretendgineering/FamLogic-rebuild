package meals

import (
	"context"
	"database/sql"
	"fmt"
	"strings"
	"time"

	"github.com/pretendgineering/famlogic/server/internal/jobs"
	"github.com/pretendgineering/famlogic/server/internal/polls"
	"github.com/pretendgineering/famlogic/server/internal/records"
)

// DinnerPoll is the group's optional daily "Who's home for dinner?" poll (IDEA-128). It is off until a
// planner turns it on. Each day, from the ask hour in the home time zone of the person who turned it on,
// the day's Dinner meal gets one poll that closes at the close hour. Closing it changes nothing: sending
// the count to the meal's servings stays a deliberate step.
type DinnerPoll struct {
	Enabled   bool
	AskHour   int
	CloseHour int
}

// DefaultDinnerPoll is what a group has until a planner chooses.
var DefaultDinnerPoll = DinnerPoll{AskHour: 8, CloseHour: 15}

// DinnerPollJob and DinnerPollSource name the hourly sweep on the job engine.
const (
	DinnerPollJob    = "meals.dinnerpoll"
	DinnerPollSource = "meals.dinnerpoll"
)

// DinnerPoll returns the group's setting.
func (s *Service) DinnerPoll(ctx context.Context, a records.Actor) (DinnerPoll, error) {
	if _, err := s.me(ctx, a); err != nil {
		return DinnerPoll{}, err
	}
	if !s.may(ctx, a, "view") {
		return DinnerPoll{}, ErrNotAllowed
	}
	return s.dinnerPoll(ctx, a.GroupID)
}

func (s *Service) dinnerPoll(ctx context.Context, group string) (DinnerPoll, error) {
	d := DefaultDinnerPoll
	var on int
	err := s.DB.QueryRowContext(ctx, `SELECT enabled, ask_hour, close_hour FROM meal_dinner_poll WHERE group_id = ?`, group).Scan(&on, &d.AskHour, &d.CloseHour)
	if err == sql.ErrNoRows {
		return DefaultDinnerPoll, nil
	}
	d.Enabled = on == 1
	return d, err
}

// SetDinnerPoll turns the daily poll on or off and chooses the hours. Needs create_shared, like the meal slots.
func (s *Service) SetDinnerPoll(ctx context.Context, a records.Actor, in DinnerPoll) (DinnerPoll, error) {
	me, err := s.me(ctx, a)
	if err != nil {
		return DinnerPoll{}, err
	}
	if !s.may(ctx, a, "create_shared") {
		return DinnerPoll{}, ErrNotAllowed
	}
	if in.AskHour < 0 || in.AskHour > 22 || in.CloseHour <= in.AskHour || in.CloseHour > 23 {
		return DinnerPoll{}, fmt.Errorf("%w: ask between 0 and 22 and close later the same day", ErrBad)
	}
	on := 0
	if in.Enabled {
		on = 1
	}
	if _, err := s.DB.ExecContext(ctx, `INSERT INTO meal_dinner_poll (group_id, member_id, enabled, ask_hour, close_hour) VALUES (?, ?, ?, ?, ?)
		ON CONFLICT(group_id) DO UPDATE SET member_id = excluded.member_id, enabled = excluded.enabled, ask_hour = excluded.ask_hour, close_hour = excluded.close_hour`,
		a.GroupID, me, on, in.AskHour, in.CloseHour); err != nil {
		return DinnerPoll{}, err
	}
	return in, nil
}

// AskDinnerPolls makes today's poll for each group that turned the setting on and has a Dinner meal today
// without one yet. A group whose setter may no longer make polls is skipped. It returns how many polls it made.
func (s *Service) AskDinnerPolls(ctx context.Context) (int, error) {
	if s.Polls == nil {
		return 0, nil
	}
	rows, err := s.DB.QueryContext(ctx, `SELECT p.group_id, p.member_id, m.account_id, p.ask_hour, p.close_hour FROM meal_dinner_poll p
		JOIN memberships m ON m.id = p.member_id AND m.group_id = p.group_id AND m.removed_at IS NULL WHERE p.enabled = 1`)
	if err != nil {
		return 0, err
	}
	type want struct {
		group, member, account string
		ask, closeAt           int
	}
	var all []want
	for rows.Next() {
		var w want
		if err := rows.Scan(&w.group, &w.member, &w.account, &w.ask, &w.closeAt); err != nil {
			rows.Close()
			return 0, err
		}
		all = append(all, w)
	}
	rows.Close()
	made := 0
	for _, w := range all {
		zone := "UTC"
		if s.Zone != nil {
			zone = s.Zone(ctx, w.group, w.member)
		}
		loc, err := time.LoadLocation(zone)
		if err != nil {
			loc = time.UTC
		}
		now := s.now().In(loc)
		if now.Hour() < w.ask || now.Hour() >= w.closeAt {
			continue
		}
		day := now.Format("2006-01-02")
		closes := time.Date(now.Year(), now.Month(), now.Day(), w.closeAt, 0, 0, 0, loc).UTC().Format(time.RFC3339)
		a := records.Actor{AccountID: w.account, GroupID: w.group}
		slots, err := s.slots(ctx, w.group)
		if err != nil {
			continue
		}
		dinner := ""
		for _, sl := range slots {
			if strings.EqualFold(sl, "dinner") {
				dinner = sl
			}
		}
		if dinner == "" {
			continue
		}
		es, err := s.DB.QueryContext(ctx, `SELECT id FROM meal_entries WHERE group_id = ? AND removed_at IS NULL AND leftover_of = '' AND day = ? AND slot = ?
			AND id NOT IN (SELECT entry_id FROM meal_dinner_poll_asked WHERE group_id = ?)`, w.group, day, dinner, w.group)
		if err != nil {
			return made, err
		}
		var ids []string
		for es.Next() {
			var id string
			if err := es.Scan(&id); err != nil {
				es.Close()
				return made, err
			}
			ids = append(ids, id)
		}
		es.Close()
		for _, id := range ids {
			if _, err := s.Polls.Create(ctx, a, polls.Input{HostKind: "meal", HostID: id, Question: "Who's home for dinner?", Options: []string{"Home", "Not home"},
				Closes: closes, ChangeID: "dinner-poll-" + id}); err != nil {
				continue
			}
			if _, err := s.DB.ExecContext(ctx, `INSERT OR IGNORE INTO meal_dinner_poll_asked (group_id, entry_id, day) VALUES (?, ?, ?)`, w.group, id, day); err != nil {
				return made, err
			}
			made++
		}
	}
	_, _ = s.DB.ExecContext(ctx, `DELETE FROM meal_dinner_poll_asked WHERE day < ?`, s.now().UTC().AddDate(0, 0, -7).Format("2006-01-02"))
	return made, nil
}

// RegisterDinnerPoll adds the hourly job to the engine.
func (s *Service) RegisterDinnerPoll(e *jobs.Engine) {
	e.Register(DinnerPollJob, func(ctx context.Context, r jobs.Run) error {
		_, err := s.AskDinnerPolls(ctx)
		return err
	})
}

// EnsureDinnerPollSource creates or refreshes the hourly sweep. One missed while the server was down runs once.
func EnsureDinnerPollSource(ctx context.Context, e *jobs.Engine) error {
	return e.Put(ctx, jobs.Source{Key: DinnerPollSource, Kind: DinnerPollJob, Start: "2026-01-01T00:00:00", Zone: "UTC",
		Rule: "FREQ=DAILY;BYHOUR=0,1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16,17,18,19,20,21,22,23;BYMINUTE=0", CatchUp: jobs.RunOnce, Grace: 2 * time.Hour})
}
