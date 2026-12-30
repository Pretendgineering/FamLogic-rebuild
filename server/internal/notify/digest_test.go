package notify

import (
	"testing"
	"time"

	"github.com/pretendgineering/famlogic/server/internal/settings"
)

func TestDigestsHoldOnlyOrdinaryUpdatesAndAreBuiltWhenSent(t *testing.T) {
	f, ctx := newFx(t)
	cat, _ := settings.Load()
	st := &settings.Service{DB: f.s.DB, Cat: cat, Now: f.s.Now}
	f.s.Settings = st
	set := func(k string, v any) {
		t.Helper()
		if err := st.Set(ctx, k, f.group, f.robin, "acc_robin", v); err != nil {
			t.Fatal(err)
		}
	}

	// Off by default: an update arrives as it always did and nothing is queued.
	if out, n, _ := f.s.Notify(ctx, notice(f)); out != Alert || n != 2 {
		t.Fatalf("off: %v %d", out, n)
	}
	var queued int
	f.s.DB.QueryRow(`SELECT COUNT(*) FROM digest_queue`).Scan(&queued)
	if queued != 0 {
		t.Fatalf("nothing waits when digests are off: %d", queued)
	}

	// Digest only, evening, in New York. Ordinary updates wait and are counted; urgent, important and essential never do.
	set("notice.digest.mode", "digest_only")
	set("notice.digest.when", "evening")
	set("notice.timezone", "America/New_York")
	for i := 0; i < 3; i++ {
		n := notice(f)
		n.RecordRef = "rec_" + string(rune('a'+i))
		if out, rows, _ := f.s.Notify(ctx, n); out != CountOnly || rows != 0 {
			t.Fatalf("a digest-only update is held and counted: %v %d", out, rows)
		}
	}
	imp := notice(f)
	imp.Priority = Important
	if out, _, _ := f.s.Notify(ctx, imp); out == Nothing {
		t.Fatal("an important notice is not held")
	}
	urgent := notice(f)
	urgent.Priority = Urgent
	if out, rows, _ := f.s.Notify(ctx, urgent); out != Alert || rows == 0 {
		t.Fatalf("an urgent notice is never held: %v %d", out, rows)
	}
	ess := notice(f)
	ess.Essential = true
	if out, rows, _ := f.s.Notify(ctx, ess); out != Alert || rows == 0 {
		t.Fatalf("an essential notice is never held: %v %d", out, rows)
	}
	f.s.DB.QueryRow(`SELECT COUNT(*) FROM digest_queue WHERE state = 'waiting'`).Scan(&queued)
	if queued != 3 {
		t.Fatalf("three ordinary updates wait: %d", queued)
	}

	// 12:00 UTC is 07:00 in New York: not yet evening.
	if n, err := f.s.RunDigests(ctx); err != nil || n != 0 {
		t.Fatalf("too early: %d %v", n, err)
	}
	// 23:30 UTC is 18:30 in New York. One update has since become something Robin may not see.
	*f.now = time.Date(2026, 12, 21, 23, 30, 0, 0, time.UTC)
	f.s.DB.Exec(`UPDATE digest_queue SET category = 'health' WHERE record_ref = 'rec_a'`)
	if err := f.p.SetOverride(ctx, "acc_jules", f.group, f.robin, "health", "view", "deny"); err != nil {
		t.Fatal(err)
	}
	if n, err := f.s.RunDigests(ctx); err != nil || n != 1 {
		t.Fatalf("the evening digest goes out: %d %v", n, err)
	}
	items, _ := f.s.Next(ctx, "dev_phone", 50)
	var digest *Item
	for i := range items {
		if items[i].Category == "digest" {
			digest = &items[i]
		}
	}
	if digest == nil || digest.Count != 2 {
		t.Fatalf("it holds the two updates still allowed, not the third: %+v", items)
	}
	// Once only per slot and day.
	if n, _ := f.s.RunDigests(ctx); n != 0 {
		t.Fatalf("a slot goes out once: %d", n)
	}
}
