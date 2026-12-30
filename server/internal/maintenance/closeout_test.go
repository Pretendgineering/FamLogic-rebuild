package maintenance

import (
	"testing"

	"github.com/pretendgineering/famlogic/server/internal/policy"
	"github.com/pretendgineering/famlogic/server/internal/records"
)

// Ticking off a job's reminder task puts the service in the history on the day it was done, once, and a job already
// logged by hand that day or later is left alone.
func TestATickedReminderTaskBecomesAServiceOnce(t *testing.T) {
	f, ctx := newFx(t)
	home, _ := f.t.CreateAsset(ctx, f.robin, AssetInput{Kind: "home", Name: "Cedar house", ChangeID: "a1"})
	rule, err := f.t.SetRule(ctx, f.robin, RuleInput{Asset: home.ID, Title: "Replace furnace filter", EveryDays: 90, LeadDays: 7, ChangeID: "r1"})
	if err != nil {
		t.Fatal(err)
	}
	task := func(status, completed, key string) string {
		res, err := f.rs.Create(ctx, f.robin, records.CreateInput{Family: "tasks", Schema: 1, Class: records.ClassShared, Audience: policy.Audience{Kind: policy.AudienceEveryone},
			Payload: map[string]any{"title": "Replace furnace filter: Cedar house", "status": status, "completed_at": completed}, ChangeID: "maint:" + rule.ID + ":" + key})
		if err != nil {
			t.Fatal(err)
		}
		return res.Record.ID
	}
	open := task("open", "", "2027-03-01")
	if n, err := f.t.CloseDoneReminders(ctx, f.group); err != nil || n != 0 {
		t.Fatalf("an open task made a service: %d %v", n, err)
	}
	_ = open
	done := task("done", "2027-03-05T10:00:00Z", "2027-03-02")
	n, err := f.t.CloseDoneReminders(ctx, f.group)
	if err != nil || n != 1 {
		t.Fatalf("first: %d %v", n, err)
	}
	hist, err := f.t.History(ctx, f.robin, home.ID)
	if err != nil || len(hist) != 1 || hist[0].On != "2027-03-05" || hist[0].Rule != rule.ID || hist[0].State != StateDone {
		t.Fatalf("history: %+v %v", hist, err)
	}
	if n, _ := f.t.CloseDoneReminders(ctx, f.group); n != 0 {
		t.Fatalf("recorded twice: %d (task %s)", n, done)
	}
	// A job already logged by hand on or after the day is left alone.
	task("done", "2027-03-04T10:00:00Z", "2027-03-03")
	if n, _ := f.t.CloseDoneReminders(ctx, f.group); n != 0 {
		t.Fatalf("an earlier completion added a service: %d", n)
	}
}
