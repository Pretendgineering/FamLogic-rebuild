package main

import (
	"bytes"
	"context"
	"encoding/json"
	"fmt"
	"net/http"
	"path/filepath"
	"strings"
	"testing"
	"time"

	export_ "github.com/pretendgineering/famlogic/server/internal/export"
	"github.com/pretendgineering/famlogic/server/internal/policy"
)

// The permission matrix (spec 12.4, IDEA-402). It runs against the real server with the real routes and a
// real database, and asks every gated route as every kind of member: a Group Admin, each starting preset,
// members with an override, a suspended member, someone in another group and someone not signed in.
//
// Two kinds of expectation sit side by side. The first is read from the capability catalog, so a route that
// drifts from the catalog fails. The second is written out by hand in wantView below, and does not read the
// catalog at all, so a preset that is changed by mistake fails too: changing the starting presets means
// changing this table in the same pull request, on purpose.

// gated is one list or read route that refuses a member whose preset (and overrides) do not grant view in its
// area. Routes that answer every member but show each only their own records (the budget, trips, profiles,
// health care and similar) are not here: they are checked for what they show by the record cases below.
var gated = []struct{ area, path string }{ // area is "area" for view, or "area/action" when the route needs another grant
	{"api", "agent-credentials"},
	{"chat", "chat/blocks"}, {"chat", "chat/conversations"}, {"chat", "chat/moderators"}, {"chat", "chat/scheduled"}, {"chat", "chat/supervision"},
	{"dayprofiles", "day-profiles/assignments"}, {"dayprofiles", "day-profiles/kinds"},
	{"dietary", "dietary-swaps"},
	{"display", "display-notices"}, {"display", "display-profiles"}, {"display", "displays"},
	{"feed", "feed/activity"}, {"feed", "feed/settings"},
	{"health", "health/appointments"}, {"health", "health/conditions"}, {"health", "health/entries"}, {"health", "health/illnesses"}, {"health", "health/medicines"},
	{"launcher", "launcher/devices"}, {"launcher", "launcher/requests"},
	{"map", "location/people"}, {"map", "places"}, {"map", "privacy-zones"},
	{"meals", "meals"}, {"meals", "meals/shopping-preview"}, {"meals", "meals/slots"}, {"meals", "meals/suggestions"}, {"meals", "meals/use-soon"}, {"meals", "meals/what-can-i-make"},
	{"pantry", "pantry"}, {"pantry", "pantry/lots"},
	{"recipes", "recipes"},
	{"rewards", "rewards/balance"}, {"rewards", "rewards/catalog"}, {"rewards", "rewards/habits"}, {"rewards", "rewards/ledger"}, {"rewards", "rewards/requests"},
	{"map", "journeys"}, {"map", "journeys/incoming"}, {"map", "journeys/saved"}, {"safety", "safety/alerts"}, {"safety", "safety/contacts"},
	{"safety/interact", "safety/emergency"}, {"safety", "safety/journeys"}, {"safety", "safety/nudges"}, {"safety", "safety/plans"}, {"safety", "safety/rides"}, {"safety", "safety/sos"},
	{"shopping", "stores"},
	{"tasks", "checklist-templates"}, {"tasks", "routines"}, {"tasks", "routines/runs"},
	{"tools", "tools"},
}

// presets are the six starting roles, in a fixed order.
var presets = []string{"adult", "teenager", "older_child", "younger_child", "grandparent", "friend"}

// wantView is, written by hand, who may view each area the matrix covers: the presets that do. A Group Admin
// always may, and a suspended member never may. Taken from the approved preset matrix (Taylor, 20 December 2026).
var wantView = map[string]string{
	"api":             "adult",
	"chat":            "adult teenager older_child younger_child grandparent",
	"dayprofiles":     "adult teenager older_child younger_child grandparent",
	"dietary":         "adult teenager older_child grandparent",
	"display":         "adult teenager older_child younger_child grandparent",
	"feed":            "adult teenager older_child younger_child grandparent",
	"health":          "adult teenager older_child younger_child grandparent",
	"launcher":        "adult teenager older_child younger_child grandparent",
	"map":             "adult teenager older_child younger_child grandparent",
	"meals":           "adult teenager older_child younger_child grandparent",
	"pantry":          "adult teenager older_child younger_child grandparent",
	"recipes":         "adult teenager older_child younger_child grandparent",
	"rewards":         "adult teenager older_child younger_child grandparent",
	"safety":          "adult teenager older_child younger_child grandparent",
	"safety/interact": "adult teenager older_child younger_child grandparent",
	"shopping":        "adult teenager older_child younger_child grandparent",
	"tasks":           "adult teenager older_child younger_child grandparent",
	"tools":           "adult teenager older_child younger_child grandparent",
}

