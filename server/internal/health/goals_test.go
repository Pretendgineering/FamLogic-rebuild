package health

import "testing"

// A goal is the maker's alone, one per kind, replaced when set again, and a carer never sees it.
func TestGoalsArePrivateOnePerKindAndNeverReadByACarer(t *testing.T) {
	f, ctx := newFx(t)
	if _, err := f.h.SetGoal(ctx, f.robin, "steps", "10000", "steps"); err == nil {
		t.Fatal("a goal for something Health does not track")
	}
	for _, bad := range []string{"", "abc", "0", "-2"} {
		if _, err := f.h.SetGoal(ctx, f.robin, GoalWater, bad, "ml"); err == nil {
			t.Fatalf("accepted %q", bad)
		}
	}
	if _, err := f.h.SetGoal(ctx, f.robin, GoalWater, "2000", ""); err == nil {
		t.Fatal("a water goal with no unit")
	}
	if _, err := f.h.SetGoal(ctx, f.robin, GoalSleep, "30", ""); err == nil {
		t.Fatal("a night of 30 hours")
	}
	if _, err := f.h.SetGoal(ctx, f.robin, GoalSleep, "8", "anything"); err != nil {
		t.Fatal(err)
	}
	w, err := f.h.SetGoal(ctx, f.robin, GoalWater, "2000", "ml")
	if err != nil || w.Unit != "ml" || w.Number != 2000 {
		t.Fatalf("water: %+v %v", w, err)
	}
	if _, err := f.h.SetGoal(ctx, f.robin, GoalWater, "2,5", "l"); err != nil {
		t.Fatal(err)
	}
	got, err := f.h.Goals(ctx, f.robin)
	if err != nil || len(got) != 2 || got[0].Kind != GoalWater || got[0].Target != "2,5" || got[0].Unit != "l" || got[1].Kind != GoalSleep || got[1].Unit != "hours" {
		t.Fatalf("goals: %+v %v", got, err)
	}
	for name, who := range map[string]Actor{"the Group Admin": f.jules, "a child": f.casey, "a teenager": f.mo} {
		if l, err := f.h.Goals(ctx, who); err != nil || len(l) != 0 {
			t.Fatalf("%s lists someone else's: %v %v", name, l, err)
		}
		if _, err := f.rs.Get(ctx, who, w.ID); err == nil {
			t.Fatalf("%s read the record itself", name)
		}
	}
	if l, _ := f.h.List(ctx, f.robin, Filter{}); len(l) != 0 {
		t.Fatalf("a goal showed up among measurements: %v", l)
	}
	if err := f.h.ClearGoal(ctx, f.robin, GoalWater); err != nil {
		t.Fatal(err)
	}
	if err := f.h.ClearGoal(ctx, f.robin, GoalWater); err != nil {
		t.Fatalf("clearing twice: %v", err)
	}
	if got, _ := f.h.Goals(ctx, f.robin); len(got) != 1 || got[0].Kind != GoalSleep {
		t.Fatalf("after clearing: %+v", got)
	}
}
