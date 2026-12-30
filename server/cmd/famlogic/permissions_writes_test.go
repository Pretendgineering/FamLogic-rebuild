package main

import (
	"encoding/json"
	"fmt"
	"net/http"
	"strings"
	"testing"
	"time"

	"github.com/pretendgineering/famlogic/server/internal/policy"
)

// The write half of the permission matrix: the same members, asked to make things. Each case is one create route
// with a body that is valid, so a refusal can only be the permission. As in the read half, the expected answers
// come from the capability catalog and are also written by hand.

type writeCase struct {
	grant string // "area/action" the route needs
	path  string
	body  func(who string) map[string]any
}

var writeCases = []writeCase{
	{"board/create_shared", "boards", func(w string) map[string]any { return map[string]any{"name": "Notes " + w, "changeId": "b-" + w} }},
	{"calendar/create_personal", "calendars", func(w string) map[string]any { return map[string]any{"name": "Cal " + w, "changeId": "c-" + w} }},
	{"profiles/create_shared", "profiles", func(w string) map[string]any { return map[string]any{"name": "Pip " + w, "changeId": "p-" + w} }},
	{"health/create_personal", "health/medicines", func(w string) map[string]any { return map[string]any{"name": "Vit " + w, "changeId": "h-" + w} }},
	{"recipes/create_personal", "recipes", func(w string) map[string]any {
		return map[string]any{"title": "Soup " + w, "servings": 2, "ingredients": []any{}, "steps": []string{"boil"}}
	}},
	{"recipes/create_shared", "recipes", func(w string) map[string]any {
		return map[string]any{"title": "Shared soup " + w, "servings": 2, "ingredients": []any{}, "steps": []string{"boil"}, "shared": true}
	}},
	{"rewards/manage_catalog", "rewards/catalog", func(w string) map[string]any { return map[string]any{"title": "Treat " + w, "cost": 5} }},
	{"feed/create_shared", "feed/posts", func(w string) map[string]any { return map[string]any{"text": "hello " + w, "changeId": "f-" + w} }},
	{"shopping/create_shared", "stores", func(w string) map[string]any { return map[string]any{"name": "Corner " + w} }},
	{"tasks/create_personal", "tasks", func(w string) map[string]any { return map[string]any{"title": "Task " + w, "changeId": "t-" + w} }},
	{"maintenance/create_shared", "maintenance/assets", func(w string) map[string]any {
		return map[string]any{"kind": "vehicle", "name": "Van " + w, "changeId": "m-" + w}
	}},
	{"map/create_personal", "places", func(w string) map[string]any {
		return map[string]any{"name": "Home " + w, "shape": "circle", "centre": map[string]any{"lat": 1.0, "lng": 1.0}}
	}},
	{"map/create_shared", "places", func(w string) map[string]any {
		return map[string]any{"name": "Shared " + w, "shape": "circle", "centre": map[string]any{"lat": 1.0, "lng": 1.0}, "shared": true}
	}},
	{"trips/create_shared", "trips", func(w string) map[string]any { return map[string]any{"name": "Coast " + w, "changeId": "tr-" + w} }},
}

// wantGrant is, written by hand, who holds each grant the write cases use: the presets that do. A Group Admin
// always does; a suspended member never does.
var wantGrant = map[string]string{
	"board/create_shared":       "adult",
	"calendar/create_personal":  "adult teenager older_child",
	"profiles/create_shared":    "adult",
	"health/create_personal":    "adult teenager older_child younger_child grandparent",
	"recipes/create_personal":   "adult teenager grandparent",
	"recipes/create_shared":     "adult",
	"rewards/manage_catalog":    "adult",
	"feed/create_shared":        "adult",
	"shopping/create_shared":    "adult",
	"tasks/create_personal":     "adult teenager grandparent",
	"maintenance/create_shared": "adult",
	"map/create_personal":       "adult teenager older_child younger_child grandparent",
	"map/create_shared":         "adult",
	"trips/create_shared":       "adult teenager",
}

func (m *matrixServer) post(t *testing.T, who string, path string, body any) (int, []byte) {
	t.Helper()
	tok := m.tokens[who]
	if who == "nobody" {
		tok = ""
	}
	return call(t, "POST", m.base+"/v1/groups/"+m.group+"/"+path, tok, body)
}

