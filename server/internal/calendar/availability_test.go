package calendar

import (
	"errors"
	"testing"
	"time"
)

func TestAvailabilityShowsBusyTimeOnlyNeverWhatItIs(t *testing.T) {
	f, ctx := newFx(t)
	fam := f.cal(t, f.robin, "Family", nil, "p1")
	own := f.cal(t, f.jules, "Jules", nil, "p2") // private to Jules
	e, err := f.c.CreateEvent(ctx, f.robin, ev(fam.ID, "Party", "2026-12-28T15:00:00", "2026-12-28T16:00:00", "UTC", "", "a1"))
	if err != nil {
		t.Fatal(err)
	}
	if err := f.c.Invite(ctx, f.robin, e.ID, []InviteInput{{MemberID: f.julesMem}}); err != nil {
		t.Fatal(err)
	}
	for i, w := range [][2]string{{"2026-12-28T17:00:00", "2026-12-28T18:00:00"}, {"2026-12-28T17:30:00", "2026-12-28T19:00:00"}, {"2026-12-29T09:00:00", "2026-12-29T10:00:00"}} {
		if _, err := f.c.CreateEvent(ctx, f.jules, ev(own.ID, "Private appointment", w[0], w[1], "UTC", "", "a2"+string(rune('a'+i)))); err != nil {
			t.Fatal(err)
		}
	}
	from, to := time.Date(2026, 12, 28, 0, 0, 0, 0, time.UTC), time.Date(2026, 12, 30, 0, 0, 0, 0, time.UTC)
	got, err := f.c.Availability(ctx, f.robin, e.ID, from, to)
	if err != nil || len(got) != 2 {
		t.Fatalf("%v %+v", err, got)
	}
	var jules MemberBusy
	for _, m := range got {
		if m.MemberID == f.julesMem {
			jules = m
		}
	}
	// The overlapping appointments are one stretch, and the second day's is another; nothing names them.
	if len(jules.Busy) != 2 || !jules.Busy[0].End.Equal(time.Date(2026, 12, 28, 19, 0, 0, 0, time.UTC)) || !jules.Busy[0].Start.Equal(time.Date(2026, 12, 28, 17, 0, 0, 0, time.UTC)) {
		t.Fatalf("%+v", jules.Busy)
	}
	// The organiser's own calendar holds only this event, so they are free.
	for _, m := range got {
		if m.MemberID == f.robinMem && len(m.Busy) != 0 {
			t.Fatalf("the event itself counted: %+v", m.Busy)
		}
	}
	// An invitee cannot compare; a window that is too wide or backwards is refused.
	if _, err := f.c.Availability(ctx, f.jules, e.ID, from, to); !errors.Is(err, ErrNotAllowed) {
		t.Fatalf("%v", err)
	}
	if _, err := f.c.Availability(ctx, f.robin, e.ID, from, from.Add(MaxAvailabilitySpan+time.Hour)); !errors.Is(err, ErrBad) {
		t.Fatalf("%v", err)
	}
	if _, err := f.c.Availability(ctx, f.robin, e.ID, to, from); !errors.Is(err, ErrBad) {
		t.Fatalf("%v", err)
	}
}

func TestAvailabilityLeavesOutWhatAPersonDeclined(t *testing.T) {
	f, ctx := newFx(t)
	fam := f.cal(t, f.robin, "Family", nil, "p1")
	e, _ := f.c.CreateEvent(ctx, f.robin, ev(fam.ID, "Party", "2026-12-28T15:00:00", "2026-12-28T16:00:00", "UTC", "", "b1"))
	other, _ := f.c.CreateEvent(ctx, f.robin, ev(fam.ID, "Dentist", "2026-12-28T17:00:00", "2026-12-28T18:00:00", "UTC", "", "b2"))
	if err := f.c.Invite(ctx, f.robin, e.ID, []InviteInput{{MemberID: f.julesMem}}); err != nil {
		t.Fatal(err)
	}
	if err := f.c.Invite(ctx, f.robin, other.ID, []InviteInput{{MemberID: f.julesMem}}); err != nil {
		t.Fatal(err)
	}
	from, to := time.Date(2026, 12, 28, 0, 0, 0, 0, time.UTC), time.Date(2026, 12, 29, 0, 0, 0, 0, time.UTC)
	busyOf := func() int {
		got, err := f.c.Availability(ctx, f.robin, e.ID, from, to)
		if err != nil {
			t.Fatal(err)
		}
		for _, m := range got {
			if m.MemberID == f.julesMem {
				return len(m.Busy)
			}
		}
		return -1
	}
	if n := busyOf(); n != 1 {
		t.Fatalf("an event Jules may be going to blocks time: %d", n)
	}
	if err := f.c.Respond(ctx, f.jules, other.ID, "", "not_attending", 0); err != nil {
		t.Fatal(err)
	}
	if n := busyOf(); n != 0 {
		t.Fatalf("one Jules declined still blocked time: %d", n)
	}
}
