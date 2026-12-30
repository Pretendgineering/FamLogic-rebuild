package privacycheck

import (
	"context"
	"path/filepath"
	"strings"
	"testing"
	"time"

	"github.com/pretendgineering/famlogic/server/internal/groups"
	"github.com/pretendgineering/famlogic/server/internal/journeys"
	"github.com/pretendgineering/famlogic/server/internal/migrate"
	"github.com/pretendgineering/famlogic/server/internal/privacyzones"
	"github.com/pretendgineering/famlogic/server/internal/records"
	"github.com/pretendgineering/famlogic/server/internal/safety"
	"github.com/pretendgineering/famlogic/server/internal/testdb"
	"github.com/pretendgineering/famlogic/server/internal/thereabouts"
)

type loc struct{ s thereabouts.Settings }

func (l loc) Settings(context.Context, records.Actor) (thereabouts.Settings, error) { return l.s, nil }

type zs []privacyzones.Zone

func (z zs) List(context.Context, records.Actor) ([]privacyzones.Zone, error) { return z, nil }

type cs []safety.Contact

func (c cs) Contacts(context.Context, records.Actor) ([]safety.Contact, error) { return c, nil }

type ts []journeys.Saved

func (t ts) Saved(context.Context, records.Actor) ([]journeys.Saved, error) { return t, nil }

func TestThePrivacyCheckupSaysWhoSeesWhatInPlainWordsAndIsDueOncePerYear(t *testing.T) {
	dir := t.TempDir()
	db, err := testdb.Open(filepath.Join(dir, "f.db"))
	if err != nil {
		t.Fatal(err)
	}
	defer db.Close()
	ms, _ := migrate.Embedded()
	if _, err := migrate.Up(db, ms, dir, time.Now); err != nil {
		t.Fatal(err)
	}
	now := time.Date(2026, 12, 30, 9, 0, 0, 0, time.UTC)
	clock := func() time.Time { return now }
	for _, id := range []string{"acc_jules", "acc_robin"} {
		if _, err := db.Exec(`INSERT INTO accounts (id, username, username_key, password_hash, created_at) VALUES (?, ?, ?, 'x', ?)`, id, id, id, now.Format(time.RFC3339Nano)); err != nil {
			t.Fatal(err)
		}
	}
	g := groups.NewService(db, clock)
	ctx := context.Background()
	cedar, err := g.Create(ctx, "acc_jules", "Cedar", "Jules")
	if err != nil {
		t.Fatal(err)
	}
	inv, _ := g.Invite(ctx, "acc_jules", cedar.GroupID)
	robin, err := g.Accept(ctx, "acc_robin", inv.Token, "Robin")
	if err != nil {
		t.Fatal(err)
	}
	me := records.Actor{AccountID: "acc_jules", GroupID: cedar.GroupID}
	src := &Sources{DB: db, Now: clock,
		Location: loc{thereabouts.Settings{Enabled: true, Audience: thereabouts.Selected, Viewers: []string{robin.MembershipID}, Precision: thereabouts.Approximate, History: true, HistoryDays: thereabouts.KeepForever, Battery: true}},
		Zones:    zs{{Name: "Home"}},
		Contacts: cs{{MembershipID: robin.MembershipID, Name: "Robin"}},
		Trips:    ts{{Name: "School run", Recipients: []journeys.RecipientInput{{Member: robin.MembershipID, ETA: true}}}, {Name: "Practice", StartsOnLeaving: "pl_home", Recipients: []journeys.RecipientInput{{Member: robin.MembershipID, Departure: true}}}},
	}
	s := &Service{DB: db, Now: clock, Providers: []Provider{src.Provider()}}
	c, err := s.Get(ctx, me)
	if err != nil {
		t.Fatal(err)
	}
	all := ""
	for _, sec := range c.Sections {
		for _, it := range sec.Items {
			all += it.Text + "\n"
		}
	}
	for _, want := range []string{"share your location with Robin, roughly", "also see your battery level", "kept until you delete them", "Only you can replay them", "1 private zone hide your location: Home", "SOS, Robin are told", "School run tells Robin", "Practice starts by itself when you leave a place, and tells Robin"} {
		if !strings.Contains(all, want) {
			t.Fatalf("the check-up should say %q:\n%s", want, all)
		}
	}
	if !c.Due || c.LastDoneAt != "" {
		t.Fatalf("never done means due: %+v", c)
	}
	// Finishing it quietens it for a year, and it is due again after that.
	if c, _ = s.Done(ctx, me); c.Due || c.LastDoneAt == "" {
		t.Fatalf("done: %+v", c)
	}
	now = now.Add(364 * 24 * time.Hour)
	if c, _ = s.Get(ctx, me); c.Due {
		t.Fatalf("not due before a year: %+v", c)
	}
	now = now.Add(2 * 24 * time.Hour)
	if c, _ = s.Get(ctx, me); !c.Due {
		t.Fatalf("due after a year: %+v", c)
	}
	// Someone else's finishing never counts for me, and a person who shares nothing is told so.
	other := records.Actor{AccountID: "acc_robin", GroupID: cedar.GroupID}
	src.Location = loc{thereabouts.Settings{}}
	if c, _ = s.Get(ctx, other); !c.Due || !strings.Contains(c.Sections[0].Items[0].Text, "not sharing your location with anyone") {
		t.Fatalf("%+v", c)
	}
}
