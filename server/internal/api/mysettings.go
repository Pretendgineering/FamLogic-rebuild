package api

import (
	"context"
	"encoding/json"
	"errors"
	"net/http"
	"time"

	"github.com/pretendgineering/famlogic/server/internal/groups"
	"github.com/pretendgineering/famlogic/server/internal/identity"
	"github.com/pretendgineering/famlogic/server/internal/settings"
)

// PersonalSettings is the settings service as the my-settings routes use it.
type PersonalSettings interface {
	Defs() []settings.Def
	Get(ctx context.Context, key, groupID, membershipID string) (settings.Resolved, error)
	Set(ctx context.Context, key, groupID, membershipID, byAccount string, value any) error
	Reset(ctx context.Context, key, membershipID string) error
	GroupDefault(ctx context.Context, key, groupID string) (any, bool, error)
	SetGroupDefault(ctx context.Context, key, groupID, byAccount string, value any) error
	ClearGroupDefault(ctx context.Context, key, groupID string) error
}

// fits checks the values the settings service cannot: a clock time, a time zone
// name and a mute end must be readable by the delivery code, or that person's
// notifications would fail. It returns a plain-words problem, or "" when fine.
func fits(key string, v any) string {
	str, _ := v.(string)
	switch key {
	case "notice.quiet.start", "notice.quiet.end":
		if _, err := time.Parse("15:04", str); err != nil {
			return "use a time like 22:00"
		}
	case "notice.timezone":
		if _, err := time.LoadLocation(str); err != nil || str == "" {
			return "that time zone is not known"
		}
	case "notice.mute_until":
		if _, err := time.Parse(time.RFC3339, str); err != nil {
			return "use a date and time like 2026-12-24T08:00:00Z"
		}
	}
	return ""
}

