package feed

import (
	"testing"
	"time"
)

// Post retention is off by default, only a Group Admin sets it, a change that removes more waits a week, and
// afterwards only plain old posts move to the recycle bin: pinned posts, posts with their own expiry, recent
// posts and everything in a group left on Keep stay.
func TestPostRetentionWaitsAWeekAndSparesWhatItShould(t *testing.T) {
	f, ctx := newFx(t)
	post := func(text string, in PostInput) Post {
		t.Helper()
		in.Text, in.ChangeID = text, "c-"+text
		p, err := f.c.CreatePost(ctx, f.robin, in)
		if err != nil {
			t.Fatalf("%s: %v", text, err)
		}
		return p
	}
	old := post("old", PostInput{})
	pinned := post("pinned", PostInput{Pinned: true})
	expiring := post("expiring", PostInput{Expires: f.now.Add(400 * 24 * time.Hour).Format(time.RFC3339)})
	// Nothing is set: a group on Keep loses nothing, however old.
	*f.now = f.now.Add(100 * 24 * time.Hour)
	if n, err := f.c.ApplyPostRetention(ctx, *f.now); err != nil || n != 0 {
		t.Fatalf("a group on Keep lost posts: %d %v", n, err)
	}
	fresh := post("fresh", PostInput{})
	st, err := f.c.Settings(ctx, f.robin)
	if err != nil || st.PostDays != 0 || st.PostRemovalsFrom != "" {
		t.Fatalf("default: %+v %v", st, err)
	}
	// Only someone who manages the Feed area can choose, and only from the allowed periods.
	if _, err := f.c.SetPostDays(ctx, f.robin, 90); err == nil {
		t.Fatal("an adult without the right changed retention")
	}
	if _, err := f.c.SetPostDays(ctx, f.jules, 45); err == nil {
		t.Fatal("an odd period was accepted")
	}
	st, err = f.c.SetPostDays(ctx, f.jules, 90)
	if err != nil || st.PostDays != 90 || st.PostRemovalsFrom != f.now.Add(PostNotice).UTC().Format(time.RFC3339) {
		t.Fatalf("set: %+v %v", st, err)
	}
	// Anyone who can see the Feed sees the date.
	if seen, _ := f.c.Settings(ctx, f.robin); seen.PostRemovalsFrom == "" {
		t.Fatalf("members were not shown the date: %+v", seen)
	}
	// During the notice week nothing goes.
	*f.now = f.now.Add(6 * 24 * time.Hour)
	if n, _ := f.c.ApplyPostRetention(ctx, *f.now); n != 0 {
		t.Fatalf("removed during the notice: %d", n)
	}
	// After it, only the plain old post goes, to the recycle bin and not for good.
	*f.now = f.now.Add(2 * 24 * time.Hour)
	n, err := f.c.ApplyPostRetention(ctx, *f.now)
	if err != nil || n != 1 {
		t.Fatalf("after the notice: %d %v", n, err)
	}
	posts, _ := f.c.Posts(ctx, f.robin, time.Time{}, 50)
	seen := map[string]bool{}
	for _, p := range posts {
		seen[p.ID] = true
	}
	if seen[old.ID] || !seen[pinned.ID] || !seen[expiring.ID] || !seen[fresh.ID] {
		t.Fatalf("wrong posts left: %+v", seen)
	}
	bin, err := f.rs.RecycleBin(ctx, f.robin)
	if err != nil || len(bin) != 1 || bin[0].ID != old.ID {
		t.Fatalf("not in the bin: %+v %v", bin, err)
	}
	if again, _ := f.c.ApplyPostRetention(ctx, *f.now); again != 0 {
		t.Fatalf("applied twice: %d", again)
	}
	// Lengthening the period needs no new wait; Keep clears the date and stops removal.
	st, _ = f.c.SetPostDays(ctx, f.jules, 365)
	if st.PostDays != 365 {
		t.Fatalf("%+v", st)
	}
	st, _ = f.c.SetPostDays(ctx, f.jules, 0)
	if st.PostDays != 0 || st.PostRemovalsFrom != "" {
		t.Fatalf("keep: %+v", st)
	}
	*f.now = f.now.Add(500 * 24 * time.Hour)
	if n, _ := f.c.ApplyPostRetention(ctx, *f.now); n != 0 {
		t.Fatalf("removed on Keep: %d", n)
	}
}

// A group that already had settings from an older release keeps every post: the new columns start at Keep.
func TestPostRetentionLeavesExistingGroupsAlone(t *testing.T) {
	f, ctx := newFx(t)
	if _, err := f.c.CreatePost(ctx, f.robin, PostInput{Text: "kept", ChangeID: "k1"}); err != nil {
		t.Fatal(err)
	}
	if _, err := f.c.SetActivityDays(ctx, f.jules, 30); err != nil {
		t.Fatal(err)
	}
	*f.now = f.now.Add(2000 * 24 * time.Hour)
	if n, err := f.c.ApplyPostRetention(ctx, *f.now); err != nil || n != 0 {
		t.Fatalf("%d %v", n, err)
	}
	if posts, _ := f.c.Posts(ctx, f.robin, time.Time{}, 10); len(posts) != 1 {
		t.Fatalf("%+v", posts)
	}
}
