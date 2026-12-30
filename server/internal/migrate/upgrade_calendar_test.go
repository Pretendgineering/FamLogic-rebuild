package migrate

import (
	"context"
	"path/filepath"
	"testing"
	"time"

	"github.com/pretendgineering/famlogic/server/internal/calendar"
	"github.com/pretendgineering/famlogic/server/internal/crypto"
	"github.com/pretendgineering/famlogic/server/internal/groups"
	"github.com/pretendgineering/famlogic/server/internal/policy"
	"github.com/pretendgineering/famlogic/server/internal/records"
	"github.com/pretendgineering/famlogic/server/internal/store"
)

// A family on the published 1.0.0-alpha.3 has a group and no calendar. After the upgrade, the step that gives old
// groups their Family calendar adds exactly one, shared with everyone, and a second start adds nothing.
func TestAnAlpha3GroupGetsItsFamilyCalendarOnUpgrade(t *testing.T) {
	all, err := Embedded()
	if err != nil {
		t.Fatal(err)
	}
	byName := map[string]Migration{}
	for _, m := range all {
		byName[m.Name] = m
	}
	var old []Migration
	for _, n := range alpha3 {
		old = append(old, byName[n])
	}
	dir := t.TempDir()
	db, err := store.Open(filepath.Join(dir, "a.db"))
	if err != nil {
		t.Fatal(err)
	}
	defer db.Close()
	if _, err := Up(db, old, filepath.Join(dir, "r0"), clock); err != nil {
		t.Fatal(err)
	}
	ctx := context.Background()
	if _, err := db.Exec(`INSERT INTO accounts (id, username, username_key, password_hash, created_at) VALUES ('acc_cedar', 'Jules', 'jules', 'x', '2026-12-22T12:00:00Z')`); err != nil {
		t.Fatal(err)
	}
	gs := groups.NewService(db, time.Now)
	cedar, err := gs.Create(ctx, "acc_cedar", "Cedar", "Jules")
	if err != nil {
		t.Fatal(err)
	}
	if _, err := Up(db, all, filepath.Join(dir, "r1"), clock); err != nil {
		t.Fatal(err)
	}
	master, _ := crypto.NewKey()
	kr, err := crypto.NewKeyring(ctx, db, master, nil, time.Now)
	if err != nil {
		t.Fatal(err)
	}
	cat, _ := policy.Load()
	ps := policy.NewService(db, cat, time.Now)
	allow := func(ctx context.Context, acc, grp, area, action string) (bool, error) {
		d, err := ps.Check(ctx, acc, grp, area, action)
		return d.Allowed, err
	}
	cal := &calendar.Service{DB: db, Records: &records.Service{DB: db, Seal: kr, Allow: allow}}
	a := records.Actor{AccountID: "acc_cedar", GroupID: cedar.GroupID}
	if before, _ := cal.ListCalendars(ctx, a); len(before) != 0 {
		t.Fatalf("calendars before: %+v", before)
	}
	for run, want := range []int{1, 0} {
		if made, err := cal.BackfillFamilyCalendars(ctx); err != nil || made != want {
			t.Fatalf("start %d: made %d, err %v", run+1, made, err)
		}
	}
	got, err := cal.ListCalendars(ctx, a)
	if err != nil || len(got) != 1 || got[0].Name != "Family" || got[0].Audience.Kind != "everyone" {
		t.Fatalf("after: %+v %v", got, err)
	}
}
