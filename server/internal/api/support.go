package api

import (
	"context"
	"encoding/json"
	"net/http"

	"github.com/pretendgineering/famlogic/server/internal/identity"
)

// Support builds the "Report a problem" text. It sends nothing anywhere.
type Support interface {
	Report(ctx context.Context, accountID, deviceID, words string, includeServer bool) (string, error)
}

func supportRoutes(mux *http.ServeMux, id Identity, sp Support) {
	mux.HandleFunc("POST /v1/support/report", authed(id, func(w http.ResponseWriter, r *http.Request, p identity.Principal) {
		var in SupportReportRequest
		if r.ContentLength != 0 {
			if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, maxBody)).Decode(&in); err != nil {
				writeError(w, http.StatusBadRequest, "the request was not understood")
				return
			}
		}
		words := ""
		if in.Words != nil {
			words = *in.Words
		}
		// The server's own errors go in only for a Server Admin who has turned Server Admin Mode on, and that read
		// is on the audit record before it is made.
		include := false
		if e, ok, err := id.Elevated(r.Context(), p); err == nil && ok {
			if err := id.RecordElevatedUse(r.Context(), p, e.GroupID, "server.read", r.Pattern); err != nil {
				writeError(w, http.StatusInternalServerError, "that could not be recorded in the audit log, so it was not done")
				return
			}
			include = true
		}
		text, err := sp.Report(r.Context(), p.AccountID, p.DeviceID, words, include)
		if err != nil {
			writeError(w, http.StatusInternalServerError, "something went wrong")
			return
		}
		writeJSON(w, http.StatusOK, SupportReport{Text: text})
	}))
}