func TestWriteActionsFollowThePermissions(t *testing.T) {
	cat, err := policy.Load()
	if err != nil {
		t.Fatal(err)
	}
	m := startMatrix(t)
	for _, c := range writeCases {
		area, action, _ := strings.Cut(c.grant, "/")
		allowed := map[string]bool{}
		for _, p := range strings.Fields(wantGrant[c.grant]) {
			allowed[p] = true
		}
		who := func(w string) string { return strings.ReplaceAll(w, "_", "") } // names in a body are plain words
		for _, p := range presets {
			if got := cat.PresetGrants(p, area, action); got != allowed[p] {
				t.Fatalf("the catalog gives %s %s of %s: %v, but the approved matrix says %v; change wantGrant in the same pull request if this is meant", p, action, area, got, allowed[p])
			}
			code, b := m.post(t, p, c.path, c.body(who(p)))
			switch {
			case allowed[p] && code != 201 && code != 200:
				t.Errorf("%s was refused %s (%s): %d %s", p, c.path, c.grant, code, b)
			case !allowed[p] && code != http.StatusForbidden:
				t.Errorf("%s got %d from %s but does not hold %s", p, code, c.path, c.grant)
			}
		}
		if code, b := m.post(t, "admin", c.path, c.body("admin")); code != 201 && code != 200 {
			t.Errorf("the Group Admin was refused %s: %d %s", c.path, code, b)
		}
		if code, _ := m.post(t, "nobody", c.path, c.body("nobody")); code != http.StatusUnauthorized {
			t.Errorf("%s without signing in: %d", c.path, code)
		}
		if code, _ := m.post(t, "lake", c.path, c.body("lake")); code != http.StatusForbidden && code != http.StatusNotFound {
			t.Errorf("%s as someone in another group: %d", c.path, code)
		}
		if code, _ := m.post(t, "suspended", c.path, c.body("suspended")); code != http.StatusForbidden {
			t.Errorf("%s as a suspended member: %d", c.path, code)
		}
	}
	// Overrides beat the preset when making things: an Allow gives a friend a board, a Deny takes trips from an adult.
	if code, b := m.post(t, "granted", "boards", map[string]any{"name": "Allowed by override", "changeId": "o1"}); code != 201 && code != 200 {
		t.Errorf("a friend with an Allow override was refused a board: %d %s", code, b)
	}
	if code, _ := m.post(t, "denied", "trips", map[string]any{"name": "Denied by override", "changeId": "o2"}); code != http.StatusForbidden {
		t.Errorf("an adult with a Deny override made a trip: %d", code)
	}

	// Every create grant in the catalog is either tried above or listed with a reason, so a new action cannot arrive unchecked.
	tried := map[string]bool{}
	for _, c := range writeCases {
		tried[c.grant] = true
	}
	for _, g := range cat.Grants() {
		k := g[0] + "/" + g[1]
		if strings.HasPrefix(g[1], "create_") && !tried[k] {
			if _, ok := writeNotCovered[k]; !ok {
				t.Errorf("%s is a create grant in the capability catalog that the write matrix neither tries nor explains; add it to writeCases or writeNotCovered in permissions_writes_test.go", k)
			}
		}
	}
	for k := range writeNotCovered {
		if tried[k] {
			t.Errorf("%s is tried, remove it from writeNotCovered", k)
		}
	}
}

