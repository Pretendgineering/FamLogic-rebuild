package api

import (
	"context"
	"encoding/json"
	"errors"
	"io"
	"net/http"

	"github.com/pretendgineering/famlogic/server/internal/albums"
	"github.com/pretendgineering/famlogic/server/internal/blobs"
	"github.com/pretendgineering/famlogic/server/internal/chat"
	"github.com/pretendgineering/famlogic/server/internal/identity"
	"github.com/pretendgineering/famlogic/server/internal/records"
)

// ChatPictureService opens a picture the person sent in chat so they can put a copy in an album.
type ChatPictureService interface {
	OpenOwnPicture(ctx context.Context, a records.Actor, messageID, fileID string) (blobs.Blob, io.ReadCloser, error)
}

// chatAlbumRoutes lets the sender of a chat picture deliberately add a copy to an album (IDEA-066). The copy is a new
// file in the album, so removing it from the album leaves the message alone and the other way round. The picture was
// already cleaned of location and camera details when it was sent. Nothing is copied unless the sender asks.
func chatAlbumRoutes(mux *http.ServeMux, id Identity, gs Groups, cs ChatPictureService, files BlobService, as AlbumService) {
	resolve := groupActor(gs)
	fail := func(w http.ResponseWriter, err error) {
		switch {
		case errors.Is(err, chat.ErrNotFound), errors.Is(err, albums.ErrNotFound), errors.Is(err, records.ErrNotFound):
			writeError(w, http.StatusNotFound, "not found")
		case errors.Is(err, chat.ErrNotAllowed), errors.Is(err, albums.ErrNotAllowed), errors.Is(err, records.ErrNotAllowed):
			writeError(w, http.StatusForbidden, "you cannot do that here")
		case errors.Is(err, chat.ErrBad), errors.Is(err, albums.ErrBad), errors.Is(err, records.ErrBadInput), errors.Is(err, blobs.ErrBad), errors.Is(err, blobs.ErrType), errors.Is(err, blobs.ErrTooLarge), errors.Is(err, blobs.ErrTooManyOpen):
			writeError(w, http.StatusBadRequest, err.Error())
		default:
			writeError(w, http.StatusInternalServerError, "something went wrong")
		}
	}
	mux.HandleFunc("POST /v1/groups/{groupId}/chat/messages/{messageId}/attachments/{fileId}/album", authed(id, func(w http.ResponseWriter, r *http.Request, p identity.Principal) {
		a, ok := resolve(w, r, p, true)
		if !ok {
			return
		}
		var in AddChatPhotoToAlbumRequest
		if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 1<<16)).Decode(&in); err != nil {
			writeError(w, http.StatusBadRequest, "send valid JSON with the fields the contract names")
			return
		}
		if in.AlbumId == "" || in.ChangeId == "" {
			writeError(w, http.StatusBadRequest, "an album and a change id are required")
			return
		}
		b, rc, err := cs.OpenOwnPicture(r.Context(), a, r.PathValue("messageId"), r.PathValue("fileId"))
		if err != nil {
			fail(w, err)
			return
		}
		defer rc.Close()
		nb, err := files.Put(r.Context(), a, "album_photo", b.Name, rc)
		if err != nil {
			fail(w, err)
			return
		}
		pi := albums.PhotoInput{AlbumID: in.AlbumId, BlobID: nb.ID, ChangeID: in.ChangeId}
		if in.Caption != nil {
			pi.Caption = *in.Caption
		}
		ph, err := as.AddPhoto(r.Context(), a, pi)
		if err != nil {
			_ = files.Forget(r.Context(), a, nb.ID) // the copy was never added: let it go
			fail(w, err)
			return
		}
		writeJSON(w, http.StatusCreated, apiAlbumPhoto(ph))
	}))
}
