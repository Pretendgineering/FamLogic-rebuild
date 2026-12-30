package feed

import (
	"errors"
	"testing"
	"time"
)

func TestAScheduledPostIsOnlyTheAuthorsUntilItGoesOut(t *testing.T) {
	f, ctx := newFx(t)
	at := f.now.Add(48 * time.Hour).Format(time.RFC3339)
	p, err := f.c.CreatePost(ctx, f.robin, PostInput{Text: "Surprise party on Saturday", ChangeID: "s1", PublishAt: at})
	if err != nil || !p.Scheduled || p.PublishAt != at {
		t.Fatalf("%v %+v", err, p)
	}
	mine, _ := f.c.Posts(ctx, f.robin, time.Time{}, 10)
	if len(mine) != 1 || !mine[0].Scheduled || !mine[0].Posted.Equal(f.now.Add(48*time.Hour)) {
		t.Fatalf("the author sees it marked scheduled: %+v", mine)
	}
	for _, who := range []string{"jules", "casey"} {
		a := f.jules
		if who == "casey" {
			a = f.casey
		}
		if list, _ := f.c.Posts(ctx, a, time.Time{}, 10); len(list) != 0 {
			t.Fatalf("%s saw a post that is not out: %+v", who, list)
		}
		if _, err := f.c.AddComment(ctx, a, p.ID, "nice", "c-"+who); !errors.Is(err, ErrNotFound) {
			t.Fatalf("%s commented on it: %v", who, err)
		}
	}
	if posts, _ := f.c.ScreenPosts(ctx, f.group); len(posts) != 0 {
		t.Fatalf("a shared screen was shown it: %+v", posts)
	}
	// Once the time comes it is an ordinary post for everyone.
	*f.now = f.now.Add(49 * time.Hour)
	list, _ := f.c.Posts(ctx, f.jules, time.Time{}, 10)
	if len(list) != 1 || list[0].Scheduled || list[0].Text != "Surprise party on Saturday" {
		t.Fatalf("%+v", list)
	}
	if _, err := f.c.AddComment(ctx, f.jules, p.ID, "nice", "c2"); err != nil {
		t.Fatal(err)
	}
}

func TestAPublishTimeMustBeSensible(t *testing.T) {
	f, ctx := newFx(t)
	for name, in := range map[string]PostInput{
		"in the past":            {Text: "x", ChangeID: "a", PublishAt: f.now.Add(-time.Hour).Format(time.RFC3339)},
		"not a time":             {Text: "x", ChangeID: "b", PublishAt: "tomorrow"},
		"more than a year ahead": {Text: "x", ChangeID: "c", PublishAt: f.now.AddDate(1, 0, 2).Format(time.RFC3339)},
		"expires before it goes": {Text: "x", ChangeID: "d", PublishAt: f.now.Add(48 * time.Hour).Format(time.RFC3339), Expires: f.now.Add(24 * time.Hour).Format(time.RFC3339)},
	} {
		if _, err := f.c.CreatePost(ctx, f.robin, in); !errors.Is(err, ErrBad) {
			t.Errorf("%s: %v", name, err)
		}
	}
}

func TestTheAuthorCanTakeBackAScheduledPost(t *testing.T) {
	f, ctx := newFx(t)
	p, _ := f.c.CreatePost(ctx, f.robin, PostInput{Text: "later", ChangeID: "s", PublishAt: f.now.Add(time.Hour).Format(time.RFC3339)})
	if err := f.c.DeletePost(ctx, f.robin, p.ID); err != nil {
		t.Fatal(err)
	}
	*f.now = f.now.Add(2 * time.Hour)
	if list, _ := f.c.Posts(ctx, f.jules, time.Time{}, 10); len(list) != 0 {
		t.Fatalf("%+v", list)
	}
}
