package api

import (
	"bytes"
	"context"
	"encoding/json"
	"io"
	"net/http"
	"net/http/httptest"
	"path/filepath"
	"strings"
	"testing"
	"time"

	"github.com/pretendgineering/famlogic/server/internal/albums"
	"github.com/pretendgineering/famlogic/server/internal/blobs"
	"github.com/pretendgineering/famlogic/server/internal/chat"
	"github.com/pretendgineering/famlogic/server/internal/groups"
	"github.com/pretendgineering/famlogic/server/internal/identity"
	"github.com/pretendgineering/famlogic/server/internal/migrate"
	"github.com/pretendgineering/famlogic/server/internal/records"
	"github.com/pretendgineering/famlogic/server/internal/testdb"
)

// fakeChatPictures answers as the chat service does: only the sender (Jules) may copy, and only a picture.
type fakeChatPictures struct{ sender records.Actor }

func (f fakeChatPictures) OpenOwnPicture(_ context.Context, a records.Actor, messageID, fileID string) (blobs.Blob, io.ReadCloser, error) {
	switch {
	case messageID != "msg_1" || fileID != "blob_pic":
		return blobs.Blob{}, nil, chat.ErrNotFound
	case a.AccountID != f.sender.AccountID:
		return blobs.Blob{}, nil, chat.ErrNotAllowed
	}
	return blobs.Blob{ID: fileID, ContentType: "image/jpeg", Name: "lake.jpg"}, io.NopCloser(strings.NewReader("JPEGBYTES")), nil
}

type fakeCopies struct {
	put    []string
	body   string
	forget []string
}

func (f *fakeCopies) Put(_ context.Context, _ records.Actor, purpose, name string, src io.Reader) (blobs.Blob, error) {
	b, _ := io.ReadAll(src)
	f.put = append(f.put, purpose+" "+name)
	f.body = string(b)
	return blobs.Blob{ID: "blob_copy", Purpose: purpose}, nil
}
func (f *fakeCopies) Open(context.Context, records.Actor, string) (blobs.Blob, io.ReadCloser, error) {
	return blobs.Blob{}, nil, blobs.ErrNotFound
}
func (f *fakeCopies) Forget(_ context.Context, _ records.Actor, id string) error {
	f.forget = append(f.forget, id)
	return nil
}

type fakeAddAlbum struct {
	AlbumService
	got albums.PhotoInput
	err error
}

func (f *fakeAddAlbum) AddPhoto(_ context.Context, _ records.Actor, in albums.PhotoInput) (albums.Photo, error) {
	f.got = in
	if f.err != nil {
		return albums.Photo{}, f.err
	}
	return albums.Photo{ID: "ph_1", AlbumID: in.AlbumID, Caption: in.Caption}, nil
}

func TestOnlyTheSenderOfAChatPictureCopiesItToAnAlbumAndOnlyOnPurpose(t *testing.T) {
	dir := t.TempDir()
	db, err := testdb.Open(filepath.Join(dir, "f.db"))
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { db.Close() })
	ms, _ := migrate.Embedded()
	if _, err := migrate.Up(db, ms, dir, time.Now); err != nil {
		t.Fatal(err)
	}
	svc, _ := identity.NewService(db, identity.Params{Memory: 8, Time: 1, Threads: 1}, nil)
	gs := groups.NewService(db, nil)
	ctx := context.Background()
	boot, err := svc.Bootstrap(ctx, identity.BootstrapInput{Username: "Jules", Password: pw, GroupName: "Cedar", DeviceName: "Laptop", DeviceKind: "web"})
	if err != nil {
		t.Fatal(err)
	}
	svc.CreateAccount(ctx, "Casey", pw)
	cs, _ := svc.Login(ctx, "Casey", pw, "Phone", "phone")
	inv, _ := gs.Invite(ctx, boot.Account.ID, boot.Group.ID)
	if _, err := gs.Accept(ctx, cs.AccountID, inv.Token, "Casey"); err != nil {
		t.Fatal(err)
	}
	copies := &fakeCopies{}
	add := &fakeAddAlbum{}
	mux := http.NewServeMux()
	chatAlbumRoutes(mux, svc, gs, fakeChatPictures{sender: records.Actor{AccountID: boot.Account.ID}}, copies, add)
	post := func(token, msg, file, body string) *httptest.ResponseRecorder {
		r := httptest.NewRequest("POST", "/v1/groups/"+boot.Group.ID+"/chat/messages/"+msg+"/attachments/"+file+"/album", bytes.NewBufferString(body))
		r.Header.Set("Authorization", "Bearer "+token)
		rec := httptest.NewRecorder()
		mux.ServeHTTP(rec, r)
		return rec
	}
	ok := `{"albumId":"al_1","changeId":"c1","caption":"At the lake"}`
	if rec := post("", "msg_1", "blob_pic", ok); rec.Code != 401 {
		t.Fatalf("signed out: %d", rec.Code)
	}
	if rec := post(cs.Token, "msg_1", "blob_pic", ok); rec.Code != 403 || len(copies.put) != 0 {
		t.Fatalf("someone who did not send it may not copy it, and nothing is stored: %d %v", rec.Code, copies.put)
	}
	if rec := post(boot.Session.Token, "msg_9", "blob_pic", ok); rec.Code != 404 {
		t.Fatalf("no such message: %d", rec.Code)
	}
	if rec := post(boot.Session.Token, "msg_1", "blob_pic", `{"changeId":"c1"}`); rec.Code != 400 || len(copies.put) != 0 {
		t.Fatalf("an album is required: %d", rec.Code)
	}
	copies.put = nil
	rec := post(boot.Session.Token, "msg_1", "blob_pic", ok)
	if rec.Code != 201 {
		t.Fatalf("the sender copies: %d %s", rec.Code, rec.Body.String())
	}
	var p AlbumPhoto
	json.Unmarshal(rec.Body.Bytes(), &p)
	if len(copies.put) != 1 || copies.put[0] != "album_photo lake.jpg" || copies.body != "JPEGBYTES" {
		t.Fatalf("a new file for the album, from the same bytes: %v %q", copies.put, copies.body)
	}
	if add.got.AlbumID != "al_1" || add.got.BlobID != "blob_copy" || add.got.Caption != "At the lake" || add.got.ChangeID != "c1" || p.Id != "ph_1" {
		t.Fatalf("%+v %+v", add.got, p)
	}
	// An album that refuses lets the copy go, and nothing is left behind.
	add.err = albums.ErrNotAllowed
	copies.forget = nil
	if rec := post(boot.Session.Token, "msg_1", "blob_pic", ok); rec.Code != 403 || len(copies.forget) != 1 || copies.forget[0] != "blob_copy" {
		t.Fatalf("a refused album: %d %v", rec.Code, copies.forget)
	}
}
