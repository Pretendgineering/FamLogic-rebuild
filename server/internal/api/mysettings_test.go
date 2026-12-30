package api

import (
	"context"
	"encoding/json"
	"path/filepath"
	"testing"
	"time"

	"github.com/pretendgineering/famlogic/server/internal/groups"
	"github.com/pretendgineering/famlogic/server/internal/identity"
	"github.com/pretendgineering/famlogic/server/internal/migrate"
	"github.com/pretendgineering/famlogic/server/internal/notify"
	"github.com/pretendgineering/famlogic/server/internal/settings"
	"github.com/pretendgineering/famlogic/server/internal/testdb"
)

// A person reads and changes only their own settings in a group: the reminder
// switches, a value that does not fit is refused, a Group Admin's lock holds,
// and one person's choice never shows to another.
func TestMySettingsAPI(t *testing.T) {
	dir := t.TempDir()
	db, err := testdb.Open(filepath.Join(dir, "s.db"))
	if err != nil {
		t.Fatal(err)
	}
	defer db.Close()
	ms, _ := migrate.Embedded()
	if _, err := migrate.Up(db, ms, dir, time.Now); err != nil {
		t.Fatal(err)
	}
	ctx := context.Background()
	svc, _ := identity.NewService(db, identity.Params{Memory: 8, Time: 1, Threads: 1}, nil)
	jules, _ := svc.CreateAccount(ctx, "Jules", pw)
	robin, _ := svc.CreateAccount(ctx, "Robin", pw)
	gs := groups.NewService(db, time.Now)
	cedar, _ := gs.Create(ctx, jules.ID, "Cedar", "Jules")
	inv, _ := gs.Invite(ctx, jules.ID, cedar.GroupID)
	rm, err := gs.Accept(ctx, robin.ID, inv.Token, "Robin")
	if err != nil {
		t.Fatal(err)
	}
	cat, err := settings.Load()
	if err != nil {
		t.Fatal(err)
	}
	ss := &settings.Service{DB: db, Cat: cat}
	h := Handler(Deps{Version: "v", Identity: svc, Groups: gs, Settings: ss})
	jt, _ := svc.Login(ctx, "Jules", pw, "phone", "web")
	rt, _ := svc.Login(ctx, "Robin", pw, "phone", "web")
	base := "/v1/groups/" + cedar.GroupID + "/me/settings"

	if rec := do(h, "GET", base, "", nil); rec.Code != 401 {
		t.Fatalf("no sign-in: %d", rec.Code)
	}
	var list MySettingList
	rec := do(h, "GET", base, rt.Token, nil)
	if rec.Code != 200 {
		t.Fatalf("list: %d %s", rec.Code, rec.Body.String())
	}
	_ = json.Unmarshal(rec.Body.Bytes(), &list)
	keys := map[string]MySetting{}
	for _, s := range list.Settings {
		keys[s.Key] = s
	}
	for _, k := range []string{"profiles.size_reminders", "profiles.vaccine_reminders", "notice.mode"} {
		if _, ok := keys[k]; !ok {
			t.Fatalf("%s not listed: %s", k, rec.Body.String())
		}
	}
	if keys["profiles.vaccine_reminders"].Value != true || keys["profiles.vaccine_reminders"].Source != MySettingSourceDefault {
		t.Fatalf("default: %+v", keys["profiles.vaccine_reminders"])
	}

	// Turning one off sticks, and only for the person who did it.
	rec = do(h, "PUT", base+"/profiles.vaccine_reminders", rt.Token, map[string]any{"value": false})
	var one MySetting
	_ = json.Unmarshal(rec.Body.Bytes(), &one)
	if rec.Code != 200 || one.Value != false || one.Source != MySettingSourceChoice {
		t.Fatalf("turn off: %d %s", rec.Code, rec.Body.String())
	}
	var jl MySettingList
	_ = json.Unmarshal(do(h, "GET", base, jt.Token, nil).Body.Bytes(), &jl)
	for _, x := range jl.Settings {
		if x.Key == "profiles.vaccine_reminders" && (x.Value != true || x.Source != MySettingSourceDefault) {
			t.Fatalf("Jules sees Robin's choice: %+v", x)
		}
	}

	// A value that does not fit, and a name that is not a setting.
	if rec := do(h, "PUT", base+"/profiles.vaccine_reminders", rt.Token, map[string]any{"value": "never"}); rec.Code != 400 {
		t.Fatalf("a string for a switch: %d", rec.Code)
	}
	if rec := do(h, "PUT", base+"/notice.mode", rt.Token, map[string]any{"value": "loud"}); rec.Code != 400 {
		t.Fatalf("a choice that is not offered: %d", rec.Code)
	}
	if rec := do(h, "PUT", base+"/nothing.here", rt.Token, map[string]any{"value": true}); rec.Code != 404 {
		t.Fatalf("an unknown setting: %d", rec.Code)
	}
	if rec := do(h, "PUT", base+"/profiles.size_reminders", rt.Token, map[string]any{}); rec.Code != 400 {
		t.Fatalf("no value: %d", rec.Code)
	}

	// Another group is not mine to read.
	if rec := do(h, "GET", "/v1/groups/grp_other/me/settings", rt.Token, nil); rec.Code != 404 {
		t.Fatalf("a group I am not in: %d", rec.Code)
	}

	// The clock style: unset is the 12-hour clock as before, a person may choose 24 or the phone's way, and nothing else.
	rec = do(h, "GET", base, rt.Token, nil)
	_ = json.Unmarshal(rec.Body.Bytes(), &list)
	seen := false
	for _, s := range list.Settings {
		if s.Key == "display.clock_style" {
			seen = true
			if s.Value != "12" || s.Source != MySettingSourceDefault {
				t.Fatalf("clock style by default: %+v", s)
			}
		}
	}
	if !seen {
		t.Fatal("the clock style is not offered")
	}
	if rec := do(h, "PUT", base+"/display.clock_style", rt.Token, map[string]any{"value": "24"}); rec.Code != 200 {
		t.Fatalf("choose 24: %d %s", rec.Code, rec.Body.String())
	}
	if rec := do(h, "PUT", base+"/display.clock_style", rt.Token, map[string]any{"value": "13"}); rec.Code != 400 {
		t.Fatalf("an unknown clock style: %d", rec.Code)
	}
	if rec := do(h, "DELETE", base+"/display.clock_style", rt.Token, nil); rec.Code != 200 {
		t.Fatalf("back to the 12-hour clock: %d", rec.Code)
	}

	// Back to the default.
	rec = do(h, "DELETE", base+"/profiles.vaccine_reminders", rt.Token, nil)
	_ = json.Unmarshal(rec.Body.Bytes(), &one)
	if rec.Code != 200 || one.Value != true || one.Source != MySettingSourceDefault {
		t.Fatalf("reset: %d %s", rec.Code, rec.Body.String())
	}

	// A Group Admin's lock holds and shows as locked.
	if err := ss.Lock(ctx, "notice.preview", cedar.GroupID, jules.ID, "hidden"); err != nil {
		t.Fatal(err)
	}
	if rec := do(h, "PUT", base+"/notice.preview", rt.Token, map[string]any{"value": "full"}); rec.Code != 409 {
		t.Fatalf("a locked setting: %d", rec.Code)
	}
	rec = do(h, "GET", base, rt.Token, nil)
	_ = json.Unmarshal(rec.Body.Bytes(), &list)
	for _, s := range list.Settings {
		if s.Key == "notice.preview" && (!s.Locked || s.Value != "hidden" || s.Source != MySettingSourceLock) {
			t.Fatalf("lock not shown: %+v", s)
		}
	}

	// What the person chose here is what delivery follows: a mute and quiet hours
	// stop an ordinary notice but never an urgent one such as an SOS.
	noon := time.Date(2026, 12, 23, 3, 0, 0, 0, time.UTC)
	for _, c := range []struct{ key, val string }{{"notice.mode", "muted"}} {
		if rec := do(h, "PUT", base+"/"+c.key, rt.Token, map[string]any{"value": c.val}); rec.Code != 200 {
			t.Fatalf("%s: %d", c.key, rec.Code)
		}
	}
	prefs, err := notify.PrefsFor(ctx, ss, cedar.GroupID, rm.MembershipID)
	if err != nil {
		t.Fatal(err)
	}
	if got, _ := notify.Decide(prefs, notify.Normal, noon); got != notify.Nothing {
		t.Fatalf("a muted group let an ordinary notice through: %v", got)
	}
	if got, _ := notify.Decide(prefs, notify.Urgent, noon); got != notify.Alert {
		t.Fatalf("a muted group held an urgent notice: %v", got)
	}
	for _, c := range []struct {
		key string
		val any
	}{{"notice.mode", "all"}, {"notice.quiet.enabled", true}, {"notice.quiet.start", "22:00"}, {"notice.quiet.end", "07:00"}, {"notice.timezone", "Europe/London"}} {
		if rec := do(h, "PUT", base+"/"+c.key, rt.Token, map[string]any{"value": c.val}); rec.Code != 200 {
			t.Fatalf("%s: %d %s", c.key, rec.Code, rec.Body.String())
		}
	}
	prefs, _ = notify.PrefsFor(ctx, ss, cedar.GroupID, rm.MembershipID)
	if got, _ := notify.Decide(prefs, notify.Normal, noon); got != notify.CountOnly {
		t.Fatalf("quiet hours let an ordinary notice alert: %v", got)
	}
	if got, _ := notify.Decide(prefs, notify.Urgent, noon); got != notify.Alert {
		t.Fatalf("quiet hours held an urgent notice: %v", got)
	}

	// Values the delivery code could not read are refused, so a typo never stops notifications.
	for _, c := range []struct {
		key string
		val any
	}{{"notice.timezone", "Mars/Base"}, {"notice.quiet.start", "late"}, {"notice.mute_until", "tomorrow"}} {
		if rec := do(h, "PUT", base+"/"+c.key, rt.Token, map[string]any{"value": c.val}); rec.Code != 400 {
			t.Fatalf("%s %v: %d", c.key, c.val, rec.Code)
		}
	}
}

