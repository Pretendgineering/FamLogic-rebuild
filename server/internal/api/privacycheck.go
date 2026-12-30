package api

import (
	"context"
	"net/http"

	"github.com/pretendgineering/famlogic/server/internal/identity"
	"github.com/pretendgineering/famlogic/server/internal/privacycheck"
	"github.com/pretendgineering/famlogic/server/internal/records"
)

// PrivacyCheckupService is the yearly privacy check-up as the routes use it.
type PrivacyCheckupService interface {
	Get(ctx context.Context, a records.Actor) (privacycheck.CheckUp, error)
	Done(ctx context.Context, a records.Actor) (privacycheck.CheckUp, error)
}

func apiCheckup(c privacycheck.CheckUp) PrivacyCheckup {
	out := PrivacyCheckup{LastDoneAt: c.LastDoneAt, Due: c.Due, Sections: make([]PrivacyCheckupSection, 0, len(c.Sections))}
	for _, s := range c.Sections {
		sec := PrivacyCheckupSection{Id: s.ID, Title: s.Title, Items: make([]PrivacyCheckupItem, 0, len(s.Items))}
		for _, it := range s.Items {
			x := PrivacyCheckupItem{Text: it.Text}
			if it.Where != "" {
				w := it.Where
				x.Where = &w
			}
			sec.Items = append(sec.Items, x)
		}
		out.Sections = append(out.Sections, sec)
	}
	return out
}

func privacyCheckupRoutes(mux *http.ServeMux, id Identity, gs Groups, cs PrivacyCheckupService) {
	resolve := groupActor(gs)
	one := func(write bool, f func(ctx context.Context, a records.Actor) (privacycheck.CheckUp, error)) http.HandlerFunc {
		return authed(id, func(w http.ResponseWriter, r *http.Request, p identity.Principal) {
			a, ok := resolve(w, r, p, write)
			if !ok {
				return
			}
			c, err := f(r.Context(), a)
			if err != nil {
				writeError(w, http.StatusInternalServerError, "something went wrong")
				return
			}
			writeJSON(w, http.StatusOK, apiCheckup(c))
		})
	}
	mux.HandleFunc("GET /v1/groups/{groupId}/privacy-checkup", one(false, cs.Get))
	mux.HandleFunc("POST /v1/groups/{groupId}/privacy-checkup/done", one(true, cs.Done))
}
