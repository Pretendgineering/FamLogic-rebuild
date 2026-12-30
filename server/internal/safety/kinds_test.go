package safety

import (
	"context"
	"errors"
	"testing"
)

func (f *fx) kindOfDay(t *testing.T, ids ...string) {
	t.Helper()
	for _, id := range ids {
		if _, err := f.db.Exec(`INSERT INTO day_profiles (id, group_id, name, name_key, color, created_by, created_at) VALUES (?, ?, ?, ?, 'blue', ?, '2026-12-20T00:00:00Z')`, id, f.group, id, id, f.julesMem); err != nil {
			t.Fatal(err)
		}
	}
}

func TestAnArrivalWindowLimitedToAKindOfDayWatchesOnlyOnThatKind(t *testing.T) {
	f, ctx := newFx(t)
	f.kindOfDay(t, "dp_school", "dp_holiday")
	contactsOf(f, t, ContactInput{f.julesMem, RolePrimary}, ContactInput{f.patMem, RoleEscalation})
	if _, err := f.c.CreatePlan(ctx, f.jules, PlanInput{Subject: f.robinMem, Label: "Home", Days: []int{1}, StartMin: 15 * 60, EndMin: 16 * 60, Zone: "UTC", GraceMin: 15,
		OnlyKinds: []string{"nope"}}); !errors.Is(err, ErrBad) {
		t.Fatalf("a kind of day that is not in the group is refused: %v", err)
	}
	p, err := f.c.CreatePlan(ctx, f.jules, PlanInput{Subject: f.robinMem, Label: "Home", Days: []int{1}, StartMin: 15 * 60, EndMin: 16 * 60, Zone: "UTC", GraceMin: 15,
		OnlyKinds: []string{"dp_school"}})
	if err != nil || len(p.OnlyKinds) != 1 || len(p.ExceptKinds) != 0 {
		t.Fatalf("the limit round-trips: %+v %v", p, err)
	}
	kind := "dp_holiday"
	f.c.Kind = func(context.Context, string, string, string) (string, string, error) { return kind, f.julesMem, nil }
	at(f, 15, 1)
	f.c.Sweep(ctx)
	if len(f.sent) != 0 {
		t.Fatalf("on a holiday the school window does not apply, so nobody is nudged: %v", f.sent)
	}
	if ps, _ := f.c.Plans(ctx, f.robin); len(ps) != 1 || ps[0].Today != "" {
		t.Fatalf("and today shows nothing for it: %+v", ps)
	}
	kind = "dp_school"
	f.c.Sweep(ctx)
	if len(f.sent) != 1 || f.sent[0].account != "acc_robin" {
		t.Fatalf("on a school day the window watches as usual: %v", f.sent)
	}
}

func TestAWindowThatNeverAppliesOnAKindAndOneWhoseKindCannotBeFound(t *testing.T) {
	f, ctx := newFx(t)
	f.kindOfDay(t, "dp_sick")
	contactsOf(f, t, ContactInput{f.julesMem, RolePrimary})
	if _, err := f.c.CreatePlan(ctx, f.jules, PlanInput{Subject: f.robinMem, Label: "Home", Days: []int{1}, StartMin: 15 * 60, EndMin: 16 * 60, Zone: "UTC", GraceMin: 15,
		ExceptKinds: []string{"dp_sick"}}); err != nil {
		t.Fatal(err)
	}
	f.c.Kind = func(context.Context, string, string, string) (string, string, error) { return "dp_sick", "", nil }
	at(f, 15, 1)
	f.c.Sweep(ctx)
	if len(f.sent) != 0 {
		t.Fatalf("never on a sick day: %v", f.sent)
	}
	f.c.Kind = func(context.Context, string, string, string) (string, string, error) {
		return "", "", errors.New("down")
	}
	f.c.Sweep(ctx)
	if len(f.sent) != 1 {
		t.Fatalf("if the kind of day cannot be found the window still applies, so a failure never silences a safety check: %v", f.sent)
	}
}

func TestAWindowWithNoLimitsIgnoresKindsOfDayEntirely(t *testing.T) {
	f, ctx := newFx(t)
	newWindow(f, t, false)
	f.c.Kind = func(context.Context, string, string, string) (string, string, error) {
		t.Fatal("an unlimited window never asks for the kind of day")
		return "", "", nil
	}
	at(f, 15, 1)
	f.c.Sweep(ctx)
	if len(f.sent) != 1 {
		t.Fatalf("watches as usual: %v", f.sent)
	}
}
