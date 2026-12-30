package api

import (
	"context"
	"encoding/json"
	"errors"
	"path/filepath"
	"testing"
	"time"

	"github.com/pretendgineering/famlogic/server/internal/displays"
	"github.com/pretendgineering/famlogic/server/internal/groups"
	"github.com/pretendgineering/famlogic/server/internal/identity"
	"github.com/pretendgineering/famlogic/server/internal/migrate"
	"github.com/pretendgineering/famlogic/server/internal/policy"
	"github.com/pretendgineering/famlogic/server/internal/testdb"
	"github.com/pretendgineering/famlogic/server/internal/tiles"
)

// A Group Admin shows a join code on a screen. It is short, single use, always waits for approval, never
// gives the Group Admin role, is replaced by a newer one and comes down the moment it is used or cancelled.
func TestJoinCodeOnScreen(t *testing.T) {
	dir := t.TempDir()
	db, err := testdb.Open(filepath.Join(dir, "t.db"))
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
	cat, _ := policy.Load()
	ps := policy.NewService(db, cat, time.Now)
	inv, _ := gs.Invite(ctx, jules.ID, cedar.GroupID)
	m, err := gs.Accept(ctx, robin.ID, inv.Token, "Robin")
	if err != nil {
		t.Fatal(err)
	}
	if err := ps.SetPreset(ctx, jules.ID, cedar.GroupID, m.MembershipID, "adult"); err != nil {
		t.Fatal(err)
	}
	allow := func(ctx context.Context, acc, grp, area, action string) (bool, error) {
		d, err := ps.Check(ctx, acc, grp, area, action)
		return d.Allowed, err
	}
	tc, _ := tiles.Load()
	h := Handler(Deps{Version: "v", Identity: svc, Groups: gs, Policy: ps, Displays: &displays.Service{DB: db, Allow: allow, Tiles: tc}})
	jt, _ := svc.Login(ctx, "Jules", pw, "phone", "web")
	rt, _ := svc.Login(ctx, "Robin", pw, "phone", "web")
	g := "/v1/groups/" + cedar.GroupID
	var disp Display
	rec := do(h, "POST", g+"/displays", jt.Token, map[string]any{"name": "Hall TV", "viewer": map[string]any{"modules": []string{}, "addGroceries": false, "timers": false}})
	_ = json.Unmarshal(rec.Body.Bytes(), &disp)
	if rec.Code != 201 {
		t.Fatalf("display: %d %s", rec.Code, rec.Body.String())
	}
	var pr DisplayPairing
	rec = do(h, "POST", "/v1/display-pairing", "", nil)
	_ = json.Unmarshal(rec.Body.Bytes(), &pr)
	if rec := do(h, "POST", g+"/displays/"+disp.Id+"/pairing", jt.Token, map[string]any{"code": pr.Code}); rec.Code != 204 {
		t.Fatalf("pair: %d", rec.Code)
	}
	var cl DisplayClaim
	rec = do(h, "POST", "/v1/display-pairing/"+pr.Id+"/claim", "", map[string]any{"secret": pr.Secret})
	_ = json.Unmarshal(rec.Body.Bytes(), &cl)
	if cl.Token == nil {
		t.Fatalf("claim: %d %s", rec.Code, rec.Body.String())
	}
	screen := *cl.Token
	code := g + "/displays/" + disp.Id + "/join-code"

	if rec := do(h, "GET", "/v1/display/join-code", screen, nil); rec.Code != 404 {
		t.Fatalf("no code yet: %d", rec.Code)
	}
	if rec := do(h, "POST", code, rt.Token, nil); rec.Code != 403 {
		t.Fatalf("only a Group Admin: %d", rec.Code)
	}
	if rec := do(h, "POST", code, screen, nil); rec.Code != 401 {
		t.Fatalf("a screen cannot make its own code: %d", rec.Code)
	}
	for _, bad := range []string{"group_admin", "admin", "nonsense"} {
		if rec := do(h, "POST", code, jt.Token, map[string]any{"preset": bad}); rec.Code != 400 {
			t.Fatalf("role %q: %d", bad, rec.Code)
		}
	}
	if rec := do(h, "POST", g+"/displays/dsp_nope/join-code", jt.Token, nil); rec.Code != 404 {
		t.Fatalf("no such screen: %d", rec.Code)
	}

	var shown JoinCodeShown
	rec = do(h, "POST", code, jt.Token, nil)
	_ = json.Unmarshal(rec.Body.Bytes(), &shown)
	if rec.Code != 201 || time.Until(shown.ExpiresAt) > JoinCodeLifetime || time.Until(shown.ExpiresAt) < JoinCodeLifetime-time.Minute {
		t.Fatalf("show: %d %s", rec.Code, rec.Body.String())
	}
	var first ScreenJoinCode
	rec = do(h, "GET", "/v1/display/join-code", screen, nil)
	_ = json.Unmarshal(rec.Body.Bytes(), &first)
	if rec.Code != 200 || first.Token == "" {
		t.Fatalf("the screen shows it: %d %s", rec.Code, rec.Body.String())
	}
	if rec := do(h, "GET", "/v1/display/join-code", jt.Token, nil); rec.Code != 401 {
		t.Fatalf("an account's token is never a screen: %d", rec.Code)
	}
	var list InvitationList
	_ = json.Unmarshal(do(h, "GET", g+"/invitations", jt.Token, nil).Body.Bytes(), &list)
	waiting := 0
	for _, i := range list.Invitations {
		if i.Status == "pending" {
			waiting++
			if !i.NeedsApproval {
				t.Fatal("a join code always waits for approval")
			}
		}
	}
	if waiting != 1 {
		t.Fatalf("one code is waiting: %d", waiting)
	}

	// A newer code replaces the old one, which stops working.
	var second ScreenJoinCode
	do(h, "POST", code, jt.Token, nil)
	_ = json.Unmarshal(do(h, "GET", "/v1/display/join-code", screen, nil).Body.Bytes(), &second)
	if second.Token == "" || second.Token == first.Token {
		t.Fatal("a new code replaces the old")
	}
	if _, err := gs.Preview(ctx, first.Token); !errors.Is(err, groups.ErrInvalidInvitation) {
		t.Fatalf("the old code is cancelled: %v", err)
	}

	// Using it takes it down, and the newcomer waits for approval.
	sum, err := gs.Accept(ctx, sam.ID, second.Token, "Sam")
	if err != nil {
		t.Fatal(err)
	}
	if rec := do(h, "GET", "/v1/display/join-code", screen, nil); rec.Code != 404 {
		t.Fatalf("a used code comes down: %d", rec.Code)
	}
	if !sum.Suspended {
		t.Fatalf("a newcomer by code waits for approval: %+v", sum)
	}
	if rec := do(h, "GET", "/v1/groups", *cl.Token, nil); rec.Code != 401 {
		t.Fatalf("a code never signs a device in: %d", rec.Code)
	}

	// Cancelling takes the code down at once.
	do(h, "POST", code, jt.Token, nil)
	var third ScreenJoinCode
	_ = json.Unmarshal(do(h, "GET", "/v1/display/join-code", screen, nil).Body.Bytes(), &third)
	if rec := do(h, "DELETE", code, rt.Token, nil); rec.Code != 403 {
		t.Fatalf("only a Group Admin can cancel: %d", rec.Code)
	}
	if rec := do(h, "DELETE", code, jt.Token, nil); rec.Code != 204 {
		t.Fatalf("cancel: %d", rec.Code)
	}
	if rec := do(h, "GET", "/v1/display/join-code", screen, nil); rec.Code != 404 {
		t.Fatalf("a cancelled code comes down: %d", rec.Code)
	}
	if _, err := gs.Preview(ctx, third.Token); !errors.Is(err, groups.ErrInvalidInvitation) {
		t.Fatalf("a cancelled code does not work: %v", err)
	}
	if rec := do(h, "DELETE", code, jt.Token, nil); rec.Code != 404 {
		t.Fatalf("nothing to cancel: %d", rec.Code)
	}
}