// writeNotCovered names the create grants the write matrix does not yet try, with the reason.
var writeNotCovered = map[string]string{
	"board/create_personal":           "the same people as create_shared; the board create route carries both",
	"calendar/create_shared":          "made with the same route as a personal calendar, by the audience chosen",
	"chores/create_shared":            "needs a chore with a repeat and an assignee set up first",
	"dayprofiles/create_shared":       "needs a kind of day body with more setup",
	"dietary/create_shared":           "its create route needs a tag first",
	"launcher/create_shared":          "made through a device that asks to be set up",
	"meals/create_shared":             "needs a plan with a slot first",
	"pantry/create_shared":            "needs a lot of stock set up first",
	"personal_spaces/create_personal": "the vault is each person's own",
	"polls/create_shared":             "needs a conversation first",
	"profiles/create_personal":        "made with the same route as a shared profile",
	"shopping/create_personal":        "a list is made inside a store",
	"tasks/create_shared":             "made with the same route as a personal task, by the audience chosen",
	"timelines/create_shared":         "needs the module turned on",
	"timers/create_shared":            "needs the module turned on",
	"wakeclock/create_shared":         "needs the module turned on",
	"polls/create_personal":           "needs a conversation first",
	"maintenance_costs/create_shared": "a field of a maintenance record, not a route",
	"vehicle_card/create_shared":      "a field of a maintenance record, not a route",
	"fuel/create_shared":              "made inside a vehicle record",
	"timers/create_personal":          "needs the module turned on",
	"timelines/create_personal":       "needs the module turned on",
	"meetings/create_shared":          "needs the module turned on",
	"display/create_shared":           "made through a device that asks to be set up",
	"media/create_personal":           "made inside an album",
	"media/create_shared":             "made inside an album",
	"progress/create_personal":        "needs the module turned on",
	"progress/create_shared":          "needs the module turned on",
	"ledger/create_personal":          "needs Budget turned on; covered by the private transaction case",
	"householdbills/create_shared":    "its create route needs a ledger account first",
}

// An agent key is a person's tool, and never does more than they do: it holds only what was granted to it, only in
// the areas keys may be given, only while its person still holds the same grant, and only while they are a member.
func TestAgentKeysNeverDoMoreThanTheirPerson(t *testing.T) {
	m := startMatrix(t)
	exp := time.Now().Add(30 * 24 * time.Hour).UTC().Format(time.RFC3339)
	grant := func(area, action string) map[string]string { return map[string]string{"area": area, "action": action} }
	code, b := call(t, "POST", m.base+"/v1/groups/"+m.group+"/agent-credentials", m.tokens["keeper"], map[string]any{
		"name": "A tool", "expiresAt": exp,
		"grants": []map[string]string{grant("tasks", "view"), grant("recipes", "view"), grant("pantry", "view")},
	})
	if code != 201 && code != 200 {
		t.Fatalf("make a key: %d %s", code, b)
	}
	var made struct{ Secret string }
	_ = json.Unmarshal(b, &made)
	key := made.Secret
	if key == "" {
		t.Fatalf("no key came back: %s", b)
	}
	read := func(group, path string) int {
		c, _ := call(t, "GET", m.base+"/v1/groups/"+group+"/"+path, key, nil)
		return c
	}

	// It reads what it was given.
	for _, p := range []string{"tasks?tab=tasks", "recipes", "pantry"} {
		if c := read(m.group, p); c != 200 {
			t.Errorf("the key could not read %s: %d", p, c)
		}
	}
	// It reads nothing else: not the areas keys may hold but were not given, and not the ones keys can never hold.
	for _, p := range []string{"meals", "calendars", "stores", "agent-credentials", "health/medicines", "ledger/accounts", "safety/sos", "chat/conversations", "location/people", "vault", "members", "presets", "changes", "me/settings"} {
		if c := read(m.group, p); c == 200 {
			t.Errorf("the key read %s", p)
		}
	}
	for _, r := range gated {
		if r.path == "recipes" || r.path == "pantry" {
			continue
		}
		if c := read(m.group, r.path); c == 200 {
			t.Errorf("the key read %s without a grant", r.path)
		}
	}
	// It writes nothing: no grant it could hold makes things, changes people or makes more keys.
	for _, w := range []struct{ path string }{{"tasks"}, {"agent-credentials"}, {"boards"}, {"recipes"}, {"trips"}} {
		if c, _ := call(t, "POST", m.base+"/v1/groups/"+m.group+"/"+w.path, key, map[string]any{"title": "x", "name": "x", "changeId": "k1"}); c == 200 || c == 201 {
			t.Errorf("the key made something through %s: %d", w.path, c)
		}
	}
	// It does not cross into another group.
	if c := read(m.lake, "tasks?tab=tasks"); c == 200 {
		t.Error("the key read another group")
	}
	// A key cannot be made for more than its person holds: an adult without recipes cannot hand it out.
	m.override(t, "keeper", "recipes", "view", "deny")
	if c := read(m.group, "recipes"); c == 200 {
		t.Errorf("the key still read recipes after its person lost them: %d", c)
	}
	if c := read(m.group, "tasks?tab=tasks"); c != 200 {
		t.Errorf("the key lost tasks too: %d", c)
	}
	code, _ = call(t, "POST", m.base+"/v1/groups/"+m.group+"/agent-credentials", m.tokens["keeper"], map[string]any{
		"name": "More than me", "expiresAt": exp, "grants": []map[string]string{grant("recipes", "view")},
	})
	if code == 200 || code == 201 {
		t.Errorf("a key was made for an area its person no longer holds: %d", code)
	}
	// A friend, who cannot make keys at all, cannot either.
	if code, _ := call(t, "POST", m.base+"/v1/groups/"+m.group+"/agent-credentials", m.tokens["friend"], map[string]any{
		"name": "From a friend", "expiresAt": exp, "grants": []map[string]string{grant("tasks", "view")},
	}); code == 200 || code == 201 {
		t.Errorf("a friend made a key: %d", code)
	}
	// When the person is suspended, the key stops with them.
	if code, b := call(t, "PUT", m.base+"/v1/groups/"+m.group+"/members/"+m.member["keeper"]+"/suspension", m.admin, map[string]any{"suspended": true, "confirmed": true}); code != 200 && code != 204 {
		t.Fatalf("suspend: %d %s", code, b)
	}
	if c := read(m.group, "tasks?tab=tasks"); c == 200 {
		t.Errorf("the key still worked after its person was suspended: %d", c)
	}
}