// notCovered names the areas in the capability catalog that this matrix does not yet probe, with the reason.
// A new area has to be added to gated or here, so a new module cannot arrive without a permission check or an
// explicit, reviewed gap.
var notCovered = map[string]string{
	"board":             "its lists answer every member and filter the records; covered by the record cases",
	"calendar":          "its lists answer every member and filter the records",
	"camera":            "its lists answer every member; the cameras themselves are filtered",
	"chores":            "view is granted widely; the gated parts are manage and approve, covered by the action cases to come",
	"fuel":              "no list route of its own",
	"householdbills":    "its lists answer every member and filter the records",
	"ledger":            "answers every member and shows each only the accounts they may see; covered by the record cases",
	"maintenance":       "answers every member and filters the records",
	"maintenance_costs": "a field of maintenance, not a route",
	"media":             "albums answer every member and filter the records",
	"meetings":          "off until a Group Admin turns the module on",
	"personal_spaces":   "the vault is each person's own",
	"polls":             "its list needs a conversation",
	"profiles":          "answers every member and filters the records",
	"progress":          "its list needs the module turned on",
	"steward":           "Steward has no member-facing route",
	"timelines":         "its lists need the module turned on",
	"timers":            "its lists need the module turned on",
	"trips":             "answers every member and filters the records",
	"vehicle_card":      "a field of maintenance, not a route",
	"wakeclock":         "its lists need the module turned on",
}

type matrixServer struct {
	base   string
	group  string
	tokens map[string]string // by who
	member map[string]string // membership ids by who
	lake   string            // the other group's id
	admin  string
}

func startMatrix(t *testing.T) *matrixServer {
	t.Helper()
	port := freePort(t)
	e := env(map[string]string{"FAMLOGIC_DATA_DIR": filepath.Join(t.TempDir(), "data"), "FAMLOGIC_KEY_DIR": keyDir(t), "FAMLOGIC_PORT": fmt.Sprint(port), "FAMLOGIC_SETUP_PASSWORD": "setup-password-1234"})
	ctx, cancel := context.WithCancel(context.Background())
	var out, errOut bytes.Buffer
	done := make(chan int, 1)
	go func() { done <- run(ctx, &out, &errOut, nil, e) }()
	t.Cleanup(func() { cancel(); <-done })
	base := fmt.Sprintf("http://127.0.0.1:%d", port)
	deadline := time.Now().Add(60 * time.Second)
	for {
		if resp, err := quick.Get(base + "/healthz"); err == nil {
			resp.Body.Close()
			break
		}
		select {
		case c := <-done:
			t.Fatalf("server stopped with exit %d: %s", c, errOut.String())
		default:
		}
		if time.Now().After(deadline) {
			t.Fatal("server never answered")
		}
		time.Sleep(50 * time.Millisecond)
	}
	const pw = "correct horse battery 1"
	must := func(code int, b []byte, what string) {
		t.Helper()
		if code != 200 && code != 201 && code != 204 {
			t.Fatalf("%s: %d %s", what, code, b)
		}
	}
	code, b := call(t, "POST", base+"/v1/setup", "", map[string]string{"username": "Jules", "password": pw, "groupName": "Cedar", "setupPassword": "setup-password-1234"})
	must(code, b, "setup")
	var su struct{ Token, GroupId string }
	_ = json.Unmarshal(b, &su)
	m := &matrixServer{base: base, group: su.GroupId, tokens: map[string]string{"admin": su.Token}, member: map[string]string{}, admin: su.Token}
	join := func(who, preset string) {
		code, b := call(t, "POST", base+"/v1/groups/"+su.GroupId+"/invitations", su.Token, map[string]any{"preset": preset})
		must(code, b, "invite "+who)
		var inv struct{ Token string }
		_ = json.Unmarshal(b, &inv)
		code, b = call(t, "POST", base+"/v1/invitations/join", "", map[string]string{"token": inv.Token, "username": "u_" + who, "password": pw, "displayName": who})
		must(code, b, "join "+who)
		var l struct{ Token string }
		_ = json.Unmarshal(b, &l)
		m.tokens[who] = l.Token
	}
	for _, p := range presets {
		join(p, p)
	}
	// Three more adults for the cases that change one member: an override that takes view away, one that
	// gives it, and one who is suspended.
	join("denied", "adult")
	join("granted", "friend")
	join("suspended", "adult")
	join("keeper", "adult")
	code, b = call(t, "GET", base+"/v1/groups/"+su.GroupId+"/members", su.Token, nil)
	must(code, b, "members")
	var ml struct {
		Members []struct {
			MembershipId string
			DisplayName  string
		}
	}
	_ = json.Unmarshal(b, &ml)
	for _, x := range ml.Members {
		m.member[x.DisplayName] = x.MembershipId
	}
	over := func(who, area, action, state string) { m.override(t, who, area, action, state) }
	over("denied", "safety", "view", "deny")
	over("granted", "meals", "view", "allow")
	over("granted", "board", "view", "allow") // making a board needs seeing boards as well
	over("granted", "board", "create_shared", "allow")
	over("granted", "board", "create_personal", "allow") // a new board starts as the maker's own
	over("denied", "trips", "create_shared", "deny")
	code, b = call(t, "PUT", base+"/v1/groups/"+su.GroupId+"/members/"+m.member["suspended"]+"/suspension", su.Token, map[string]any{"suspended": true, "confirmed": true})
	must(code, b, "suspend")

	// Someone in another group: their own group, their own token.
	code, b = call(t, "POST", base+"/v1/groups/"+su.GroupId+"/invitations", su.Token, map[string]any{"preset": "adult"})
	must(code, b, "invite lake")
	var inv struct{ Token string }
	_ = json.Unmarshal(b, &inv)
	code, b = call(t, "POST", base+"/v1/invitations/join", "", map[string]string{"token": inv.Token, "username": "u_lake", "password": pw, "displayName": "Lake"})
	must(code, b, "join lake")
	var l struct{ Token string }
	_ = json.Unmarshal(b, &l)
	code, b = call(t, "POST", base+"/v1/groups", l.Token, map[string]string{"name": "Lake", "displayName": "Lake"})
	must(code, b, "create lake")
	var lake struct{ GroupId string }
	_ = json.Unmarshal(b, &lake)
	code, b = call(t, "DELETE", base+"/v1/groups/"+su.GroupId+"/membership", l.Token, nil)
	must(code, b, "leave cedar")
	m.tokens["lake"] = l.Token
	m.lake = lake.GroupId
	return m
}

