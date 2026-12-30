package journeys

import (
	"errors"
	"testing"
	"time"
)

func TestUsualTimeComesOnlyFromMyOwnFinishedTripsToTheSameDestination(t *testing.T) {
	f, ctx := newFx(t)
	run := func(actor int, dest string, minutes int, arrive bool) {
		t.Helper()
		a := f.jules
		if actor == 1 {
			a = f.robin
		}
		j, err := f.c.Start(ctx, a, Input{Destination: dest, Minutes: 10})
		if err != nil {
			t.Fatal(err)
		}
		*f.now = f.now.Add(time.Duration(minutes) * time.Minute)
		if arrive {
			if _, err := f.c.Arrive(ctx, a, j.ID); err != nil {
				t.Fatal(err)
			}
		} else if _, err := f.c.Cancel(ctx, a, j.ID); err != nil {
			t.Fatal(err)
		}
		*f.now = f.now.Add(time.Minute)
	}
	if u, err := f.c.Usual(ctx, f.jules, "School", ""); err != nil || u.Minutes != 0 || u.Trips != 0 {
		t.Fatalf("nothing yet: %+v %v", u, err)
	}
	run(0, "School", 12, true)
	run(0, "school", 14, true)
	if u, _ := f.c.Usual(ctx, f.jules, "School", ""); u.Minutes != 0 || u.Trips != 2 {
		t.Fatalf("two trips are not enough to say usually: %+v", u)
	}
	run(0, "School", 30, false) // cancelled trips never count
	run(0, "Lake", 50, true)    // another destination never counts
	run(1, "School", 90, true)  // someone else's trips never count
	run(0, "School", 13, true)
	u, err := f.c.Usual(ctx, f.jules, "SCHOOL", "")
	if err != nil || u.Minutes != 13 || u.Trips != 3 {
		t.Fatalf("the middle of 12, 13 and 14, from three trips: %+v %v", u, err)
	}
	if other, _ := f.c.Usual(ctx, f.robin, "School", ""); other.Minutes != 0 || other.Trips != 1 {
		t.Fatalf("each person has their own: %+v", other)
	}
	// Only the last ten count, so a habit that changes is followed.
	for i := 0; i < 10; i++ {
		run(0, "School", 20, true)
	}
	if u, _ := f.c.Usual(ctx, f.jules, "School", ""); u.Minutes != 20 || u.Trips != 10 {
		t.Fatalf("the last ten trips: %+v", u)
	}
	if _, err := f.c.Usual(ctx, f.jules, "", ""); !errors.Is(err, ErrBad) {
		t.Fatalf("a destination is needed: %v", err)
	}
}