// A Group Admin may set a default for the whole group. It reaches everyone who has not chosen, a person's own choice
// always wins, setting or clearing it never changes what anyone already chose, and only a Group Admin can touch it.
func TestGroupDefaultsForPersonalSettings(t *testing.T) {
	dir := t.TempDir()
	db, err := testdb.Open(filepath.Join(dir, "s.db"))
	if err != nil {
		t.Fatal(err)
	}
	defer db.Close()
	ms, _ := migrate.Embedded()
	if _, err := migrate.Up(db, ms, dir, time.Now); err != nil {
		t.Fatal(err)
	}
	ctx := context.Background()
	svc, _ := identity.NewService(db, identity.Params{Memory: 8, Time: 1, Threads: 1}, nil)
	jules, _ := svc.CreateAccount(ctx, "Jules", pw)
	robin, _ := svc.CreateAccount(ctx, "Robin", pw)
	sam, _ := svc.CreateAccount(ctx, "Sam", pw)
	gs := groups.NewService(db, time.Now)
	cedar, _ := gs.Create(ctx, jules.ID, "Cedar", "Jules")
	for _, a := range []struct{ id, name string }{{robin.ID, "Robin"}, {sam.ID, "Sam"}} {
		inv, _ := gs.Invite(ctx, jules.ID, cedar.GroupID)
		if _, err := gs.Accept(ctx, a.id, inv.Token, a.name); err != nil {
			t.Fatal(err)
		}
	}
	cat, err := settings.Load()
	if err != nil {
		t.Fatal(err)
	}
	h := Handler(Deps{Version: "v", Identity: svc, Groups: gs, Settings: &settings.Service{DB: db, Cat: cat}})
	jt, _ := svc.Login(ctx, "Jules", pw, "phone", "web")
	rt, _ := svc.Login(ctx, "Robin", pw, "phone", "web")
	st, _ := svc.Login(ctx, "Sam", pw, "phone", "web")
	base := "/v1/groups/" + cedar.GroupID + "/me/settings/display.clock_style"
	defaults := "/v1/groups/" + cedar.GroupID + "/settings/defaults"
	read := func(token string) MySetting {
		var one MySetting
		rec := do(h, "GET", "/v1/groups/"+cedar.GroupID+"/me/settings", token, nil)
		var list MySettingList
		_ = json.Unmarshal(rec.Body.Bytes(), &list)
		for _, s := range list.Settings {
			if s.Key == "display.clock_style" {
				one = s
			}
		}
		return one
	}

	// Sam has already chosen the 12-hour clock for themselves.
	if rec := do(h, "PUT", base, st.Token, map[string]any{"value": "12"}); rec.Code != 200 {
		t.Fatalf("Sam chooses: %d", rec.Code)
	}

	// Only a Group Admin sees or sets the group's defaults.
	if rec := do(h, "GET", defaults, rt.Token, nil); rec.Code != 403 {
		t.Fatalf("a member reading the defaults: %d", rec.Code)
	}
	if rec := do(h, "PUT", defaults+"/display.clock_style", rt.Token, map[string]any{"value": "24"}); rec.Code != 403 {
		t.Fatalf("a member setting a default: %d", rec.Code)
	}
	if rec := do(h, "PUT", defaults+"/display.clock_style", jt.Token, map[string]any{"value": "13"}); rec.Code != 400 {
		t.Fatalf("a value that is not offered: %d", rec.Code)
	}
	if rec := do(h, "PUT", defaults+"/notice.mode", jt.Token, map[string]any{"value": "muted"}); rec.Code != 404 {
		t.Fatalf("a setting that takes no group default: %d", rec.Code)
	}

	// The admin's default reaches Robin, who has not chosen, and never Sam, who has.
	var got GroupSettingDefault
	rec := do(h, "PUT", defaults+"/display.clock_style", jt.Token, map[string]any{"value": "24"})
	_ = json.Unmarshal(rec.Body.Bytes(), &got)
	if rec.Code != 200 || got.Value != "24" || got.CatalogDefault != "12" {
		t.Fatalf("set: %d %s", rec.Code, rec.Body.String())
	}
	if s := read(rt.Token); s.Value != "24" || s.Source != MySettingSourceGroup {
		t.Fatalf("Robin follows the group: %+v", s)
	}
	if s := read(st.Token); s.Value != "12" || s.Source != MySettingSourceChoice {
		t.Fatalf("Sam's own choice wins: %+v", s)
	}

	// A person's own choice still wins afterwards, and resetting returns to the group's default.
	if rec := do(h, "PUT", base, rt.Token, map[string]any{"value": "phone"}); rec.Code != 200 {
		t.Fatalf("Robin chooses: %d", rec.Code)
	}
	if s := read(rt.Token); s.Value != "phone" || s.Source != MySettingSourceChoice {
		t.Fatalf("Robin's choice: %+v", s)
	}
	if rec := do(h, "DELETE", base, rt.Token, nil); rec.Code != 200 {
		t.Fatalf("Robin resets: %d", rec.Code)
	}
	if s := read(rt.Token); s.Value != "24" || s.Source != MySettingSourceGroup {
		t.Fatalf("reset goes back to the group's default: %+v", s)
	}

	// The admin lists it, and clearing it changes nobody's own choice.
	var list GroupSettingDefaultList
	rec = do(h, "GET", defaults, jt.Token, nil)
	_ = json.Unmarshal(rec.Body.Bytes(), &list)
	if rec.Code != 200 || len(list.Settings) == 0 || list.Settings[0].Key != "display.clock_style" || list.Settings[0].Value != "24" {
		t.Fatalf("list: %d %s", rec.Code, rec.Body.String())
	}
	if rec := do(h, "DELETE", defaults+"/display.clock_style", jt.Token, nil); rec.Code != 200 {
		t.Fatalf("clear: %d", rec.Code)
	}
	if s := read(rt.Token); s.Value != "12" || s.Source != MySettingSourceDefault {
		t.Fatalf("back to the standard value: %+v", s)
	}
	if s := read(st.Token); s.Value != "12" || s.Source != MySettingSourceChoice {
		t.Fatalf("Sam is unchanged: %+v", s)
	}
}