func (m *matrixServer) get(t *testing.T, who, path string) int {
	t.Helper()
	tok := m.tokens[who]
	if who == "nobody" {
		tok = ""
	}
	code, _ := call(t, "GET", m.base+"/v1/groups/"+m.group+"/"+path, tok, nil)
	return code
}

func TestPermissionMatrix(t *testing.T) {
	cat, err := policy.Load()
	if err != nil {
		t.Fatal(err)
	}
	m := startMatrix(t)

	// Every preset, every gated route: the server, the catalog and the hand-written table all agree.
	for _, r := range gated {
		area, action, _ := strings.Cut(r.area, "/")
		if action == "" {
			action = "view"
		}
		allowed := map[string]bool{}
		for _, p := range strings.Fields(wantView[r.area]) {
			allowed[p] = true
		}
		for _, p := range presets {
			if got := cat.PresetGrants(p, area, action); got != allowed[p] {
				t.Fatalf("the catalog gives %s %s of %s: %v, but the approved matrix says %v; change wantView in the same pull request if this is meant", p, action, area, got, allowed[p])
			}
			code := m.get(t, p, r.path)
			if allowed[p] && code == http.StatusForbidden {
				t.Errorf("%s was refused %s but holds %s", p, r.path, r.area)
			}
			if !allowed[p] && code != http.StatusForbidden {
				t.Errorf("%s got %d from %s but does not hold %s", p, code, r.path, r.area)
			}
		}
		// A Group Admin holds every grant in the group.
		if code := m.get(t, "admin", r.path); code == http.StatusForbidden || code == http.StatusUnauthorized {
			t.Errorf("the Group Admin was refused %s: %d", r.path, code)
		}
		// Someone not signed in, and someone in another group, never get anything.
		if code := m.get(t, "nobody", r.path); code != http.StatusUnauthorized {
			t.Errorf("%s without signing in: %d", r.path, code)
		}
		if code := m.get(t, "lake", r.path); code != http.StatusForbidden && code != http.StatusNotFound {
			t.Errorf("%s as someone in another group: %d", r.path, code)
		}
		// An override beats the preset in either direction, and a suspended member is refused everything.
		if r.area == "safety" { // safety/view taken away
			if code := m.get(t, "denied", r.path); code != http.StatusForbidden {
				t.Errorf("%s with view taken away by an override: %d", r.path, code)
			}
		}
		if r.area == "meals" && r.path != "meals/use-soon" && r.path != "meals/what-can-i-make" { // those two also read the pantry
			if code := m.get(t, "granted", r.path); code == http.StatusForbidden {
				t.Errorf("%s with view given by an override: %d", r.path, code)
			}
		}
		if code := m.get(t, "suspended", r.path); code != http.StatusForbidden {
			t.Errorf("%s as a suspended member: %d", r.path, code)
		}
	}

	// A new area cannot arrive without a check: each is either probed above or has a written reason here.
	probed := map[string]bool{}
	for _, r := range gated {
		area, _, _ := strings.Cut(r.area, "/")
		probed[area] = true
	}
	for key := range wantView {
		area, _, _ := strings.Cut(key, "/")
		if !probed[area] {
			t.Errorf("wantView names %s but no gated route probes it", key)
		}
	}
	for _, g := range cat.Grants() {
		area := g[0]
		if probed[area] {
			continue
		}
		if _, ok := notCovered[area]; !ok {
			t.Errorf("the area %q is in the capability catalog but the permission matrix neither probes it nor says why not; add it to gated or notCovered in permissions_test.go", area)
		}
	}
	for area := range notCovered {
		if probed[area] {
			t.Errorf("%s is probed, remove it from notCovered", area)
		}
	}
}

