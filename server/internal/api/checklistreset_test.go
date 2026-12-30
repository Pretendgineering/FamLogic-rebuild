package api

import (
	"context"
	"encoding/json"
	"path/filepath"
	"testing"
	"time"

	"github.com/pretendgineering/famlogic/server/internal/crypto"
	"github.com/pretendgineering/famlogic/server/internal/groups"
	"github.com/pretendgineering/famlogic/server/internal/identity"
	"github.com/pretendgineering/famlogic/server/internal/jobs"
	"github.com/pretendgineering/famlogic/server/internal/migrate"
	"github.com/pretendgineering/famlogic/server/internal/policy"
	"github.com/pretendgineering/famlogic/server/internal/records"
	"github.com/pretendgineering/famlogic/server/internal/tasks"
	"github.com/pretendgineering/famlogic/server/internal/testdb"
)

func TestChecklistResetAPI(t *testing.T) {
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
	casey, _ := svc.CreateAccount(ctx, "Casey", pw)
	gs := groups.NewService(db, time.Now)
	cedar, _ := gs.Create(ctx, jules.ID, "Cedar", "Jules")
	cat, _ := policy.Load()
	ps := policy.NewService(db, cat, time.Now)
	for _, who := range []struct{ id, name, preset string }{{robin.ID, "Robin", "adult"}, {casey.ID, "Casey", "younger_child"}} {
		inv, _ := gs.Invite(ctx, jules.ID, cedar.GroupID)
		m, err := gs.Accept(ctx, who.id, inv.Token, who.name)
		if err != nil {
			t.Fatal(err)
		}
		if err := ps.SetPreset(ctx, jules.ID, cedar.GroupID, m.MembershipID, who.preset); err != nil {
			t.Fatal(err)
		}
	}
	master, _ := crypto.NewKey()
	kr, err := crypto.NewKeyring(ctx, db, master, nil, time.Now)
	if err != nil {
		t.Fatal(err)
	}
	allow := func(ctx context.Context, acc, grp, area, action string) (bool, error) {
		d, err := ps.Check(ctx, acc, grp, area, action)
		return d.Allowed, err
	}
	rs := &records.Service{DB: db, Seal: kr, Allow: allow}
	h := Handler(Deps{Version: "v", Identity: svc, Groups: gs, Tasks: &tasks.Service{DB: db, Records: rs, Allow: allow, Jobs: &jobs.Engine{DB: db}}})
	rt, _ := svc.Login(ctx, "Robin", pw, "phone", "web")
	ct, _ := svc.Login(ctx, "Casey", pw, "phone", "web")
	base := "/v1/groups/" + cedar.GroupID + "/tasks"
	var tk Task
	rec := do(h, "POST", base, rt.Token, map[string]any{"title": "Weekly clean", "items": []string{"Vacuum", "Bins"}, "audience": map[string]any{"kind": "everyone"}, "changeId": "k1"})
	_ = json.Unmarshal(rec.Body.Bytes(), &tk)
	if rec.Code != 201 || string(tk.Kind) != "checklist" {
		t.Fatalf("create: %d %s", rec.Code, rec.Body.String())
	}
	if rec := do(h, "GET", base+"/"+tk.Id+"/reset", rt.Token, nil); rec.Code != 404 {
		t.Fatalf("no schedule yet: %d", rec.Code)
	}
	body := map[string]any{"rule": "FREQ=WEEKLY;BYDAY=SA", "start": "2026-12-26T07:00:00", "carryOver": true}
	if rec := do(h, "PUT", base+"/"+tk.Id+"/reset", ct.Token, body); rec.Code != 403 {
		t.Fatalf("a child set a reset: %d %s", rec.Code, rec.Body.String())
	}
	if rec := do(h, "PUT", base+"/"+tk.Id+"/reset", rt.Token, map[string]any{"rule": "FREQ=NONSENSE", "start": "2026-12-26T07:00:00"}); rec.Code != 400 {
		t.Fatalf("a bad rule: %d", rec.Code)
	}
	var got ChecklistReset
	rec = do(h, "PUT", base+"/"+tk.Id+"/reset", rt.Token, body)
	_ = json.Unmarshal(rec.Body.Bytes(), &got)
	if rec.Code != 200 || got.Round != 1 || got.CarryOver == nil || !*got.CarryOver || got.Rule != "FREQ=WEEKLY;BYDAY=SA" {
		t.Fatalf("set: %d %s", rec.Code, rec.Body.String())
	}
	var after Task
	rec = do(h, "POST", base+"/"+tk.Id+"/reset/now", rt.Token, nil)
	_ = json.Unmarshal(rec.Body.Bytes(), &after)
	if rec.Code != 200 || len(after.Items) != 2 {
		t.Fatalf("reset now: %d %s", rec.Code, rec.Body.String())
	}
	var rounds ChecklistRoundList
	rec = do(h, "GET", base+"/"+tk.Id+"/rounds", rt.Token, nil)
	_ = json.Unmarshal(rec.Body.Bytes(), &rounds)
	if rec.Code != 200 || len(rounds.Rounds) != 1 || string(rounds.Rounds[0].How) != "manual" || rounds.Rounds[0].Total != 2 {
		t.Fatalf("rounds: %d %s", rec.Code, rec.Body.String())
	}
	if rec := do(h, "DELETE", base+"/"+tk.Id+"/reset", rt.Token, nil); rec.Code != 204 {
		t.Fatalf("clear: %d", rec.Code)
	}
	if rec := do(h, "GET", base+"/"+tk.Id+"/reset", rt.Token, nil); rec.Code != 404 {
		t.Fatalf("cleared: %d", rec.Code)
	}
}
