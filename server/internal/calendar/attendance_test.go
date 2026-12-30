package calendar

import (
	"errors"
	"testing"
	"time"
)

// Attendance: only people who may edit the event note it, only once it has started, only for invitees, per date of
// a repeating event, privately (invitees and mere viewers read nothing), and it changes no RSVP.
func TestAttendanceIsAPrivateNoteForTheOrganisers(t *testing.T) {
	f, ctx := newFx(t)
	cal, _ := f.c.CreateCalendar(ctx, f.jules, CalendarInput{Name: "Family", ChangeID: "c1"})
	ev, err := f.c.CreateEvent(ctx, f.jules, EventInput{CalendarID: cal.ID, Title: "Pool party", Start: "2026-12-20T15:00:00", End: "2026-12-20T17:00:00", Zone: "UTC", ChangeID: "e1"})
	if err != nil {
		t.Fatal(err)
	}
	if err := f.c.Invite(ctx, f.jules, ev.ID, []InviteInput{{MemberID: f.robinMem}, {MemberID: f.caseyMem}}); err != nil {
		t.Fatal(err)
	}
	if err := f.c.Respond(ctx, f.robin, ev.ID, "", "attending", 0); err != nil {
		t.Fatal(err)
	}
	// Not started yet (it is noon, the party is at three).
	if err := f.c.SetAttendance(ctx, f.jules, ev.ID, "", f.robinMem, AttendedCame); !errors.Is(err, ErrBad) {
		t.Fatalf("before it started: %v", err)
	}
	*f.now = time.Date(2026, 12, 20, 16, 0, 0, 0, time.UTC)
	for name, c := range map[string]struct {
		who      Actor
		occ, mem string
		status   string
		want     error
	}{
		"an invitee cannot mark":   {f.robin, "", f.robinMem, AttendedCame, ErrNotAllowed},
		"not a status":             {f.jules, "", f.robinMem, "late", ErrBad},
		"not an invitee":           {f.jules, "", f.julesMem, AttendedCame, ErrBad},
		"a date of a single event": {f.jules, "2026-12-20T15:00:00", f.robinMem, AttendedCame, ErrBad},
	} {
		if err := f.c.SetAttendance(ctx, c.who, ev.ID, c.occ, c.mem, c.status); !errors.Is(err, c.want) {
			t.Fatalf("%s: %v", name, err)
		}
	}
	if err := f.c.SetAttendance(ctx, f.jules, ev.ID, "", f.robinMem, AttendedCame); err != nil {
		t.Fatal(err)
	}
	if err := f.c.SetAttendance(ctx, f.jules, ev.ID, "", f.caseyMem, AttendedDidNot); err != nil {
		t.Fatal(err)
	}
	got, err := f.c.Attendance(ctx, f.jules, ev.ID)
	if err != nil || len(got) != 2 || got[0].MarkedBy != f.julesMem {
		t.Fatalf("list: %+v %v", got, err)
	}
	// Private: an invitee reads nothing, not even their own mark.
	if _, err := f.c.Attendance(ctx, f.robin, ev.ID); !errors.Is(err, ErrNotAllowed) {
		t.Fatalf("an invitee read the marks: %v", err)
	}
	// The RSVP stays as answered.
	inv, _ := f.c.Invites(ctx, f.jules, ev.ID)
	for _, i := range inv {
		if i.MemberID == f.robinMem && i.Response != "attending" || i.MemberID == f.caseyMem && i.Response != "awaiting" {
			t.Fatalf("an RSVP changed: %+v", i)
		}
	}
	// Changing and clearing.
	if err := f.c.SetAttendance(ctx, f.jules, ev.ID, "", f.caseyMem, AttendedCame); err != nil {
		t.Fatal(err)
	}
	if err := f.c.SetAttendance(ctx, f.jules, ev.ID, "", f.robinMem, ""); err != nil {
		t.Fatal(err)
	}
	got, _ = f.c.Attendance(ctx, f.jules, ev.ID)
	if len(got) != 1 || got[0].MemberID != f.caseyMem || got[0].Status != AttendedCame {
		t.Fatalf("after change and clear: %+v", got)
	}
	// Taking someone off the invitation list drops their mark with it.
	if err := f.c.Invite(ctx, f.jules, ev.ID, []InviteInput{{MemberID: f.robinMem}}); err != nil {
		t.Fatal(err)
	}
	if got, _ = f.c.Attendance(ctx, f.jules, ev.ID); len(got) != 0 {
		t.Fatalf("a removed invitee kept a mark: %+v", got)
	}
}

// A repeating event is marked per date, and only for dates that exist and have started.
func TestAttendanceOnARepeatingEventIsPerDate(t *testing.T) {
	f, ctx := newFx(t)
	cal, _ := f.c.CreateCalendar(ctx, f.jules, CalendarInput{Name: "Family", ChangeID: "c1"})
	ev, err := f.c.CreateEvent(ctx, f.jules, EventInput{CalendarID: cal.ID, Title: "Swim", Start: "2026-12-14T09:00:00", End: "2026-12-14T10:00:00", Zone: "UTC", Rule: "FREQ=WEEKLY", ChangeID: "e1"})
	if err != nil {
		t.Fatal(err)
	}
	_ = f.c.Invite(ctx, f.jules, ev.ID, []InviteInput{{MemberID: f.robinMem}})
	if err := f.c.SetAttendance(ctx, f.jules, ev.ID, "", f.robinMem, AttendedCame); !errors.Is(err, ErrBad) {
		t.Fatalf("a repeating event without a date: %v", err)
	}
	if err := f.c.SetAttendance(ctx, f.jules, ev.ID, "2026-12-15T09:00:00", f.robinMem, AttendedCame); !errors.Is(err, ErrBad) {
		t.Fatalf("not one of its dates: %v", err)
	}
	if err := f.c.SetAttendance(ctx, f.jules, ev.ID, "2026-12-14T09:00:00", f.robinMem, AttendedCame); err != nil {
		t.Fatalf("a past date: %v", err)
	}
	if err := f.c.SetAttendance(ctx, f.jules, ev.ID, "2026-12-21T09:00:00", f.robinMem, AttendedCame); !errors.Is(err, ErrBad) {
		t.Fatalf("a date still ahead (it is the 20th): %v", err)
	}
	got, _ := f.c.Attendance(ctx, f.jules, ev.ID)
	if len(got) != 1 || got[0].Occurrence != "2026-12-14T09:00:00" {
		t.Fatalf("marks: %+v", got)
	}
}