// A device that keeps its own copy, and catches up when it reconnects, is told nothing it could not read by asking.
// Taking a grant away stops the records of that area coming down the change feed, and search no longer finds them,
// even from a cursor taken before the change.
func TestTheChangeFeedAndSearchFollowARevokedGrant(t *testing.T) {
	m := startMatrix(t)
	const word = "Zzqrevoke"
	url := func(p string) string { return m.base + "/v1/groups/" + m.group + "/" + p }
	code, b := call(t, "POST", url("recipes"), m.tokens["admin"], map[string]any{"title": word + " stew", "servings": 2, "ingredients": []any{}, "steps": []string{"simmer"}, "shared": true})
	if code != 201 && code != 200 {
		t.Fatalf("recipe: %d %s", code, b)
	}
	// The family calendar made at setup is shared with everyone and is in the change feed, so it stands for any
	// record that the feed names: a person who loses calendar view must stop being told about it.
	var admin struct {
		Changes []struct{ Kind, RecordId string }
	}
	_, ab := call(t, "GET", url("changes?after=0&limit=200"), m.tokens["admin"], nil)
	_ = json.Unmarshal(ab, &admin)
	calendar := ""
	for _, c := range admin.Changes {
		if c.Kind == "calendar.shared" {
			calendar = c.RecordId
		}
	}
	if calendar == "" {
		t.Fatalf("no shared calendar in the feed: %s", ab)
	}
	feedHas := func(who string) bool {
		_, fb := call(t, "GET", url("changes?after=0&limit=200"), m.tokens[who], nil)
		return strings.Contains(string(fb), calendar)
	}
	found := func(who string) bool {
		_, sb := call(t, "GET", m.base+"/v1/search?q="+word, m.tokens[who], nil)
		return strings.Contains(string(sb), word)
	}
	if !feedHas("teenager") || !found("teenager") {
		t.Fatalf("the teenager cannot see the shared calendar in the feed (%v) or the shared recipe in search (%v), so this check proves nothing", feedHas("teenager"), found("teenager"))
	}
	m.override(t, "teenager", "calendar", "view", "deny")
	m.override(t, "teenager", "recipes", "view", "deny")
	if feedHas("teenager") {
		t.Error("after losing calendar view the teenager is still told about the shared calendar in the change feed")
	}
	if found("teenager") {
		t.Error("after losing recipes the teenager can still find the shared recipe through search")
	}
	if code, _ := call(t, "GET", url("recipes"), m.tokens["teenager"], nil); code != http.StatusForbidden {
		t.Errorf("recipes after the override: %d", code)
	}
	// Giving them back brings them back, so the check is about the grants and not about the records having gone.
	m.override(t, "teenager", "calendar", "view", "inherit")
	m.override(t, "teenager", "recipes", "view", "inherit")
	if !feedHas("teenager") || !found("teenager") {
		t.Errorf("after the overrides were lifted the teenager could not see them again: feed %v search %v", feedHas("teenager"), found("teenager"))
	}
	_ = fmt.Sprint
}
