package calendar

import (
	"strings"
	"testing"
	"time"
)

// An event stored by an older version with a rule the parser now refuses reads as an error for that event alone,
// which the calendar views already leave out; it never makes a view fail or loop.
func TestAnEventWhoseRuleIsNowRefusedIsLeftOut(t *testing.T) {
	var hours, mins []string
	for i := 0; i < 24; i++ {
		hours = append(hours, string(rune('0'+i/10))+string(rune('0'+i%10)))
	}
	for i := 0; i < 60; i++ {
		mins = append(mins, string(rune('0'+i/10))+string(rune('0'+i%10)))
	}
	e := Event{ID: "e1", Title: "Dense", Start: "2026-12-29T19:00:00", Zone: "UTC", Rule: "FREQ=DAILY;BYHOUR=" + strings.Join(hours, ",") + ";BYMINUTE=" + strings.Join(mins, ",") + ";BYSECOND=0,30"}
	done := make(chan error, 1)
	go func() {
		_, err := e.instances(time.Date(2026, 12, 29, 0, 0, 0, 0, time.UTC), time.Date(2027, 1, 29, 0, 0, 0, 0, time.UTC))
		done <- err
	}()
	select {
	case err := <-done:
		if err == nil {
			t.Fatal("a rule over the limit was read as fine")
		}
	case <-time.After(10 * time.Second):
		t.Fatal("reading the event did not finish")
	}
}
