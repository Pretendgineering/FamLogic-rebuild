package api

import (
	"context"
	"encoding/json"
	"errors"
	"net/http"

	"github.com/pretendgineering/famlogic/server/internal/identity"
	"github.com/pretendgineering/famlogic/server/internal/records"
	"github.com/pretendgineering/famlogic/server/internal/wrapup"
)

// WrapUpService is the optional end-of-day wrap-up the routes use.
type WrapUpService interface {
	Get(ctx context.Context, a records.Actor) (wrapup.Pref, error)
	Set(ctx context.Context, a records.Actor, in wrapup.Pref) (wrapup.Pref, error)
	Today(ctx context.Context, a records.Actor) (wrapup.Summary, error)
}

func wrapUpRoutes(mux *http.ServeMux, id Identity, gs Groups, ws WrapUpService) {
	resolve := groupActor(gs)
	fail := func(w http.ResponseWriter, err error) {
		switch {
		case errors.Is(err, wrapup.ErrNotAllowed):
			writeError(w, http.StatusForbidden, "you cannot do that here")
		case errors.Is(err, wrapup.ErrBad):
			writeError(w, http.StatusBadRequest, err.Error())
		default:
			writeError(w, http.StatusInternalServerError, "something went wrong")
		}
	}
	route := func(pattern string, write bool, h func(w http.ResponseWriter, r *http.Request, a records.Actor)) {
		mux.HandleFunc(pattern, authed(id, func(w http.ResponseWriter, r *http.Request, p identity.Principal) {
			a, ok := resolve(w, r, p, write)
			if !ok {
				return
			}
			h(w, r, a)
		}))
	}
	base := "/v1/groups/{groupId}/wrapup"
	route("GET "+base, false, func(w http.ResponseWriter, r *http.Request, a records.Actor) {
		p, err := ws.Get(r.Context(), a)
		if err != nil {
			fail(w, err)
			return
		}
		writeJSON(w, http.StatusOK, WrapUpSetting{Enabled: p.Enabled, Hour: p.Hour})
	})
	route("PUT "+base, true, func(w http.ResponseWriter, r *http.Request, a records.Actor) {
		var in WrapUpSetting
		if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 1<<20)).Decode(&in); err != nil {
			writeError(w, http.StatusBadRequest, "send valid JSON with the fields the contract names")
			return
		}
		p, err := ws.Set(r.Context(), a, wrapup.Pref{Enabled: in.Enabled, Hour: in.Hour})
		if err != nil {
			fail(w, err)
			return
		}
		writeJSON(w, http.StatusOK, WrapUpSetting{Enabled: p.Enabled, Hour: p.Hour})
	})
	route("GET "+base+"/today", false, func(w http.ResponseWriter, r *http.Request, a records.Actor) {
		s, err := ws.Today(r.Context(), a)
		if err != nil {
			fail(w, err)
			return
		}
		out := WrapUpToday{Day: s.Day, Done: s.Done, StillDue: s.StillDue, Tomorrow: s.Tomorrow}
		if out.Tomorrow == nil {
			out.Tomorrow = []string{}
		}
		if s.MoreAfter > 0 {
			out.MoreAfter = &s.MoreAfter
		}
		writeJSON(w, http.StatusOK, out)
	})
}
