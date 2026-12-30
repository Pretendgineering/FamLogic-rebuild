package wrapup

import (
	"context"
	"path/filepath"
	"testing"
	"time"

	"github.com/pretendgineering/famlogic/server/internal/calendar"
	"github.com/pretendgineering/famlogic/server/internal/groups"
	"github.com/pretendgineering/famlogic/server/internal/migrate"
	"github.com/pretendgineering/famlogic/server/internal/notify"
	"github.com/pretendgineering/famlogic/server/internal/policy"
	"github.com/pretendgineering/famlogic/server/internal/records"
	"github.com/pretendgineering/famlogic/server/internal/tasks"
	"github.com/pretendgineering/famlogic/server/internal/testdb"
)

type fakeTasks []tasks.Task

func (f fakeTasks) List(ctx context.Context, a records.Actor, tab string) ([]tasks.Task, error) {
	if tab != "tasks" {
		return nil, nil
	}
	return f, nil
}

type fakeEvents struct{}

func (fakeEvents) Occurrences(ctx context.Context, a records.Actor, from, to time.Time) ([]calendar.Instance, error) {
	return []calendar.Instance{{Title: "Swim"}, {Title: "Dentist"}, {Title: "Band"}, {Title: "Dinner out"}}, nil
}

type sink struct{ got []notify.Notice }

func (k *sink) Notify(ctx context.Context, n notify.Notice) (notify.Outcome, int, error) {
	k.got = append(k.got, n)
	var o notify.Outcome
	return o, 1, nil
}

// The wrap-up is off until a grown-up turns it on; a child cannot. At the chosen hour in the person's zone one notice
// goes out a day, and the summary counts what the person may see.
func TestWrapUpIsOptInOncePerDayAndForGrownUpsOnly(t *testing.T) {
	dir := t.TempDir()
	db, err := testdb.Open(filepath.Join(dir, "w.db"))
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { db.Close() })
	ms, _ := migrate.Embedded()
	if _, err := migrate.Up(db, ms, dir, time.Now); err != nil {
		t.Fatal(err)
	}
	now := time.Date(2026, 12, 20, 20, 5, 0, 0, time.UTC)
	clock := func() time.Time { return now }
	for _, id := range []string{"acc_jules", "acc_robin", "acc_casey"} {
		if _, err := db.Exec(`INSERT INTO accounts (id, username, username_key, password_hash, created_at) VALUES (?, ?, ?, 'x', ?)`, id, id, id, now.Format(time.RFC3339Nano)); err != nil {
			t.Fatal(err)
		}
	}
	cat, _ := policy.Load()
	g, p := groups.NewService(db, clock), policy.NewService(db, cat, clock)
	ctx := context.Background()
	cedar, err := g.Create(ctx, "acc_jules", "Cedar", "Jules")
	if err != nil {
		t.Fatal(err)
	}
	for _, who := range []struct{ acc, name, preset string }{{"acc_robin", "Robin", "adult"}, {"acc_casey", "Casey", "younger_child"}} {
		inv, _ := g.Invite(ctx, "acc_jules", cedar.GroupID)
		m, err := g.Accept(ctx, who.acc, inv.Token, who.name)
		if err != nil {
			t.Fatal(err)
		}
		if err := p.SetPreset(ctx, "acc_jules", cedar.GroupID, m.MembershipID, who.preset); err != nil {
			t.Fatal(err)
		}
	}
	robin, casey := records.Actor{AccountID: "acc_robin", GroupID: cedar.GroupID}, records.Actor{AccountID: "acc_casey", GroupID: cedar.GroupID}
	allow := func(ctx context.Context, acc, grp, area, action string) (bool, error) {
		d, err := p.Check(ctx, acc, grp, area, action)
		return d.Allowed, err
	}
	k := &sink{}
	s := &Service{DB: db, Allow: allow, Notify: k, Now: clock, Events: fakeEvents{}, Tasks: fakeTasks{
		{Title: "Done today", Status: tasks.StatusDone, CompletedAt: "2026-12-20T09:00:00Z"},
		{Title: "Done last week", Status: tasks.StatusDone, CompletedAt: "2026-12-13T09:00:00Z"},
		{Title: "Late", Status: tasks.StatusOpen, Due: "2026-12-19"},
		{Title: "Later", Status: tasks.StatusOpen, Due: "2026-12-30"},
	}}

	if n, err := s.Send(ctx); err != nil || n != 0 {
		t.Fatalf("nobody turned it on: %d %v", n, err)
	}
	if _, err := s.Set(ctx, casey, Pref{Enabled: true, Hour: 20}); err == nil {
		t.Fatal("a child turned it on")
	}
	if _, err := s.Set(ctx, robin, Pref{Enabled: true, Hour: 24}); err == nil {
		t.Fatal("hour 24 was accepted")
	}
	if _, err := s.Set(ctx, robin, Pref{Enabled: true, Hour: 20}); err != nil {
		t.Fatal(err)
	}
	if got, _ := s.Get(ctx, robin); !got.Enabled || got.Hour != 20 {
		t.Fatalf("get: %+v", got)
	}
	if n, err := s.Send(ctx); err != nil || n != 1 || len(k.got) != 1 || k.got[0].AccountID != "acc_robin" || k.got[0].RecordRef != RecordRef {
		t.Fatalf("send: %d %v %+v", n, err, k.got)
	}
	if n, _ := s.Send(ctx); n != 0 {
		t.Fatalf("sent twice in a day: %d", n)
	}
	now = now.Add(24 * time.Hour)
	if n, _ := s.Send(ctx); n != 1 {
		t.Fatalf("not sent the next day: %d", n)
	}
	now = time.Date(2026, 12, 20, 20, 5, 0, 0, time.UTC)
	sum, err := s.Today(ctx, robin)
	if err != nil || sum.Done != 1 || sum.StillDue != 1 || len(sum.Tomorrow) != 3 || sum.MoreAfter != 1 {
		t.Fatalf("summary: %+v %v", sum, err)
	}
	if _, err := s.Today(ctx, casey); err == nil {
		t.Fatal("a child read the wrap-up")
	}
	if _, err := s.Set(ctx, robin, Pref{Enabled: false, Hour: 20}); err != nil {
		t.Fatal(err)
	}
	now = now.Add(48 * time.Hour)
	if n, _ := s.Send(ctx); n != 0 {
		t.Fatalf("sent after turning off: %d", n)
	}
}
