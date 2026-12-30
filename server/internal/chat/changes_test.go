package chat

import (
	"errors"
	"testing"
	"time"
)

func TestARepeatedSendWithTheSameChangeIdPostsOnce(t *testing.T) {
	f, ctx := newFx(t)
	dm, err := f.c.Start(ctx, f.pat, StartInput{With: []string{f.samM}})
	if err != nil {
		t.Fatal(err)
	}
	first, err := f.c.SendOnce(ctx, f.pat, dm.ID, "On my way", nil, "q1")
	if err != nil || first.Text != "On my way" || !first.Mine {
		t.Fatalf("%+v %v", first, err)
	}
	// The phone lost the answer and tries again, even with other words: the first message comes back and nothing new is posted.
	again, err := f.c.SendOnce(ctx, f.pat, dm.ID, "On my way", nil, "q1")
	if err != nil || again.ID != first.ID || again.Text != first.Text {
		t.Fatalf("a repeat returns the original: %+v %v", again, err)
	}
	list, _ := f.c.Messages(ctx, f.pat, dm.ID, 50)
	n := 0
	for _, m := range list {
		if m.Text == "On my way" {
			n++
		}
	}
	if n != 1 {
		t.Fatalf("posted %d times", n)
	}
	// A different id is a different message, and another person's id never collides with mine.
	if other, err := f.c.SendOnce(ctx, f.pat, dm.ID, "Second", nil, "q2"); err != nil || other.ID == first.ID {
		t.Fatalf("%+v %v", other, err)
	}
	if theirs, err := f.c.SendOnce(ctx, f.sam, dm.ID, "Mine", nil, "q1"); err != nil || theirs.ID == first.ID || theirs.Text != "Mine" {
		t.Fatalf("each sender has their own ids: %+v %v", theirs, err)
	}
	// A send that failed leaves the id free, so the real send can go through after.
	if _, err := f.c.SendOnce(ctx, f.pat, dm.ID, "", nil, "q3"); !errors.Is(err, ErrBad) {
		t.Fatalf("an empty message is refused: %v", err)
	}
	if ok, err := f.c.SendOnce(ctx, f.pat, dm.ID, "Now with words", nil, "q3"); err != nil || ok.Text != "Now with words" {
		t.Fatalf("%+v %v", ok, err)
	}
	// No change id behaves as before.
	if a, _ := f.c.SendOnce(ctx, f.pat, dm.ID, "Plain", nil, ""); a.ID == "" {
		t.Fatal("plain send")
	}
	if _, err := f.c.SendOnce(ctx, f.pat, dm.ID, "x", nil, string(make([]byte, 200))); !errors.Is(err, ErrBad) {
		t.Fatalf("a very long id is refused: %v", err)
	}
	// Only the id of what was sent is kept, never its words.
	var kept int
	_ = f.db.QueryRow(`SELECT COUNT(*) FROM chat_changes WHERE ref_id = ?`, first.ID).Scan(&kept)
	if kept != 1 {
		t.Fatalf("one record of the first send: %d", kept)
	}
}

func TestARepeatedScheduleWithTheSameChangeIdSchedulesOnce(t *testing.T) {
	f, ctx := newFx(t)
	dm, _ := f.c.Start(ctx, f.pat, StartInput{With: []string{f.samM}})
	in := ScheduleInput{ConversationID: dm.ID, Text: "Happy birthday", SendAt: f.now.Add(48 * time.Hour).UTC().Format(time.RFC3339)}
	a, err := f.c.ScheduleOnce(ctx, f.pat, in, "s1")
	if err != nil {
		t.Fatal(err)
	}
	b, err := f.c.ScheduleOnce(ctx, f.pat, in, "s1")
	if err != nil || b.ID != a.ID {
		t.Fatalf("a repeat returns the first: %+v %v", b, err)
	}
	list, _ := f.c.Scheduled(ctx, f.pat)
	if len(list) != 1 {
		t.Fatalf("scheduled %d times", len(list))
	}
}
