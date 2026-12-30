package api

import (
	"context"
	"encoding/json"
	"errors"
	"net/http"
	"time"

	"github.com/pretendgineering/famlogic/server/internal/displays"
	"github.com/pretendgineering/famlogic/server/internal/groups"
	"github.com/pretendgineering/famlogic/server/internal/identity"
	"github.com/pretendgineering/famlogic/server/internal/records"
)

// JoinCodeLifetime is how long a group join code on a screen can be scanned (Proposed).
const JoinCodeLifetime = 10 * time.Minute

// joinCodes is the screen side of a join code, kept by the display service.
type joinCodes interface {
	SetJoinCode(ctx context.Context, a records.Actor, displayID, invitationID, token string) (string, error)
	ClearJoinCode(ctx context.Context, a records.Actor, displayID string) (string, error)
	ScreenJoinCode(ctx context.Context, displayID string) (displays.JoinCode, bool, error)
}

// joinCodeRoutes lets a Group Admin show a group invitation as a QR code on one shared screen (spec 06B,
// IDEA-324). It is an ordinary invitation: short-lived, single use, and always waiting for a Group Admin's
// approval, with no way to turn that off and no way to start as a Group Admin. It cannot pair a device.
func joinCodeRoutes(mux *http.ServeMux, id Identity, gs Groups, pol Policy, ds joinCodes) {
	resolve := groupActor(gs)
	mux.HandleFunc("POST /v1/groups/{groupId}/displays/{displayId}/join-code", authed(id, func(w http.ResponseWriter, r *http.Request, p identity.Principal) {
		a, ok := resolve(w, r, p, true)
		if !ok {
			return
		}
		var in ShowJoinCodeRequest
		if r.ContentLength != 0 {
			if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 1<<16)).Decode(&in); err != nil {
				writeError(w, http.StatusBadRequest, "the request was not understood")
				return
			}
		}
		preset := "friend"
		if in.Preset != nil && *in.Preset != "" {
			preset = *in.Preset
		}
		if preset != "friend" {
			found := false
			if pol != nil {
				if list, err := pol.Presets(r.Context(), p.AccountID, a.GroupID); err == nil {
					for _, x := range list {
						found = found || x.ID == preset
					}
				}
			}
			if !found {
				writeError(w, http.StatusBadRequest, "this group has no such role")
				return
			}
		}
		inv, err := gs.InviteWith(r.Context(), p.AccountID, a.GroupID, groups.InviteOptions{Preset: preset, NeedsApproval: true, Lifetime: JoinCodeLifetime})
		if errors.Is(err, groups.ErrNotAllowed) {
			writeError(w, http.StatusForbidden, "only a Group Admin can show a join code")
			return
		}
		if err != nil {
			writeError(w, http.StatusInternalServerError, "something went wrong")
			return
		}
		prev, err := ds.SetJoinCode(r.Context(), a, r.PathValue("displayId"), inv.ID, inv.Token)
		if err != nil {
			_ = gs.RevokeInvitation(r.Context(), p.AccountID, inv.ID) // no screen, so no code
			if errors.Is(err, displays.ErrNotFound) {
				writeError(w, http.StatusNotFound, "no such display")
				return
			}
			writeError(w, http.StatusInternalServerError, "something went wrong")
			return
		}
		if prev != "" {
			_ = gs.RevokeInvitation(r.Context(), p.AccountID, prev) // a new code replaces the old one
		}
		writeJSON(w, http.StatusCreated, JoinCodeShown{ExpiresAt: inv.ExpiresAt})
	}))
	mux.HandleFunc("DELETE /v1/groups/{groupId}/displays/{displayId}/join-code", authed(id, func(w http.ResponseWriter, r *http.Request, p identity.Principal) {
		a, ok := resolve(w, r, p, true)
		if !ok {
			return
		}
		sum, err := gs.Switch(r.Context(), p.AccountID, a.GroupID)
		if err != nil || !sum.IsGroupAdmin {
			writeError(w, http.StatusForbidden, "only a Group Admin can take a join code down")
			return
		}
		invID, err := ds.ClearJoinCode(r.Context(), a, r.PathValue("displayId"))
		if errors.Is(err, displays.ErrNotFound) {
			writeError(w, http.StatusNotFound, "that screen is not showing a code")
			return
		}
		if err != nil {
			writeError(w, http.StatusInternalServerError, "something went wrong")
			return
		}
		_ = gs.RevokeInvitation(r.Context(), p.AccountID, invID)
		w.WriteHeader(http.StatusNoContent)
	}))
}
