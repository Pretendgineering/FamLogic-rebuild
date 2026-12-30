package feed

import (
	"bytes"
	"context"
	"errors"
	"image"
	"image/png"
	"io"
	"testing"
	"time"

	"github.com/pretendgineering/famlogic/server/internal/blobs"
	"github.com/pretendgineering/famlogic/server/internal/records"
)

func tinyPNG(t *testing.T) []byte {
	t.Helper()
	var out bytes.Buffer
	if err := png.Encode(&out, image.NewRGBA(image.Rect(0, 0, 4, 4))); err != nil {
		t.Fatal(err)
	}
	return out.Bytes()
}

func (f *fx) upload(t *testing.T, a records.Actor, purpose string, data []byte) blobs.Blob {
	t.Helper()
	b, err := f.blobs.Put(context.Background(), a, purpose, "tree.png", bytes.NewReader(data))
	if err != nil {
		t.Fatal(err)
	}
	return b
}

func TestAPostCarriesPicturesThatOnlyItsReadersCanOpen(t *testing.T) {
	f, ctx := newFx(t)
	b := f.upload(t, f.robin, blobs.PurposeFeedPhoto, tinyPNG(t))
	p, err := f.c.CreatePost(ctx, f.robin, PostInput{Text: "", ChangeID: "c1", PhotoIDs: []string{b.ID}})
	if err != nil {
		t.Fatalf("a post of only a picture: %v", err)
	}
	if len(p.Photos) != 1 || p.Photos[0].ID != b.ID || p.Photos[0].ContentType != "image/png" {
		t.Fatalf("%+v", p.Photos)
	}
	list, _ := f.c.Posts(ctx, f.jules, time.Time{}, 10)
	if len(list) != 1 || len(list[0].Photos) != 1 {
		t.Fatalf("%+v", list)
	}
	_, rc, err := f.c.OpenPhoto(ctx, f.jules, p.ID, b.ID)
	if err != nil {
		t.Fatalf("a reader opens it: %v", err)
	}
	got, _ := io.ReadAll(rc)
	rc.Close()
	if len(got) == 0 {
		t.Fatal("empty file")
	}
	// A file id that is not on this post is not found, even if it exists.
	other := f.upload(t, f.robin, blobs.PurposeFeedPhoto, tinyPNG(t))
	if _, _, err := f.c.OpenPhoto(ctx, f.jules, p.ID, other.ID); !errors.Is(err, ErrNotFound) {
		t.Fatalf("%v", err)
	}
	// Someone outside the group learns nothing.
	if _, _, err := f.c.OpenPhoto(ctx, records.Actor{AccountID: "acc_nobody", GroupID: f.group}, p.ID, b.ID); !errors.Is(err, ErrNotFound) {
		t.Fatalf("%v", err)
	}
	// Removing the post makes the picture unreachable at once.
	if err := f.c.DeletePost(ctx, f.robin, p.ID); err != nil {
		t.Fatal(err)
	}
	if _, _, err := f.c.OpenPhoto(ctx, f.jules, p.ID, b.ID); !errors.Is(err, ErrNotFound) {
		t.Fatalf("%v", err)
	}
}

func TestPicturesAreCheckedBeforeAnythingIsPosted(t *testing.T) {
	f, ctx := newFx(t)
	mine := f.upload(t, f.robin, blobs.PurposeFeedPhoto, tinyPNG(t))
	theirs := f.upload(t, f.jules, blobs.PurposeFeedPhoto, tinyPNG(t))
	chat := f.upload(t, f.robin, blobs.PurposeChat, tinyPNG(t))
	var six []string
	for i := 0; i < MaxPhotos+1; i++ {
		six = append(six, f.upload(t, f.robin, blobs.PurposeFeedPhoto, tinyPNG(t)).ID)
	}
	for name, in := range map[string]PostInput{
		"someone else's picture": {Text: "hi", ChangeID: "a", PhotoIDs: []string{theirs.ID}},
		"a file for another use": {Text: "hi", ChangeID: "b", PhotoIDs: []string{chat.ID}},
		"too many":               {Text: "hi", ChangeID: "c", PhotoIDs: six},
		"the same one twice":     {Text: "hi", ChangeID: "d", PhotoIDs: []string{mine.ID, mine.ID}},
		"no words, no picture":   {Text: " ", ChangeID: "e"},
		"a missing file":         {Text: "hi", ChangeID: "f", PhotoIDs: []string{"blob_nope"}},
	} {
		if _, err := f.c.CreatePost(ctx, f.robin, in); !errors.Is(err, ErrBad) {
			t.Errorf("%s: %v", name, err)
		}
	}
	list, _ := f.c.Posts(ctx, f.robin, time.Time{}, 10)
	if len(list) != 0 {
		t.Fatalf("a refused post left something behind: %+v", list)
	}
	// The picture that was valid is still waiting, not used up.
	if _, err := f.c.CreatePost(ctx, f.robin, PostInput{Text: "ok", ChangeID: "g", PhotoIDs: []string{mine.ID}}); err != nil {
		t.Fatal(err)
	}
}

func TestAPictureCannotBeUsedOnTwoPosts(t *testing.T) {
	f, ctx := newFx(t)
	b := f.upload(t, f.robin, blobs.PurposeFeedPhoto, tinyPNG(t))
	if _, err := f.c.CreatePost(ctx, f.robin, PostInput{Text: "one", ChangeID: "a", PhotoIDs: []string{b.ID}}); err != nil {
		t.Fatal(err)
	}
	if _, err := f.c.CreatePost(ctx, f.robin, PostInput{Text: "two", ChangeID: "b", PhotoIDs: []string{b.ID}}); !errors.Is(err, ErrBad) {
		t.Fatalf("%v", err)
	}
}

func TestASharedScreenIsNeverToldOfPictures(t *testing.T) {
	f, ctx := newFx(t)
	b := f.upload(t, f.robin, blobs.PurposeFeedPhoto, tinyPNG(t))
	if _, err := f.c.CreatePost(ctx, f.robin, PostInput{Text: "look", ChangeID: "a", PhotoIDs: []string{b.ID}}); err != nil {
		t.Fatal(err)
	}
	posts, err := f.c.ScreenPosts(ctx, f.group)
	if err != nil || len(posts) != 1 || len(posts[0].Photos) != 0 {
		t.Fatalf("%v %+v", err, posts)
	}
}
