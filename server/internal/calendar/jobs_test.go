package calendar

import (
	"errors"
	"strings"
	"testing"
)

// Jobs on an event: editors add and hand out jobs to invited people only; invitees take open ones, give back their
// own and tick their own; someone who can merely see the event reads no jobs; un-inviting gives a person's jobs back.
func TestEventJobsAreHeldByInvitedPeople(t *testing.T) {
	f, ctx := newFx(t)
	cal, _ := f.c.CreateCalendar(ctx, f.jules, CalendarInput{Name: "Family", ChangeID: "c1"})
	ev, err := f.c.CreateEvent(ctx, f.jules, EventInput{CalendarID: cal.ID, Title: "Pool party", Start: "2026-12-20T15:00:00", End: "2026-12-20T17:00:00", Zone: "UTC", ChangeID: "e1"})
	if err != nil {
		t.Fatal(err)
	}
	if err := f.c.Invite(ctx, f.jules, ev.ID, []InviteInput{{MemberID: f.robinMem}}); err != nil {
		t.Fatal(err)
	}
	// Only an editor adds; the title and the holder are checked; a holder must be invited.
	if _, err := f.c.AddJob(ctx, f.robin, ev.ID, "", "Bring cups", ""); !errors.Is(err, ErrNotAllowed) {
		t.Fatalf("an invitee added a job: %v", err)
	}
	for name, c := range map[string]struct{ title, who, occ string }{
		"no title":        {"  ", "", ""},
		"a long title":    {strings.Repeat("x", MaxJobTitleRune+1), "", ""},
		"a line break":    {"a\nb", "", ""},
		"not invited":     {"Bring cups", f.caseyMem, ""},
		"a date of a one": {"Bring cups", "", "2026-12-20T15:00:00"},
	} {
		if _, err := f.c.AddJob(ctx, f.jules, ev.ID, c.occ, c.title, c.who); !errors.Is(err, ErrBad) {
			t.Fatalf("%s: %v", name, err)
		}
	}
	cups, err := f.c.AddJob(ctx, f.jules, ev.ID, "", "Bring cups", f.robinMem)
	if err != nil {
		t.Fatal(err)
	}
	ice, err := f.c.AddJob(ctx, f.jules, ev.ID, "", "Bring ice", "")
	if err != nil {
		t.Fatal(err)
	}
	// Someone who was not asked reads no jobs and cannot take one.
	if _, err := f.c.Jobs(ctx, f.casey, ev.ID); !errors.Is(err, ErrNotAllowed) && !errors.Is(err, ErrNotFound) {
		t.Fatalf("someone not asked read the jobs: %v", err)
	}
	if err := f.c.TakeJob(ctx, f.casey, ev.ID, ice.ID, true); err == nil {
		t.Fatal("someone not asked took a job")
	}
	list, err := f.c.Jobs(ctx, f.robin, ev.ID)
	if err != nil || len(list) != 2 || list[0].Assignee != f.robinMem || list[1].Assignee != "" {
		t.Fatalf("list: %+v %v", list, err)
	}
	// The holder ticks their own; nobody else but an editor can.
	if err := f.c.SetJobDone(ctx, f.casey, ev.ID, cups.ID, true); err == nil {
		t.Fatal("a viewer ticked a job")
	}
	if err := f.c.SetJobDone(ctx, f.robin, ev.ID, ice.ID, true); !errors.Is(err, ErrNotAllowed) {
		t.Fatalf("ticked a job that is not theirs: %v", err)
	}
	if err := f.c.SetJobDone(ctx, f.robin, ev.ID, cups.ID, true); err != nil {
		t.Fatal(err)
	}
	// An open job can be taken, but not taken from someone else.
	if err := f.c.TakeJob(ctx, f.robin, ev.ID, ice.ID, true); err != nil {
		t.Fatal(err)
	}
	if err := f.c.TakeJob(ctx, f.jules, ev.ID, ice.ID, true); !errors.Is(err, ErrBad) && !errors.Is(err, ErrNotAllowed) {
		t.Fatalf("took someone else's job: %v", err)
	}
	// Handing a job to someone else starts it fresh; giving it back opens it.
	if err := f.c.Invite(ctx, f.jules, ev.ID, []InviteInput{{MemberID: f.robinMem}, {MemberID: f.caseyMem}}); err != nil {
		t.Fatal(err)
	}
	if err := f.c.EditJob(ctx, f.jules, ev.ID, cups.ID, JobChange{Assignee: &f.caseyMem}); err != nil {
		t.Fatal(err)
	}
	list, _ = f.c.Jobs(ctx, f.jules, ev.ID)
	if list[0].Assignee != f.caseyMem || list[0].Done() {
		t.Fatalf("a new holder should start fresh: %+v", list[0])
	}
	if err := f.c.TakeJob(ctx, f.robin, ev.ID, ice.ID, false); err != nil {
		t.Fatal(err)
	}
	// Un-inviting gives that person's jobs back.
	if err := f.c.Invite(ctx, f.jules, ev.ID, []InviteInput{{MemberID: f.robinMem}}); err != nil {
		t.Fatal(err)
	}
	list, _ = f.c.Jobs(ctx, f.jules, ev.ID)
	if list[0].Assignee != "" {
		t.Fatalf("an un-invited person still holds a job: %+v", list[0])
	}
	// The limit per date, and removal.
	for i := 0; i < MaxJobsPerDate-2; i++ {
		if _, err := f.c.AddJob(ctx, f.jules, ev.ID, "", "More", ""); err != nil {
			t.Fatal(err)
		}
	}
	if _, err := f.c.AddJob(ctx, f.jules, ev.ID, "", "One too many", ""); !errors.Is(err, ErrBad) {
		t.Fatalf("limit: %v", err)
	}
	if err := f.c.DeleteJob(ctx, f.robin, ev.ID, ice.ID); !errors.Is(err, ErrNotAllowed) {
		t.Fatalf("an invitee removed a job: %v", err)
	}
	if err := f.c.DeleteJob(ctx, f.jules, ev.ID, ice.ID); err != nil {
		t.Fatal(err)
	}
	if err := f.c.DeleteJob(ctx, f.jules, ev.ID, ice.ID); !errors.Is(err, ErrNotFound) {
		t.Fatalf("removed twice: %v", err)
	}
}

