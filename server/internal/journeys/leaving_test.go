package journeys

import (
	"errors"
	"testing"
	"time"

	"github.com/pretendgineering/famlogic/server/internal/places"
)

func TestASavedTripStartsByItselfWhenItsPersonLeavesThePlaceAndNotMoreThanOncePerHour(t *testing.T) {
	f, ctx := newFx(t)
	home, err := f.pl.Create(ctx, f.jules, places.Input{Name: "Home", Shape: places.Circle, Centre: places.Point{Lat: baseLat, Lng: baseLng}, RadiusM: 100, Shared: true})
	if err != nil {
		t.Fatal(err)
	}
	if _, err := f.c.Save(ctx, f.jules, "Nope", Input{Destination: "School", StartsOnLeaving: "pl_hidden"}); !errors.Is(err, ErrBad) {
		t.Fatalf("only a place the person can see can start a trip: %v", err)
	}
	s, err := f.c.Save(ctx, f.jules, "School run", Input{Destination: "School", Minutes: 15, StartsOnLeaving: home.ID,
		Recipients: []RecipientInput{{Member: f.robinMem, Departure: true}}})
	if err != nil || s.StartsOnLeaving != home.ID {
		t.Fatalf("%+v %v", s, err)
	}
	// A trip without the setting never starts by itself.
	if _, err := f.c.Save(ctx, f.jules, "By hand", Input{Destination: "Gym"}); err != nil {
		t.Fatal(err)
	}
	if err := f.c.Left(ctx, f.jules, f.julesMem, "pl_elsewhere"); err != nil {
		t.Fatal(err)
	}
	if mine, _ := f.c.Mine(ctx, f.jules); len(mine) != 0 {
		t.Fatalf("leaving another place starts nothing: %+v", mine)
	}
	if err := f.c.Left(ctx, f.jules, f.julesMem, home.ID); err != nil {
		t.Fatal(err)
	}
	mine, _ := f.c.Mine(ctx, f.jules)
	if len(mine) != 1 || mine[0].Destination != "School" || len(mine[0].Recipients) != 1 {
		t.Fatalf("leaving the place starts the trip for the people chosen: %+v", mine)
	}
	// Standing at the edge: not again while it is going, nor within the hour once it ends.
	if err := f.c.Left(ctx, f.jules, f.julesMem, home.ID); err != nil {
		t.Fatal(err)
	}
	if _, err := f.c.Cancel(ctx, f.jules, mine[0].ID); err != nil {
		t.Fatal(err)
	}
	told := len(f.sent) // cancelling tells the people chosen; what follows must tell nobody more
	*f.now = f.now.Add(20 * time.Minute)
	if err := f.c.Left(ctx, f.jules, f.julesMem, home.ID); err != nil {
		t.Fatal(err)
	}
	if m, _ := f.c.Mine(ctx, f.jules); len(m) != 0 || len(f.sent) != told {
		t.Fatalf("not twice in an hour: %+v told %d then %d", m, told, len(f.sent))
	}
	*f.now = f.now.Add(2 * time.Hour)
	if err := f.c.Left(ctx, f.jules, f.julesMem, home.ID); err != nil {
		t.Fatal(err)
	}
	if m, _ := f.c.Mine(ctx, f.jules); len(m) != 1 {
		t.Fatalf("a later departure starts it again: %+v", m)
	}
	// Someone else leaving the place starts nobody else's trip.
	if err := f.c.Left(ctx, f.robin, f.robinMem, home.ID); err != nil {
		t.Fatal(err)
	}
	if m, _ := f.c.Mine(ctx, f.robin); len(m) != 0 {
		t.Fatalf("another person's trips are theirs alone: %+v", m)
	}
}