// mySettingsRoutes serves the settings that belong to the signed-in person in a
// group. The membership is always the caller's own, so nobody reads or changes
// anyone else's; a setting is listed only when the catalog says it is the
// person's own to read and change.
func mySettingsRoutes(mux *http.ServeMux, id Identity, gs Groups, ss PersonalSettings) {
	own := func(d settings.Def) bool {
		return d.Scope == "membership" && d.ReadableBy == "self" && d.ChangeableBy == "self"
	}
	view := func(ctx context.Context, d settings.Def, groupID, membershipID string) (MySetting, error) {
		r, err := ss.Get(ctx, d.Key, groupID, membershipID)
		if err != nil {
			return MySetting{}, err
		}
		out := MySetting{Key: d.Key, Label: d.Label, Type: MySettingType(d.Type), Value: r.Value, Source: MySettingSource(r.Source), Locked: r.Source == settings.FromLock}
		if len(d.Allowed) > 0 {
			a := d.Allowed
			out.Allowed = &a
		}
		return out, nil
	}
	// who finds the caller's membership in the group, or answers for them.
	who := func(w http.ResponseWriter, r *http.Request, p identity.Principal) (groups.Summary, bool) {
		sum, err := gs.Switch(r.Context(), p.AccountID, r.PathValue("groupId"))
		if errors.Is(err, groups.ErrNotFound) {
			writeError(w, http.StatusNotFound, "no such group")
			return sum, false
		}
		if err != nil {
			writeError(w, http.StatusInternalServerError, "something went wrong")
			return sum, false
		}
		if sum.Suspended || sum.DeletionState != "" {
			writeError(w, http.StatusForbidden, "you cannot use this group right now")
			return sum, false
		}
		return sum, true
	}
	find := func(w http.ResponseWriter, key string) (settings.Def, bool) {
		for _, d := range ss.Defs() {
			if d.Key == key && own(d) {
				return d, true
			}
		}
		writeError(w, http.StatusNotFound, "no such setting")
		return settings.Def{}, false
	}
	fail := func(w http.ResponseWriter, err error) {
		switch {
		case errors.Is(err, settings.ErrBadValue):
			writeError(w, http.StatusBadRequest, "that value is not allowed for this setting")
		case errors.Is(err, settings.ErrLocked):
			writeError(w, http.StatusConflict, "a Group Admin has locked this setting")
		case errors.Is(err, settings.ErrUnknown), errors.Is(err, settings.ErrScope):
			writeError(w, http.StatusNotFound, "no such setting")
		default:
			writeError(w, http.StatusInternalServerError, "something went wrong")
		}
	}
	base := "/v1/groups/{groupId}/me/settings"
	mux.HandleFunc("GET "+base, authed(id, func(w http.ResponseWriter, r *http.Request, p identity.Principal) {
		sum, ok := who(w, r, p)
		if !ok {
			return
		}
		out := []MySetting{}
		for _, d := range ss.Defs() {
			if !own(d) {
				continue
			}
			v, err := view(r.Context(), d, sum.GroupID, sum.MembershipID)
			if err != nil {
				fail(w, err)
				return
			}
			out = append(out, v)
		}
		writeJSON(w, http.StatusOK, MySettingList{Settings: out})
	}))
	mux.HandleFunc("PUT "+base+"/{key}", authed(id, func(w http.ResponseWriter, r *http.Request, p identity.Principal) {
		sum, ok := who(w, r, p)
		if !ok {
			return
		}
		if sum.Archived {
			writeError(w, http.StatusConflict, "this group is archived and read-only")
			return
		}
		d, ok := find(w, r.PathValue("key"))
		if !ok {
			return
		}
		var in SetMySettingRequest
		if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 1<<12)).Decode(&in); err != nil || in.Value == nil {
			writeError(w, http.StatusBadRequest, "send {\"value\": ...}")
			return
		}
		if why := fits(d.Key, in.Value); why != "" {
			writeError(w, http.StatusBadRequest, why)
			return
		}
		if err := ss.Set(r.Context(), d.Key, sum.GroupID, sum.MembershipID, p.AccountID, in.Value); err != nil {
			fail(w, err)
			return
		}
		v, err := view(r.Context(), d, sum.GroupID, sum.MembershipID)
		if err != nil {
			fail(w, err)
			return
		}
		writeJSON(w, http.StatusOK, v)
	}))
	mux.HandleFunc("DELETE "+base+"/{key}", authed(id, func(w http.ResponseWriter, r *http.Request, p identity.Principal) {
		sum, ok := who(w, r, p)
		if !ok {
			return
		}
		if sum.Archived {
			writeError(w, http.StatusConflict, "this group is archived and read-only")
			return
		}
		d, ok := find(w, r.PathValue("key"))
		if !ok {
			return
		}
		if err := ss.Reset(r.Context(), d.Key, sum.MembershipID); err != nil {
			fail(w, err)
			return
		}
		v, err := view(r.Context(), d, sum.GroupID, sum.MembershipID)
		if err != nil {
			fail(w, err)
			return
		}
		writeJSON(w, http.StatusOK, v)
	}))

	// A Group Admin's defaults for the whole group. A person's own choice and a lock still come first, so setting or
	// clearing a default never changes anything a person already chose.
	dbase := "/v1/groups/{groupId}/settings/defaults"
	admin := func(w http.ResponseWriter, r *http.Request, p identity.Principal) (groups.Summary, bool) {
		sum, ok := who(w, r, p)
		if !ok {
			return sum, false
		}
		if !sum.IsGroupAdmin {
			writeError(w, http.StatusForbidden, "only a Group Admin can set the group's defaults")
			return sum, false
		}
		return sum, true
	}
	defView := func(ctx context.Context, d settings.Def, groupID string) (GroupSettingDefault, error) {
		out := GroupSettingDefault{Key: d.Key, Label: d.Label, Type: GroupSettingDefaultType(d.Type), CatalogDefault: d.Default}
		if len(d.Allowed) > 0 {
			a := d.Allowed
			out.Allowed = &a
		}
		v, has, err := ss.GroupDefault(ctx, d.Key, groupID)
		if err != nil {
			return out, err
		}
		if has {
			out.Value = v
		}
		return out, nil
	}
	findDefault := func(w http.ResponseWriter, key string) (settings.Def, bool) {
		for _, d := range ss.Defs() {
			if d.Key == key && d.GroupDefault && own(d) {
				return d, true
			}
		}
		writeError(w, http.StatusNotFound, "no such setting")
		return settings.Def{}, false
	}
	mux.HandleFunc("GET "+dbase, authed(id, func(w http.ResponseWriter, r *http.Request, p identity.Principal) {
		sum, ok := admin(w, r, p)
		if !ok {
			return
		}
		out := []GroupSettingDefault{}
		for _, d := range ss.Defs() {
			if !d.GroupDefault || !own(d) {
				continue
			}
			v, err := defView(r.Context(), d, sum.GroupID)
			if err != nil {
				fail(w, err)
				return
			}
			out = append(out, v)
		}
		writeJSON(w, http.StatusOK, GroupSettingDefaultList{Settings: out})
	}))
	mux.HandleFunc("PUT "+dbase+"/{key}", authed(id, func(w http.ResponseWriter, r *http.Request, p identity.Principal) {
		sum, ok := admin(w, r, p)
		if !ok {
			return
		}
		if sum.Archived {
			writeError(w, http.StatusConflict, "this group is archived and read-only")
			return
		}
		d, ok := findDefault(w, r.PathValue("key"))
		if !ok {
			return
		}
		var in SetMySettingRequest
		if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 1<<12)).Decode(&in); err != nil || in.Value == nil {
			writeError(w, http.StatusBadRequest, "send {\"value\": ...}")
			return
		}
		if why := fits(d.Key, in.Value); why != "" {
			writeError(w, http.StatusBadRequest, why)
			return
		}
		if err := ss.SetGroupDefault(r.Context(), d.Key, sum.GroupID, p.AccountID, in.Value); err != nil {
			fail(w, err)
			return
		}
		v, err := defView(r.Context(), d, sum.GroupID)
		if err != nil {
			fail(w, err)
			return
		}
		writeJSON(w, http.StatusOK, v)
	}))
	mux.HandleFunc("DELETE "+dbase+"/{key}", authed(id, func(w http.ResponseWriter, r *http.Request, p identity.Principal) {
		sum, ok := admin(w, r, p)
		if !ok {
			return
		}
		if sum.Archived {
			writeError(w, http.StatusConflict, "this group is archived and read-only")
			return
		}
		d, ok := findDefault(w, r.PathValue("key"))
		if !ok {
			return
		}
		if err := ss.ClearGroupDefault(r.Context(), d.Key, sum.GroupID); err != nil {
			fail(w, err)
			return
		}
		v, err := defView(r.Context(), d, sum.GroupID)
		if err != nil {
			fail(w, err)
			return
		}
		writeJSON(w, http.StatusOK, v)
	}))
}
