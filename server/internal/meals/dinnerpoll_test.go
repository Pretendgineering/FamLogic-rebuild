package meals

import (
	"testing"
	"time"

	"github.com/pretendgineering/famlogic/server/internal/polls"
)

// The daily poll is off until a planner turns it on, then asks once about the day's Dinner meal inside the hours chosen.
func TestDailyDinnerPoll(t *testing.T) {
	f, ctx := newFx(t)
	ps := &polls.Service{Records: f.rs, DB: f.db, Now: func() time.Time { return *f.now }, Hosts: map[string]polls.HostResolver{"meal": f.c}}
	f.c.Polls = ps
	dinner, err := f.c.Plan(ctx, f.robin, Input{Day: "2026-12-20", Slot: "Dinner", Title: "Tacos", Servings: 4})
	if err != nil {
		t.Fatal(err)
	}
	if _, err := f.c.Plan(ctx, f.robin, Input{Day: "2026-12-20", Slot: "Lunch", Title: "Soup", Servings: 4}); err != nil {
		t.Fatal(err)
	}
	if n, err := f.c.AskDinnerPolls(ctx); err != nil || n != 0 {
		t.Fatalf("off by default: %d %v", n, err)
	}
	if d, err := f.c.DinnerPoll(ctx, f.casey); err != nil || d.Enabled || d.AskHour != 8 || d.CloseHour != 15 {
		t.Fatalf("default: %+v %v", d, err)
	}
	// A child may read the setting but not change it; bad hours are refused.
	if _, err := f.c.SetDinnerPoll(ctx, f.casey, DinnerPoll{Enabled: true, AskHour: 8, CloseHour: 15}); err == nil {
		t.Fatal("a child changed the setting")
	}
	if _, err := f.c.SetDinnerPoll(ctx, f.robin, DinnerPoll{Enabled: true, AskHour: 15, CloseHour: 8}); err == nil {
		t.Fatal("a close before the ask was accepted")
	}
	if _, err := f.c.SetDinnerPoll(ctx, f.robin, DinnerPoll{Enabled: true, AskHour: 8, CloseHour: 15}); err != nil {
		t.Fatal(err)
	}
	// Before the ask hour nothing is made; inside the hours one poll on the Dinner meal only; a repeat makes none.
	early := time.Date(2026, 12, 20, 7, 0, 0, 0, time.UTC)
	*f.now = early
	if n, _ := f.c.AskDinnerPolls(ctx); n != 0 {
		t.Fatalf("asked too early: %d", n)
	}
	*f.now = time.Date(2026, 12, 20, 9, 0, 0, 0, time.UTC)
	if n, err := f.c.AskDinnerPolls(ctx); err != nil || n != 1 {
		t.Fatalf("asked: %d %v", n, err)
	}
	if n, _ := f.c.AskDinnerPolls(ctx); n != 0 {
		t.Fatalf("asked twice: %d", n)
	}
	got, err := ps.OnHost(ctx, f.casey, "meal", dinner.ID)
	if err != nil || len(got) != 1 || got[0].Question != "Who's home for dinner?" || len(got[0].Options) != 2 || got[0].Closes != "2026-12-20T15:00:00Z" {
		t.Fatalf("the poll: %+v %v", got, err)
	}
	// A child can answer it.
	if _, err := ps.Vote(ctx, f.casey, got[0].ID, []string{got[0].Options[0].ID}); err != nil {
		t.Fatalf("a child's answer: %v", err)
	}
	// After the close hour nothing is made for a meal added late, and turning it off stops it.
	late, _ := f.c.Plan(ctx, f.robin, Input{Day: "2026-12-20", Slot: "Dinner", Title: "Pasta", Servings: 2})
	*f.now = time.Date(2026, 12, 20, 16, 0, 0, 0, time.UTC)
	if n, _ := f.c.AskDinnerPolls(ctx); n != 0 {
		t.Fatalf("asked after the close: %d", n)
	}
	*f.now = time.Date(2026, 12, 20, 10, 0, 0, 0, time.UTC)
	if _, err := f.c.SetDinnerPoll(ctx, f.robin, DinnerPoll{AskHour: 8, CloseHour: 15}); err != nil {
		t.Fatal(err)
	}
	if n, _ := f.c.AskDinnerPolls(ctx); n != 0 {
		t.Fatalf("asked while off: %d", n)
	}
	if l, _ := ps.OnHost(ctx, f.casey, "meal", late.ID); len(l) != 0 {
		t.Fatalf("a poll on the late meal: %+v", l)
	}
}
