package board

import (
	"errors"
	"strings"
	"testing"
	"time"
)

// newTold counts the "new notice" messages an account got.
func newTold(k *sink, account string) int {
	n := 0
	for _, m := range k.to(account) {
		if strings.HasPrefix(m.Preview, "New notice") {
			n++
		}
	}
	return n
}

// A scheduled notice: only its author sees it until its time, it asks nobody to acknowledge and tells nobody,
// then it appears at exactly its time and the people who can read the board are told once.
func TestAScheduledNoticeIsTheAuthorsUntilItGoesOut(t *testing.T) {
	f, ctx := newFx(t)
	k := &sink{}
	f.c.Notify = k
	fam, _ := f.c.CreateBoard(ctx, f.robin, BoardInput{Name: "Family", Audience: everyone(), ChangeID: "b1"})
	at := f.now.Add(3 * time.Hour)
	for name, in := range map[string]NoticeInput{
		"in the past":       {PublishAt: f.now.Add(-time.Minute).Format(time.RFC3339)},
		"over a year ahead": {PublishAt: f.now.Add(400 * 24 * time.Hour).Format(time.RFC3339)},
		"expiry first":      {PublishAt: at.Format(time.RFC3339), Expires: at.Add(-time.Minute).Format(time.RFC3339)},
		"deadline first":    {PublishAt: at.Format(time.RFC3339), Required: true, AckDeadline: at.Add(-time.Minute).Format(time.RFC3339)},
		"not a time":        {PublishAt: "tomorrow"},
	} {
		in.BoardID, in.Text, in.ChangeID, in.Notify = fam.ID, "Soon", "bad-"+name, true
		if _, err := f.c.CreateNotice(ctx, f.robin, in); !errors.Is(err, ErrBad) {
			t.Fatalf("%s: %v", name, err)
		}
	}
	n, err := f.c.CreateNotice(ctx, f.robin, NoticeInput{BoardID: fam.ID, Title: "Pool opens", Text: "Saturday", Required: true,
		PublishAt: at.Format(time.RFC3339), AckDeadline: at.Add(24 * time.Hour).Format(time.RFC3339), Notify: true, ChangeID: "n1"})
	if err != nil || !n.Scheduled || !n.Posted.Equal(at.Truncate(time.Second)) {
		t.Fatalf("create: %+v %v", n, err)
	}
	if len(k.got) != 0 {
		t.Fatalf("someone was told before it went out: %+v", k.got)
	}
	mine, _ := f.c.Notices(ctx, f.robin, fam.ID)
	if len(mine) != 1 || !mine[0].Scheduled {
		t.Fatalf("the author lost sight of it: %+v", mine)
	}
	if theirs, _ := f.c.Notices(ctx, f.jules, fam.ID); len(theirs) != 0 {
		t.Fatalf("someone else saw a scheduled notice: %+v", theirs)
	}
	if shown, _ := f.c.ScreenNotices(ctx, f.robin.GroupID, fam.ID); len(shown) != 0 {
		t.Fatalf("a screen showed it: %+v", shown)
	}
	if err := f.c.Acknowledge(ctx, f.jules, n.ID); !errors.Is(err, ErrNotFound) {
		t.Fatalf("acknowledged before it was out: %v", err)
	}
	if told, _ := f.c.Sweep(ctx, f.now.Add(time.Hour)); told != 0 || len(k.got) != 0 {
		t.Fatalf("early sweep: %d %+v", told, k.got)
	}

	*f.now = at.Add(10 * time.Minute)
	if theirs, _ := f.c.Notices(ctx, f.jules, fam.ID); len(theirs) != 1 || theirs[0].Scheduled {
		t.Fatalf("it did not appear at its time: %+v", theirs)
	}
	if _, err := f.c.Sweep(ctx, *f.now); err != nil {
		t.Fatal(err)
	}
	if newTold(k, "acc_jules") != 1 || len(k.to("acc_robin")) != 0 {
		t.Fatalf("who was told: %+v", k.got)
	}
	if _, err := f.c.Sweep(ctx, f.now.Add(time.Hour)); err != nil || newTold(k, "acc_jules") != 1 {
		t.Fatalf("told twice: %v %+v", err, k.got)
	}
	if err := f.c.Acknowledge(ctx, f.jules, n.ID); err != nil {
		t.Fatalf("could not acknowledge once out: %v", err)
	}
}

// Left alone by notify=false: nobody is told when it goes out.
func TestAScheduledNoticeCanGoOutQuietly(t *testing.T) {
	f, ctx := newFx(t)
	k := &sink{}
	f.c.Notify = k
	fam, _ := f.c.CreateBoard(ctx, f.robin, BoardInput{Name: "Family", Audience: everyone(), ChangeID: "b1"})
	at := f.now.Add(time.Hour)
	if _, err := f.c.CreateNotice(ctx, f.robin, NoticeInput{BoardID: fam.ID, Text: "Quietly", PublishAt: at.Format(time.RFC3339), ChangeID: "q"}); err != nil {
		t.Fatal(err)
	}
	*f.now = at.Add(time.Minute)
	_, _ = f.c.Sweep(ctx, *f.now)
	if len(k.got) != 0 {
		t.Fatalf("told when it was not to: %+v", k.got)
	}
	if theirs, _ := f.c.Notices(ctx, f.jules, fam.ID); len(theirs) != 1 {
		t.Fatalf("it did not appear: %+v", theirs)
	}
}