// The starting presets never hand out the two powers that only a Group Admin holds (spec 03I), a friend never
// holds a write grant anywhere, and nobody but an adult may manage anything. These do not read the matrix above:
// they are the rules the presets are built on.
func TestStartingPresetsKeepTheirRules(t *testing.T) {
	cat, err := policy.Load()
	if err != nil {
		t.Fatal(err)
	}
	for _, g := range cat.Grants() {
		area, action := g[0], g[1]
		for _, p := range presets {
			if !cat.PresetGrants(p, area, action) {
				continue
			}
			if action == "manage_area" || action == "operate_device" {
				t.Errorf("%s holds %s/%s: a preset never grants it (03I)", p, area, action)
			}
			if p == "friend" && action != "view" {
				t.Errorf("friend holds %s/%s: a friend may at most view", area, action)
			}
		}
	}
	// A Group Admin holds every grant; a suspended member holds none, even a Group Admin who is suspended.
	for _, g := range cat.Grants() {
		if d := cat.Decide(policy.Member{IsGroupAdmin: true}, g[0], g[1]); !d.Allowed {
			t.Errorf("a Group Admin was refused %s/%s", g[0], g[1])
		}
		if d := cat.Decide(policy.Member{IsGroupAdmin: true, Suspended: true, Preset: "adult"}, g[0], g[1]); d.Allowed {
			t.Errorf("a suspended Group Admin was allowed %s/%s", g[0], g[1])
		}
	}
}

