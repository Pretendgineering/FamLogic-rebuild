package jobs

import (
	"context"
	"errors"
	"strconv"
	"strings"
	"testing"
	"time"
)

func listOf(n int) string {
	p := make([]string, n)
	for i := range p {
		p[i] = strconv.Itoa(i)
	}
	return strings.Join(p, ",")
}

// A rule can come from a followed feed, a file, CalDAV or a request, so none may cost the server without limit.
// Repeated values in a list used to multiply into billions of times per day and hang the engine.
func TestRulesCannotCostWithoutLimit(t *testing.T) {
	// Repeated values count once, so this is one time a day.
	r, err := ParseRule("FREQ=DAILY;BYHOUR=" + strings.Repeat("1,", 100) + "1;BYMINUTE=" + strings.Repeat("0,", 100) + "0;BYSECOND=" + strings.Repeat("0,", 100) + "0")
	if err != nil {
		t.Fatalf("repeated values should collapse: %v", err)
	}
	if len(r.ByHour) != 1 || len(r.ByMinute) != 1 || len(r.BySecond) != 1 {
		t.Fatalf("not collapsed: %+v", r)
	}
	if got := r.String(); !strings.Contains(got, "BYHOUR=1;BYMINUTE=0;BYSECOND=0") {
		t.Fatalf("string: %s", got)
	}
	// Too many different times a day.
	for name, rule := range map[string]string{
		"every second":      "FREQ=DAILY;BYHOUR=" + listOf(24) + ";BYMINUTE=" + listOf(60) + ";BYSECOND=" + listOf(60),
		"every minute":      "FREQ=DAILY;BYHOUR=" + listOf(24) + ";BYMINUTE=" + listOf(60),
		"yearly every min":  "FREQ=YEARLY;BYHOUR=" + listOf(24) + ";BYMINUTE=" + listOf(60),
		"a very long rule":  "FREQ=DAILY;BYHOUR=" + strings.Repeat("1,", MaxRuleLength) + "1",
		"every five, plus1": "FREQ=DAILY;BYHOUR=" + listOf(24) + ";BYMINUTE=0,1,2,3,4,5,6,7,8,9,10,11,12",
	} {
		if _, err := ParseRule(rule); err == nil {
			t.Fatalf("%s was accepted", name)
		}
	}
	// Up to the limit is still fine: every five minutes all day.
	five := make([]string, 0, 12)
	for m := 0; m < 60; m += 5 {
		five = append(five, strconv.Itoa(m))
	}
	if _, err := ParseRule("FREQ=DAILY;BYHOUR=" + listOf(24) + ";BYMINUTE=" + strings.Join(five, ",")); err != nil {
		t.Fatalf("every five minutes should be allowed: %v", err)
	}
	// Frequencies finer than a day are refused, quickly and as unsupported (the engine reads this as a bad rule).
	for _, f := range []string{"HOURLY", "MINUTELY", "SECONDLY"} {
		if _, err := ParseRule("FREQ=" + f); !errors.Is(err, ErrUnsupported) {
			t.Fatalf("%s: %v", f, err)
		}
	}
}

// Rules that can never match again, and dense legal ones, return promptly.
func TestAwkwardRulesReturnPromptly(t *testing.T) {
	loc, _ := LoadZone("UTC")
	start, _ := ParseLocal("2026-01-05T00:30:00")
	after := time.Date(2026, 12, 30, 0, 0, 0, 0, time.UTC)
	for name, rule := range map[string]string{
		"30 February":            "FREQ=YEARLY;BYMONTH=2;BYMONTHDAY=30",
		"the 366th day, 3 years": "FREQ=YEARLY;INTERVAL=3;BYYEARDAY=366",
		"31 February monthly":    "FREQ=MONTHLY;INTERVAL=1000;BYMONTH=2;BYMONTHDAY=31",
		"densest allowed":        "FREQ=DAILY;BYHOUR=" + listOf(24) + ";BYMINUTE=0,5,10,15,20,25,30,35,40,45,50,55",
		"every 5th set position": "FREQ=YEARLY;BYDAY=MO,TU,WE,TH,FR,SA,SU;BYSETPOS=1,2,3,4,5,-1,-2,-3",
	} {
		r, err := ParseRule(rule)
		if err != nil {
			t.Fatalf("%s: %v", name, err)
		}
		done := make(chan struct{})
		go func() {
			defer close(done)
			_, _, _ = Schedule{Start: start, Zone: loc, Rule: r}.Next(after)
			_, _ = Schedule{Start: start, Zone: loc, Rule: r}.Occurrences(after, after.AddDate(0, 0, 40), 0)
		}()
		select {
		case <-done:
		case <-time.After(10 * time.Second):
			t.Fatalf("%s: still running after 10 seconds", name)
		}
	}
}

// A refused rule is an error from Put, never a loop: a source with an hourly or too-dense rule is not stored, and
// one already stored whose rule no longer parses is left alone while the other sources keep running.
func TestEngineRefusesAndSurvivesRulesItCannotRun(t *testing.T) {
	ctx := context.Background()
	c := &clock{}
	c.set("2026-09-10T12:00:00Z")
	db := openDB(t)
	e := newEngine(db, c, "a")
	rec := &recorder{}
	e.Register("test.note", rec.handler)
	for _, rule := range []string{"FREQ=HOURLY;BYMINUTE=30", "FREQ=MINUTELY", "FREQ=SECONDLY", "FREQ=DAILY;BYHOUR=" + listOf(24) + ";BYMINUTE=" + listOf(60)} {
		err := e.Put(ctx, Source{Key: "x", Kind: "test.note", Start: "2026-08-10T18:00:00", Zone: "UTC", Rule: rule})
		if !errors.Is(err, ErrBad) {
			t.Fatalf("%q: %v", rule, err)
		}
	}
	if err := e.Put(ctx, Source{Key: "fine", Kind: "test.note", Start: "2026-08-10T18:00:00", Zone: "UTC", Rule: "FREQ=DAILY"}); err != nil {
		t.Fatal(err)
	}
	if err := e.Put(ctx, Source{Key: "stored", Kind: "test.note", Start: "2026-08-10T18:00:00", Zone: "UTC", Rule: "FREQ=DAILY"}); err != nil {
		t.Fatal(err)
	}
	// Written by an older version: a rule the parser now refuses, straight into the table.
	if _, err := db.ExecContext(ctx, `UPDATE job_sources SET rule = ? WHERE source_key = 'stored'`, "FREQ=DAILY;BYHOUR="+listOf(24)+";BYMINUTE="+listOf(60)+";BYSECOND="+listOf(60)); err != nil {
		t.Fatal(err)
	}
	c.add(30 * time.Hour)
	done := make(chan error, 1)
	go func() { _, err := e.Tick(ctx); done <- err }()
	select {
	case err := <-done:
		if err != nil {
			t.Fatal(err)
		}
	case <-time.After(10 * time.Second):
		t.Fatal("the engine did not finish a tick")
	}
	if len(statuses(t, e, "stored")) != 0 || len(statuses(t, e, "fine")) == 0 {
		t.Fatalf("stored %v fine %v", statuses(t, e, "stored"), statuses(t, e, "fine"))
	}
}
