package journeys

import (
	"errors"
	"testing"
	"time"
)

func TestPastTripsAreMineOnlyFinishedAndOfThatDay(t *testing.T) {
	f, ctx := newFx(t)
	*f.now = time.Date(2026, 12, 20, 8, 0, 0, 0, time.UTC)
	a, _ := f.c.Start(ctx, f.jules, Input{Destination: "School", Minutes: 10})
	*f.now = f.now.Add(15 * time.Minute)
	if _, err := f.c.Arrive(ctx, f.jules, a.ID); err != nil {
		t.Fatal(err)
	}
	f.c.Start(ctx, f.jules, Input{Destination: "Lake", Minutes: 10}) // still going: not listed
	if _, err := f.c.Start(ctx, f.robin, Input{Destination: "Work", Minutes: 10}); err != nil {
		t.Fatal(err)
	}
	got, err := f.c.PastOn(ctx, f.jules, "2026-12-20")
	if err != nil || len(got) != 1 || got[0].Destination != "School" || got[0].Status != Arrived || got[0].StartedAt >= got[0].EndedAt {
		t.Fatalf("one finished trip of mine: %+v %v", got, err)
	}
	if other, _ := f.c.PastOn(ctx, f.jules, "2026-12-21"); len(other) != 0 {
		t.Fatalf("another day has none: %+v", other)
	}
	if mine, _ := f.c.PastOn(ctx, f.robin, "2026-12-20"); len(mine) != 0 {
		t.Fatalf("never someone else's trips: %+v", mine)
	}
	if _, err := f.c.PastOn(ctx, f.jules, "nope"); !errors.Is(err, ErrBad) {
		t.Fatalf("a day is needed: %v", err)
	}
}
