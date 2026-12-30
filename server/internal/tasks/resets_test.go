package tasks

import (
	"errors"
	"testing"
	"time"

	"github.com/pretendgineering/famlogic/server/internal/jobs"
)

func TestARecurringChecklistStartsAFreshRoundAndKeepsTheFinishedOne(t *testing.T) {
	f, ctx := newFx(t)
	eng := &jobs.Engine{DB: f.t.DB, Now: func() time.Time { return *f.now }}
	f.t.Jobs = eng
	f.t.Register(eng)
	tk, err := f.t.Create(ctx, f.robin, CreateInput{Title: "Weekly clean", Items: []string{"Vacuum", "Bins", "Windows"}, Audience: everyone(), ChangeID: "r1"})
	if err != nil || tk.Kind != KindChecklist {
		t.Fatalf("%+v %v", tk, err)
	}
	if _, err := f.t.SetReset(ctx, f.casey, tk.ID, ResetInput{Rule: "FREQ=WEEKLY;BYDAY=SA", Start: "2026-12-26T07:00:00"}); !errors.Is(err, ErrNotAllowed) {
		t.Fatalf("only someone who may edit the list sets its reset: %v", err)
	}
	if _, err := f.t.SetReset(ctx, f.robin, tk.ID, ResetInput{Rule: "FREQ=NONSENSE", Start: "2026-12-26T07:00:00"}); !errors.Is(err, ErrBad) {
		t.Fatalf("a bad rule is refused: %v", err)
	}
	r, err := f.t.SetReset(ctx, f.robin, tk.ID, ResetInput{Rule: "FREQ=WEEKLY;BYDAY=SA", Start: "2026-12-26T07:00:00", CarryOver: true})
	if err != nil || r.Round != 1 || !r.CarryOver {
		t.Fatalf("%+v %v", r, err)
	}
	cur, _ := f.t.Get(ctx, f.robin, tk.ID)
	cur, err = f.t.SetItem(ctx, f.robin, tk.ID, cur.Revision, cur.Items[0].ID, true, "r2")
	if err != nil {
		t.Fatal(err)
	}
	stale := cur.Revision
	*f.now = time.Date(2026, 12, 26, 7, 5, 0, 0, time.UTC)
	if _, err := eng.Tick(ctx); err != nil {
		t.Fatal(err)
	}
	after, _ := f.t.Get(ctx, f.robin, tk.ID)
	for _, it := range after.Items {
		if it.Done {
			t.Fatalf("a fresh round starts unticked: %+v", after.Items)
		}
	}
	if len(after.Items) != 3 || after.Title != "Weekly clean" {
		t.Fatalf("items and title are kept: %+v", after)
	}
	rounds, _ := f.t.Rounds(ctx, f.robin, tk.ID)
	if len(rounds) != 1 || rounds[0].Round != 1 || rounds[0].Done != 1 || rounds[0].Total != 3 || !rounds[0].Items[0].Done || rounds[0].Items[0].By == "" {
		t.Fatalf("the finished round is kept with who ticked what: %+v", rounds)
	}
	got, _ := f.t.GetReset(ctx, f.robin, tk.ID)
	if got.Round != 2 || got.Carried != 2 {
		t.Fatalf("the next round has begun and says what was left over: %+v", got)
	}
	// A tick made last week and sent late is refused and changes nothing, so it cannot award twice.
	if _, err := f.t.SetItem(ctx, f.robin, tk.ID, stale, after.Items[1].ID, true, "r3"); err == nil {
		t.Fatal("a late tick from the old round must not land in the new one")
	}
	again, _ := f.t.Get(ctx, f.robin, tk.ID)
	if again.Items[1].Done {
		t.Fatal("the new round is untouched")
	}
	// The same occurrence handled twice resets once.
	if err := f.t.handleReset(ctx, jobs.Run{SourceKey: resetKey(tk.ID), OccurrenceKey: "2026-12-26T07:00:00", Payload: []byte(`{"taskId":"` + tk.ID + `"}`)}); err != nil {
		t.Fatal(err)
	}
	if g, _ := f.t.GetReset(ctx, f.robin, tk.ID); g.Round != 2 {
		t.Fatalf("one occurrence, one reset: %+v", g)
	}
}

func TestAnEarlyResetAndWhoMayDoIt(t *testing.T) {
	f, ctx := newFx(t)
	eng := &jobs.Engine{DB: f.t.DB, Now: func() time.Time { return *f.now }}
	f.t.Jobs = eng
	tk, _ := f.t.Create(ctx, f.robin, CreateInput{Title: "Packing", Items: []string{"Socks"}, Audience: everyone(), ChangeID: "e1"})
	cur, _ := f.t.SetItem(ctx, f.robin, tk.ID, tk.Revision, tk.Items[0].ID, true, "e2")
	if _, err := f.t.ResetNow(ctx, f.casey, tk.ID); !errors.Is(err, ErrNotAllowed) {
		t.Fatalf("someone who may not edit cannot reset: %v", err)
	}
	if _, err := f.t.GetReset(ctx, f.robin, tk.ID); !errors.Is(err, ErrNotFound) {
		t.Fatalf("a list with no schedule has no reset settings: %v", err)
	}
	out, err := f.t.ResetNow(ctx, f.robin, tk.ID)
	if err != nil || out.Items[0].Done || out.Revision <= cur.Revision {
		t.Fatalf("%+v %v", out, err)
	}
	if rs, _ := f.t.Rounds(ctx, f.robin, tk.ID); len(rs) != 1 || rs[0].How != "manual" || rs[0].Done != 1 {
		t.Fatalf("the early reset is in the history: %+v", rs)
	}
	single, _ := f.t.Create(ctx, f.robin, CreateInput{Title: "One thing", ChangeID: "e3"})
	if _, err := f.t.ResetNow(ctx, f.robin, single.ID); !errors.Is(err, ErrBad) {
		t.Fatalf("only a checklist resets: %v", err)
	}
	if err := f.t.ClearReset(ctx, f.robin, tk.ID); err != nil {
		t.Fatal(err)
	}
	if rs, _ := f.t.Rounds(ctx, f.robin, tk.ID); len(rs) != 1 {
		t.Fatalf("clearing the schedule keeps the finished rounds: %+v", rs)
	}
}
