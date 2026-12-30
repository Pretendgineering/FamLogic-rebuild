package thereabouts

import (
	"context"
	"errors"
	"testing"

	"github.com/pretendgineering/famlogic/server/internal/notify"
)

type powerNotes struct{ got []notify.Notice }

func (n *powerNotes) Notify(_ context.Context, x notify.Notice) (notify.Outcome, int, error) {
	n.got = append(n.got, x)
	return notify.Alert, 1, nil
}

func TestABatteryPlanIsValidatedAndDefaultsWhenNeverSet(t *testing.T) {
	f, ctx := newFx(t)
	p, err := f.c.Power(ctx, f.casey)
	if err != nil || p.LowPercent != 20 || p.CriticalPercent != 10 || p.Saver != SaverOff || p.LowAlert {
		t.Fatalf("defaults: %+v %v", p, err)
	}
	for _, bad := range []Power{
		{LowPercent: 4, CriticalPercent: 2}, {LowPercent: 60}, {LowPercent: 20, CriticalPercent: 20}, {Saver: "turbo"}, {MinIntervalSec: 5}, {MinIntervalSec: 5000},
	} {
		if _, err := f.c.SetPower(ctx, f.casey, bad); !errors.Is(err, ErrBad) {
			t.Fatalf("%+v should be refused: %v", bad, err)
		}
	}
	got, err := f.c.SetPower(ctx, f.casey, Power{Saver: SaverSaver, MinIntervalSec: 120, LowAlert: true})
	if err != nil || got.LowPercent != 20 || got.Saver != SaverSaver || got.MinIntervalSec != 120 || !got.LowAlert {
		t.Fatalf("%+v %v", got, err)
	}
	if other, _ := f.c.Power(ctx, f.robin); other.LowAlert {
		t.Fatalf("one person's plan is not another's: %+v", other)
	}
}

func TestALowBatteryNoteGoesOnlyToPeopleWhoAlreadySeeTheBatteryAndOnlyOncePerDrop(t *testing.T) {
	f, ctx := newFx(t)
	log := &powerNotes{}
	f.c.Notify = log
	set := on(f, f.robinMem)
	set.Battery = true
	if _, err := f.c.SetSettings(ctx, f.casey, set); err != nil {
		t.Fatal(err)
	}
	report := func(pct int, charging bool) {
		t.Helper()
		if _, err := f.c.Report(ctx, f.casey, Position{Lat: 10.5, Lng: 20.5, AccuracyM: 10, BatteryPercent: &pct, Charging: &charging}); err != nil {
			t.Fatal(err)
		}
	}
	// Without asking for the note, nothing is sent however low it goes.
	if _, err := f.c.SetPower(ctx, f.casey, Power{}); err != nil {
		t.Fatal(err)
	}
	report(8, false)
	if len(log.got) != 0 {
		t.Fatalf("no note unless asked for: %+v", log.got)
	}
	if _, err := f.c.SetPower(ctx, f.casey, Power{LowAlert: true}); err != nil {
		t.Fatal(err)
	}
	report(60, false)
	report(19, false)
	if len(log.got) != 1 || log.got[0].AccountID != "acc_robin" || log.got[0].Preview != "Battery is low" || log.got[0].RecordRef != f.caseyMem {
		t.Fatalf("low, to the one person who sees it: %+v", log.got)
	}
	report(18, false)
	report(15, false)
	if len(log.got) != 1 {
		t.Fatalf("not again while it keeps falling: %d", len(log.got))
	}
	report(9, false)
	if len(log.got) != 2 || log.got[1].Preview != "Battery is very low" {
		t.Fatalf("critical is one more note: %+v", log.got)
	}
	// Charging starts it over; the next fall is told again.
	report(12, true)
	report(80, false)
	report(18, false)
	if len(log.got) != 3 {
		t.Fatalf("a new drop after charging is told: %d", len(log.got))
	}
	// Someone who does not see the battery is never told, and a person who stopped sharing the battery tells nobody.
	set.Battery = false
	if _, err := f.c.SetSettings(ctx, f.casey, set); err != nil {
		t.Fatal(err)
	}
	report(90, false)
	report(5, false)
	if len(log.got) != 3 {
		t.Fatalf("not sharing the battery means no note: %d", len(log.got))
	}
}