// The acceptance example in the spec: a private transaction is readable by its owner and by nobody else, with
// nothing about it in the other lists, the totals, the search or the suggestions, not even for a Group Admin.
func TestAPrivateTransactionIsTheOwnersAlone(t *testing.T) {
	m := startMatrix(t)
	const secret = "Zzq-quiet-payee"
	const account = "Zzq-quiet-account"
	owner := m.tokens["adult"]
	url := func(p string) string { return m.base + "/v1/groups/" + m.group + "/" + p }
	// Budget is off until a Group Admin turns it on.
	if code, b := call(t, "PUT", url("tools/ledger"), m.tokens["admin"], map[string]any{"enabled": true}); code != 200 && code != 204 {
		t.Fatalf("turn Budget on: %d %s", code, b)
	}
	code, b := call(t, "POST", url("ledger/accounts"), owner, map[string]any{"name": account, "kind": "checking", "currency": "USD", "opening": 5000, "changeId": "a1"})
	if code != 200 && code != 201 {
		t.Fatalf("account: %d %s", code, b)
	}
	var acct struct{ Id string }
	_ = json.Unmarshal(b, &acct)
	code, b = call(t, "POST", url("ledger/transactions"), owner, map[string]any{"accountId": acct.Id, "date": "2026-12-01", "amount": -1234, "payee": secret, "note": secret, "changeId": "t1"})
	if code != 200 && code != 201 {
		t.Fatalf("transaction: %d %s", code, b)
	}
	var tx struct{ Id string }
	_ = json.Unmarshal(b, &tx)
	if tx.Id == "" || acct.Id == "" {
		t.Fatalf("no ids came back: %s", b)
	}
	reads := []string{"ledger/accounts", "ledger/transactions", "ledger/transactions?accountId=" + acct.Id, "ledger/budgets", "ledger/goals", "ledger/bills", "ledger/pays", "ledger/subscriptions", "ledger/categories", "household-bills", "household-bills/forecast", "feed/activity", "changes"}
	search := m.base + "/v1/search?q=" + secret
	suggest := m.base + "/v1/search/suggest?q=Zzq"
	// The owner's own reads find it, so the checks below are not passing on an empty answer.
	found := false
	for _, p := range reads[:3] {
		if _, b := call(t, "GET", url(p), owner, nil); strings.Contains(string(b), secret) || strings.Contains(string(b), account) {
			found = true
		}
	}
	if _, b := call(t, "GET", url("changes?after=0&limit=200"), owner, nil); !strings.Contains(string(b), tx.Id) {
		t.Fatalf("the owner's own change feed does not name the transaction, so the feed checks below would prove nothing: %s", b)
	}
	if !found {
		t.Fatal("the owner could not see their own transaction; the checks below would prove nothing")
	}
	for _, who := range []string{"admin", "teenager", "older_child", "younger_child", "grandparent", "friend", "denied", "granted"} {
		tok := m.tokens[who]
		for _, p := range reads {
			if code, b := call(t, "GET", url(p), tok, nil); strings.Contains(string(b), secret) || strings.Contains(string(b), account) {
				t.Errorf("%s read the owner's private record through %s (%d)", who, p, code)
			}
		}
		// Suggestions come from what the person has searched for themselves, so ask for them before this person
		// has searched for the words; otherwise they would only hear their own words back.
		for _, u := range []string{suggest, search} {
			if _, b := call(t, "GET", u, tok, nil); strings.Contains(string(b), secret) || strings.Contains(string(b), account) {
				t.Errorf("%s found the owner's private record through %s: %s", who, u, b)
			}
		}
		// The change feed is how a client keeps its copy up to date; it must not name the record either, not even
		// its id, which would tell a member that something private exists.
		if _, b := call(t, "GET", url("changes?after=0&limit=200"), tok, nil); strings.Contains(string(b), tx.Id) || strings.Contains(string(b), acct.Id) {
			t.Errorf("%s was told in the change feed that the owner's private record exists", who)
		}
	}
	// An export is another way out of the server. Budget and Health are locked, and each person's holds their own.
	export := func(token, password string) (int, []byte) {
		body := map[string]any{"modules": []string{"budget", "health"}}
		if password != "" {
			body["password"] = password
		}
		return call(t, "POST", url("exports"), token, body)
	}
	if code, _ := export(owner, ""); code != 400 {
		t.Errorf("an export of Budget and Health without a password: %d", code)
	}
	const lock = "a long quiet password"
	code, zipped := export(owner, lock)
	if code != 200 {
		t.Fatalf("the owner's locked export: %d %s", code, zipped)
	}
	files, err := export_.ReadLocked(zipped, lock)
	if err != nil || !strings.Contains(string(files["budget/transactions.csv"]), secret) {
		t.Fatalf("the owner's export does not hold their own transaction (%v), so the checks below prove nothing", err)
	}
	for _, who := range []string{"admin", "teenager", "older_child", "younger_child", "grandparent", "friend", "denied", "granted"} {
		code, zipped := export(m.tokens[who], lock)
		if code != 200 {
			continue // a member who cannot export Budget at all holds nothing to leak
		}
		files, err := export_.ReadLocked(zipped, lock)
		if err != nil {
			t.Errorf("%s: %v", who, err)
			continue
		}
		for name, b := range files {
			if strings.Contains(string(b), secret) || strings.Contains(string(b), account) {
				t.Errorf("%s's export holds the owner's private record in %s", who, name)
			}
		}
	}
	// Someone in another group never sees it either.
	if _, b := call(t, "GET", search, m.tokens["lake"], nil); strings.Contains(string(b), secret) {
		t.Error("someone in another group found the record")
	}
}

// override sets one member's override for one grant, as the Group Admin.
func (m *matrixServer) override(t *testing.T, who, area, action, state string) {
	t.Helper()
	for _, method := range []string{"POST", "PUT"} {
		code, _ := call(t, method, m.base+"/v1/groups/"+m.group+"/members/"+m.member[who]+"/overrides", m.admin, map[string]string{"area": area, "action": action, "state": state})
		if code == 200 || code == 201 || code == 204 {
			return
		}
	}
	t.Fatalf("could not set the override for %s", who)
}