// A repeating event's jobs belong to one date each.
func TestJobsOnARepeatingEventNeedADate(t *testing.T) {
	f, ctx := newFx(t)
	cal, _ := f.c.CreateCalendar(ctx, f.jules, CalendarInput{Name: "Family", ChangeID: "c1"})
	ev, err := f.c.CreateEvent(ctx, f.jules, EventInput{CalendarID: cal.ID, Title: "Swim", Start: "2026-12-20T15:00:00", End: "2026-12-20T16:00:00", Zone: "UTC", Rule: "FREQ=WEEKLY", ChangeID: "e1"})
	if err != nil {
		t.Fatal(err)
	}
	if err := f.c.Invite(ctx, f.jules, ev.ID, []InviteInput{{MemberID: f.robinMem}}); err != nil {
		t.Fatal(err)
	}
	if _, err := f.c.AddJob(ctx, f.jules, ev.ID, "", "Bring towels", ""); !errors.Is(err, ErrBad) {
		t.Fatalf("no date: %v", err)
	}
	if _, err := f.c.AddJob(ctx, f.jules, ev.ID, "2026-12-21T15:00:00", "Bring towels", ""); !errors.Is(err, ErrBad) {
		t.Fatalf("not a date of it: %v", err)
	}
	if _, err := f.c.AddJob(ctx, f.jules, ev.ID, "2026-12-27T15:00:00", "Bring towels", f.robinMem); err != nil {
		t.Fatal(err)
	}
}
