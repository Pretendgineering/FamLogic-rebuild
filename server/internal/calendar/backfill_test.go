package calendar

import (
	"testing"
	"time"

	"github.com/pretendgineering/famlogic/server/internal/records"
)

func calendarsOf(t *testing.T, f *fx, a records.Actor) []Calendar {
	t.Helper()
	list, err := f.c.ListCalendars(ctx0, a)
	if err != nil {
		t.Fatal(err)
	}
	return list
}

// An upgrade: groups made before every new group got a Family calendar get one, once, and only if they never had
// a calendar of any kind. Nothing existing is touched, and the step never runs a second time.
func TestBackfillGivesOldGroupsTheirFamilyCalendarOnce(t *testing.T) {
	f, ctx := newFx(t)
	db := f.c.DB
	stamp := f.now.Format(time.RFC3339Nano)
	for _, id := range []string{"acc_lake", "acc_pine", "acc_marsh"} {
		if _, err := db.Exec(`INSERT INTO accounts (id, username, username_key, password_hash, created_at) VALUES (?, ?, ?, 'x', ?)`, id, id, id, stamp); err != nil {
			t.Fatal(err)
		}
	}
	lake, _ := f.g.Create(ctx, "acc_lake", "Lake", "Robin")
	pine, _ := f.g.Create(ctx, "acc_pine", "Pine", "Casey")
	marsh, _ := f.g.Create(ctx, "acc_marsh", "Marsh", "Jules")
	lakeA := records.Actor{AccountID: "acc_lake", GroupID: lake.GroupID}

	// Lake had a calendar and removed it on purpose (the record stays, marked deleted).
	cal, err := f.c.CreateCalendar(ctx, lakeA, CalendarInput{Name: "Ours", ChangeID: "lk"})
	if err != nil {
		t.Fatal(err)
	}
	if err := f.c.DeleteCalendar(ctx, lakeA, cal.ID); err != nil {
		t.Fatal(err)
	}
	// Pine has no calendar record but its audit trail mentions one.
	if _, err := db.Exec(`INSERT INTO audit_log (id, at, group_id, actor, action, prev_hash, hash) VALUES ('a1', ?, ?, 'x', 'calendar.deleted', '', 'h1')`, stamp, pine.GroupID); err != nil {
		t.Fatal(err)
	}
	// Marsh is archived.
	if _, err := db.Exec(`UPDATE groups SET archived_at = ? WHERE id = ?`, stamp, marsh.GroupID); err != nil {
		t.Fatal(err)
	}

	made, err := f.c.BackfillFamilyCalendars(ctx)
	if err != nil || made != 1 {
		t.Fatalf("backfill: %d %v", made, err)
	}
	got := calendarsOf(t, f, f.jules)
	if len(got) != 1 || got[0].Name != "Family" || got[0].Audience.Kind != "everyone" {
		t.Fatalf("Cedar: %+v", got)
	}
	// A member who joined earlier reads it, because it is shared with everyone.
	if len(calendarsOf(t, f, f.robin)) != 1 {
		t.Fatal("Robin does not see it")
	}
	if len(calendarsOf(t, f, lakeA)) != 0 {
		t.Fatal("a family that deleted its calendar got one back")
	}
	for _, g := range []string{pine.GroupID, marsh.GroupID} {
		var n int
		_ = db.QueryRow(`SELECT COUNT(*) FROM records WHERE group_id = ? AND family = ?`, g, Family).Scan(&n)
		if n != 0 {
			t.Fatalf("group %s gained a calendar", g)
		}
	}

	// Never again: delete the new one, run it twice more, and make a new group; none gets anything.
	if err := f.c.DeleteCalendar(ctx, f.jules, got[0].ID); err != nil {
		t.Fatal(err)
	}
	for i := 0; i < 2; i++ {
		if made, err := f.c.BackfillFamilyCalendars(ctx); err != nil || made != 0 {
			t.Fatalf("run %d: %d %v", i, made, err)
		}
	}
	if len(calendarsOf(t, f, f.jules)) != 0 {
		t.Fatal("a deleted calendar came back")
	}
}

// A server with no group to serve yet (a fresh install) does nothing and marks itself done, so a group that
// appears afterwards is left to the step every new group already gets.
func TestBackfillOnAFreshServerDoesNothingAndMarksItself(t *testing.T) {
	f, ctx := newFx(t)
	stamp := f.now.Format(time.RFC3339Nano)
	if _, err := f.c.DB.Exec(`UPDATE groups SET archived_at = ?`, stamp); err != nil {
		t.Fatal(err)
	}
	if made, err := f.c.BackfillFamilyCalendars(ctx); err != nil || made != 0 {
		t.Fatalf("fresh: %d %v", made, err)
	}
	if _, err := f.c.DB.Exec(`UPDATE groups SET archived_at = NULL`); err != nil {
		t.Fatal(err)
	}
	if made, err := f.c.BackfillFamilyCalendars(ctx); err != nil || made != 0 {
		t.Fatalf("a group made after the first run was given one: %d %v", made, err)
	}
	if len(calendarsOf(t, f, f.jules)) != 0 {
		t.Fatal("a calendar appeared")
	}
}
