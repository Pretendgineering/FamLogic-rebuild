package health

import (
	"testing"
	"time"
)

// A follow-up reminder goes once, to the person who made the note, on or after the day they chose; it carries no
// words from the note; a done note and a changed day behave; and a carer never sees the day.
func TestFollowUpRemindersGoOnceToTheMakerAndNameNothing(t *testing.T) {
	f, ctx := newFx(t)
	if _, err := f.h.AddAppointment(ctx, f.robin, AppointmentInput{Title: "Bad day", FollowUp: "tomorrow", ChangeID: cid()}); err == nil {
		t.Fatal("a follow-up that is not a day")
	}
	ap, err := f.h.AddAppointment(ctx, f.robin, AppointmentInput{Title: "Knee clinic", On: "2026-12-20", FollowUp: "2027-01-10", ChangeID: cid()})
	if err != nil || ap.FollowUp != "2027-01-10" {
		t.Fatalf("add: %+v %v", ap, err)
	}
	done, _ := f.h.AddAppointment(ctx, f.robin, AppointmentInput{Title: "Eye check", FollowUp: "2027-01-05", ChangeID: cid()})
	if _, err := f.h.EditAppointment(ctx, f.robin, done.ID, done.Revision, AppointmentEdit{Done: ptr(true)}, cid()); err != nil {
		t.Fatal(err)
	}
	none, _ := f.h.AddAppointment(ctx, f.robin, AppointmentInput{Title: "No reminder", ChangeID: cid()})
	fn := &fakeNotify{}
	f.h.Notify = fn
	if n, _ := f.h.SweepFollowUps(ctx, time.Date(2027, 1, 9, 8, 0, 0, 0, time.UTC)); n != 0 {
		t.Fatalf("too early: %d", n)
	}
	n, err := f.h.SweepFollowUps(ctx, time.Date(2027, 1, 10, 8, 0, 0, 0, time.UTC))
	if err != nil || n != 1 || len(fn.sent["acc_robin"]) != 1 || len(fn.sent["acc_jules"])+len(fn.sent["acc_casey"])+len(fn.sent["acc_mo"]) != 0 {
		t.Fatalf("first sweep: %d %v %v", n, err, fn.sent)
	}
	got := fn.all[0]
	if got.RecordRef != ap.ID || got.Category != Family || got.Preview != "" {
		t.Fatalf("the notice names only the area and an opaque reference: %+v", got)
	}
	for _, ref := range fn.sent["acc_robin"] {
		if ref == done.ID || ref == none.ID {
			t.Fatalf("a reminder for a done note or one with no day: %s", ref)
		}
	}
	if n, _ := f.h.SweepFollowUps(ctx, time.Date(2027, 1, 11, 8, 0, 0, 0, time.UTC)); n != 0 {
		t.Fatalf("told twice: %d", n)
	}
	// A new follow-up day starts again; clearing the day sends nothing.
	cur, _ := f.h.ListAppointments(ctx, f.robin)
	var rev int
	for _, c := range cur {
		if c.ID == ap.ID {
			rev = c.Revision
		}
	}
	if _, err := f.h.EditAppointment(ctx, f.robin, ap.ID, rev, AppointmentEdit{FollowUp: ptr("2027-02-01")}, cid()); err != nil {
		t.Fatal(err)
	}
	if n, _ := f.h.SweepFollowUps(ctx, time.Date(2027, 2, 2, 8, 0, 0, 0, time.UTC)); n != 1 {
		t.Fatalf("a new day did not remind: %d", n)
	}
	// A carer who may read notes sees the visit but never the reminder day.
	if _, err := f.h.NameCarer(ctx, f.robin, CareInput{Subject: f.robinMem, Carer: f.julesMem, Sections: []string{SectionConditions}, ReadEpisodes: true}); err != nil {
		t.Fatal(err)
	}
	seen, err := f.h.ReadFor(ctx, f.jules, f.robinMem)
	if err != nil || len(seen.Appointments) == 0 {
		t.Fatalf("the carer's view: %+v %v", seen, err)
	}
	for _, a := range seen.Appointments {
		if a.FollowUp != "" {
			t.Fatalf("a carer saw the reminder day: %+v", a)
		}
	}
}
