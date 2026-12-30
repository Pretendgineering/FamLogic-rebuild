package api

import (
	"bytes"
	"encoding/json"
	"image"
	"image/png"
	"path/filepath"
	"strings"
	"testing"
	"time"

	"github.com/pretendgineering/famlogic/server/internal/blobs"
	"github.com/pretendgineering/famlogic/server/internal/board"
	"github.com/pretendgineering/famlogic/server/internal/feed"
	"github.com/pretendgineering/famlogic/server/internal/groups"
)

func TestFeedPostsAPI(t *testing.T) {
	fx := newCalFx(t)
	h := Handler(Deps{Version: "v", Identity: fx.ids, Groups: groups.NewService(fx.cal.DB, time.Now), Feed: &feed.Service{Records: fx.cal.Records}})
	g := fx.g
	// Not signed in.
	if rec := do(h, "GET", g+"/feed/posts", "", nil); rec.Code != 401 {
		t.Fatalf("%d", rec.Code)
	}
	var p FeedPost
	rec := do(h, "POST", g+"/feed/posts", fx.rt.Token, map[string]any{"text": "Pizza on Friday", "changeId": "p1"})
	_ = json.Unmarshal(rec.Body.Bytes(), &p)
	if rec.Code != 201 || p.Text != "Pizza on Friday" || p.Id == "" {
		t.Fatalf("%d %s", rec.Code, rec.Body)
	}
	// A younger child reads but cannot post or remove.
	var list FeedPostList
	rec = do(h, "GET", g+"/feed/posts", fx.ct.Token, nil)
	_ = json.Unmarshal(rec.Body.Bytes(), &list)
	if rec.Code != 200 || len(list.Posts) != 1 {
		t.Fatalf("%d %s", rec.Code, rec.Body)
	}
	if rec := do(h, "POST", g+"/feed/posts", fx.ct.Token, map[string]any{"text": "hi", "changeId": "p2"}); rec.Code != 403 {
		t.Fatalf("a child posted: %d", rec.Code)
	}
	if rec := do(h, "DELETE", g+"/feed/posts/"+p.Id, fx.ct.Token, nil); rec.Code == 204 {
		t.Fatal("a child removed a post")
	}
	if rec := do(h, "POST", g+"/feed/posts", fx.rt.Token, map[string]any{"text": " ", "changeId": "p3"}); rec.Code != 400 {
		t.Fatalf("%d", rec.Code)
	}
	if rec := do(h, "GET", g+"/feed/posts?before=yesterday", fx.rt.Token, nil); rec.Code != 400 {
		t.Fatalf("%d", rec.Code)
	}
	if rec := do(h, "DELETE", g+"/feed/posts/"+p.Id, fx.rt.Token, nil); rec.Code != 204 {
		t.Fatalf("%d", rec.Code)
	}
	rec = do(h, "GET", g+"/feed/posts", fx.ct.Token, nil)
	_ = json.Unmarshal(rec.Body.Bytes(), &list)
	if len(list.Posts) != 0 {
		t.Fatalf("%s", rec.Body)
	}
}

func TestFeedActivityAPI(t *testing.T) {
	fx := newCalFx(t)
	h := Handler(Deps{Version: "v", Identity: fx.ids, Groups: groups.NewService(fx.cal.DB, time.Now),
		Feed: &feed.Service{Records: fx.cal.Records}, Board: &board.Service{Records: fx.cal.Records}})
	g := fx.g
	if rec := do(h, "GET", g+"/feed/activity", "", nil); rec.Code != 401 {
		t.Fatalf("%d", rec.Code)
	}
	var b Board
	rec := do(h, "POST", g+"/boards", fx.rt.Token, map[string]any{"name": "Kitchen", "audience": map[string]any{"kind": "everyone"}, "changeId": "b1"})
	_ = json.Unmarshal(rec.Body.Bytes(), &b)
	do(h, "POST", g+"/boards/"+b.Id+"/notices", fx.rt.Token, map[string]any{"title": "Bins out", "text": "Thursday night", "priority": "normal", "changeId": "n1"})
	// A private board's notice is nobody else's activity.
	var mine Board
	rec = do(h, "POST", g+"/boards", fx.rt.Token, map[string]any{"name": "Mine", "changeId": "b2"})
	_ = json.Unmarshal(rec.Body.Bytes(), &mine)
	do(h, "POST", g+"/boards/"+mine.Id+"/notices", fx.rt.Token, map[string]any{"title": "Surprise", "text": "x", "priority": "normal", "changeId": "n2"})

	var list FeedActivityList
	rec = do(h, "GET", g+"/feed/activity", fx.ct.Token, nil)
	_ = json.Unmarshal(rec.Body.Bytes(), &list)
	if rec.Code != 200 || len(list.Items) != 1 || list.Items[0].Title != "Bins out" || list.Items[0].Kind != FeedActivityKindNotice || list.Next != nil {
		t.Fatalf("%d %s", rec.Code, rec.Body)
	}
	rec = do(h, "GET", g+"/feed/activity", fx.rt.Token, nil)
	_ = json.Unmarshal(rec.Body.Bytes(), &list)
	if len(list.Items) != 2 {
		t.Fatalf("%s", rec.Body)
	}
	if rec := do(h, "GET", g+"/feed/activity?before=soon", fx.rt.Token, nil); rec.Code != 400 {
		t.Fatalf("%d", rec.Code)
	}
}

func TestFeedCommentsAndReactionsAPI(t *testing.T) {
	fx := newCalFx(t)
	h := Handler(Deps{Version: "v", Identity: fx.ids, Groups: groups.NewService(fx.cal.DB, time.Now), Feed: &feed.Service{Records: fx.cal.Records}})
	g := fx.g
	var p FeedPost
	rec := do(h, "POST", g+"/feed/posts", fx.rt.Token, map[string]any{"text": "Pizza on Friday", "changeId": "p1"})
	_ = json.Unmarshal(rec.Body.Bytes(), &p)
	base := g + "/feed/posts/" + p.Id
	if rec := do(h, "POST", base+"/comments", "", map[string]any{"text": "me too", "changeId": "c0"}); rec.Code != 401 {
		t.Fatalf("%d", rec.Code)
	}
	var c FeedComment
	rec = do(h, "POST", base+"/comments", fx.jt.Token, map[string]any{"text": "Count me in", "changeId": "c1"})
	_ = json.Unmarshal(rec.Body.Bytes(), &c)
	if rec.Code != 201 || c.Text != "Count me in" || !c.CanRemove {
		t.Fatalf("%d %s", rec.Code, rec.Body)
	}
	// A younger child reads comments but cannot add, react or remove.
	var cl FeedCommentList
	rec = do(h, "GET", base+"/comments", fx.ct.Token, nil)
	_ = json.Unmarshal(rec.Body.Bytes(), &cl)
	if rec.Code != 200 || len(cl.Comments) != 1 || cl.Comments[0].CanRemove {
		t.Fatalf("%d %s", rec.Code, rec.Body)
	}
	if rec := do(h, "POST", base+"/comments", fx.ct.Token, map[string]any{"text": "hi", "changeId": "c2"}); rec.Code != 403 {
		t.Fatalf("%d", rec.Code)
	}
	if rec := do(h, "PUT", base+"/reactions/like", fx.ct.Token, nil); rec.Code != 403 {
		t.Fatalf("%d", rec.Code)
	}
	if rec := do(h, "DELETE", g+"/feed/comments/"+c.Id, fx.ct.Token, nil); rec.Code != 403 {
		t.Fatalf("%d", rec.Code)
	}
	if rec := do(h, "PUT", base+"/reactions/shrug", fx.jt.Token, nil); rec.Code != 400 {
		t.Fatalf("%d", rec.Code)
	}
	if rec := do(h, "PUT", base+"/reactions/like", fx.jt.Token, nil); rec.Code != 204 {
		t.Fatalf("%d", rec.Code)
	}
	if rec := do(h, "PUT", base+"/reactions/like", fx.jt.Token, nil); rec.Code != 204 {
		t.Fatalf("%d", rec.Code)
	}
	var list FeedPostList
	rec = do(h, "GET", g+"/feed/posts", fx.jt.Token, nil)
	_ = json.Unmarshal(rec.Body.Bytes(), &list)
	if len(list.Posts) != 1 || list.Posts[0].Comments != 1 || len(list.Posts[0].Reactions) != 1 || list.Posts[0].Reactions[0].Count != 1 || !list.Posts[0].Reactions[0].Mine {
		t.Fatalf("%s", rec.Body)
	}
	if rec := do(h, "DELETE", base+"/reactions/like", fx.jt.Token, nil); rec.Code != 204 {
		t.Fatalf("%d", rec.Code)
	}
	if rec := do(h, "DELETE", g+"/feed/comments/"+c.Id, fx.jt.Token, nil); rec.Code != 204 {
		t.Fatalf("%d", rec.Code)
	}
	if rec := do(h, "GET", g+"/feed/posts/nope/comments", fx.jt.Token, nil); rec.Code != 404 {
		t.Fatalf("%d", rec.Code)
	}
}

func TestFeedMemoriesAPI(t *testing.T) {
	fx := newCalFx(t)
	h := Handler(Deps{Version: "v", Identity: fx.ids, Groups: groups.NewService(fx.cal.DB, time.Now), Feed: &feed.Service{Records: fx.cal.Records, DB: fx.cal.DB}})
	g := fx.g + "/feed/memories"
	if rec := do(h, "GET", g+"?date=2026-12-23", "", nil); rec.Code != 401 {
		t.Fatalf("%d", rec.Code)
	}
	if rec := do(h, "GET", g, fx.ct.Token, nil); rec.Code != 400 {
		t.Fatalf("a missing date: %d", rec.Code)
	}
	var m FeedMemories
	rec := do(h, "GET", g+"?date=2026-12-23&zone=UTC", fx.ct.Token, nil)
	if rec.Code != 200 || json.Unmarshal(rec.Body.Bytes(), &m) != nil || !m.Enabled || m.Posts == nil || len(m.Posts) != 0 {
		t.Fatalf("%d %s", rec.Code, rec.Body)
	}
	var set FeedMemorySettings
	rec = do(h, "GET", g+"/settings", fx.ct.Token, nil)
	if rec.Code != 200 || json.Unmarshal(rec.Body.Bytes(), &set) != nil || !set.Enabled || set.HiddenPosts == nil {
		t.Fatalf("%d %s", rec.Code, rec.Body)
	}
	rec = do(h, "PUT", g+"/settings", fx.ct.Token, map[string]any{"enabled": false, "hiddenPosts": []string{"p1"}, "hiddenPeople": []string{}, "hiddenDates": []string{"12-25"}})
	if rec.Code != 200 || json.Unmarshal(rec.Body.Bytes(), &set) != nil || set.Enabled || len(set.HiddenDates) != 1 {
		t.Fatalf("%d %s", rec.Code, rec.Body)
	}
	if rec := do(h, "PUT", g+"/settings", fx.ct.Token, map[string]any{"enabled": true, "hiddenPosts": []string{}, "hiddenPeople": []string{}, "hiddenDates": []string{"99-99"}}); rec.Code != 400 {
		t.Fatalf("a bad day: %d", rec.Code)
	}
	// Someone else's choices are their own.
	if rec := do(h, "GET", g+"/settings", fx.jt.Token, nil); rec.Code != 200 || !strings.Contains(rec.Body.String(), `"enabled":true`) {
		t.Fatalf("%d %s", rec.Code, rec.Body)
	}
}

func TestFeedSettingsKindDaysAPI(t *testing.T) {
	fx := newCalFx(t)
	h := Handler(Deps{Version: "v", Identity: fx.ids, Groups: groups.NewService(fx.cal.DB, time.Now), Feed: &feed.Service{Records: fx.cal.Records, DB: fx.cal.DB}})
	g := fx.g
	var s FeedSettings
	rec := do(h, "GET", g+"/feed/settings", fx.ct.Token, nil)
	_ = json.Unmarshal(rec.Body.Bytes(), &s)
	if rec.Code != 200 || s.ActivityDays != 90 || s.KindDays != nil {
		t.Fatalf("%d %s", rec.Code, rec.Body)
	}
	// An older client that sends only the window leaves the kinds alone; an unknown kind is refused.
	if rec := do(h, "PUT", g+"/feed/settings", fx.jt.Token, map[string]any{"activityDays": 30, "kindDays": map[string]any{"chore": 7}}); rec.Code != 400 {
		t.Fatalf("%d %s", rec.Code, rec.Body)
	}
	rec = do(h, "PUT", g+"/feed/settings", fx.jt.Token, map[string]any{"activityDays": 30, "kindDays": map[string]any{"notice": 7}})
	s = FeedSettings{}
	_ = json.Unmarshal(rec.Body.Bytes(), &s)
	if rec.Code != 200 || s.ActivityDays != 30 || s.KindDays == nil || (*s.KindDays)["notice"] != 7 {
		t.Fatalf("%d %s", rec.Code, rec.Body)
	}
	rec = do(h, "PUT", g+"/feed/settings", fx.jt.Token, map[string]any{"activityDays": 90})
	s = FeedSettings{}
	_ = json.Unmarshal(rec.Body.Bytes(), &s)
	if rec.Code != 200 || s.ActivityDays != 90 || s.KindDays == nil || (*s.KindDays)["notice"] != 7 {
		t.Fatalf("the kinds changed when not sent: %d %s", rec.Code, rec.Body)
	}
	if rec := do(h, "PUT", g+"/feed/settings", fx.rt.Token, map[string]any{"activityDays": 7, "kindDays": map[string]any{}}); rec.Code != 403 {
		t.Fatalf("a non-admin changed it: %d", rec.Code)
	}
}

func TestFeedPhotosAPI(t *testing.T) {
	fx := newCalFx(t)
	bs := &blobs.Service{DB: fx.cal.DB, Dir: filepath.Join(t.TempDir(), "blobs"), Seal: fx.cal.Records.Seal, Records: fx.cal.Records}
	h := Handler(Deps{Version: "v", Identity: fx.ids, Groups: groups.NewService(fx.cal.DB, time.Now), Blobs: bs,
		Feed: &feed.Service{Records: fx.cal.Records, Files: bs}})
	g := fx.g
	var img bytes.Buffer
	_ = png.Encode(&img, image.NewRGBA(image.Rect(0, 0, 4, 4)))
	up := upload(h, fx.rt.Token, strings.TrimPrefix(g, "/v1/groups/"), "purpose=feed_photo&name=lake.png", img.Bytes())
	var b struct{ Id string }
	_ = json.Unmarshal(up.Body.Bytes(), &b)
	if up.Code != 201 || b.Id == "" {
		t.Fatalf("%d %s", up.Code, up.Body)
	}
	var p FeedPost
	rec := do(h, "POST", g+"/feed/posts", fx.rt.Token, map[string]any{"text": "", "changeId": "p1", "photoIds": []string{b.Id}})
	_ = json.Unmarshal(rec.Body.Bytes(), &p)
	if rec.Code != 201 || p.Photos == nil || len(*p.Photos) != 1 || (*p.Photos)[0].Id != b.Id {
		t.Fatalf("%d %s", rec.Code, rec.Body)
	}
	// A younger child can read the post and open the picture; the bytes are served as a picture, not a download page.
	get := do(h, "GET", g+"/feed/posts/"+p.Id+"/photos/"+b.Id, fx.ct.Token, nil)
	if get.Code != 200 || get.Header().Get("Content-Type") != "image/png" || get.Header().Get("X-Content-Type-Options") != "nosniff" || get.Header().Get("Cache-Control") != "private, no-store" {
		t.Fatalf("%d %v", get.Code, get.Header())
	}
	if rec := do(h, "GET", g+"/feed/posts/"+p.Id+"/photos/"+b.Id, "", nil); rec.Code != 401 {
		t.Fatalf("%d", rec.Code)
	}
	if rec := do(h, "GET", g+"/feed/posts/"+p.Id+"/photos/blob_nope", fx.ct.Token, nil); rec.Code != 404 {
		t.Fatalf("%d", rec.Code)
	}
	// Nothing in the words and no pictures is still refused.
	if rec := do(h, "POST", g+"/feed/posts", fx.rt.Token, map[string]any{"text": "", "changeId": "p2"}); rec.Code != 400 {
		t.Fatalf("%d", rec.Code)
	}
}

func TestFeedScheduledPostAPI(t *testing.T) {
	fx := newCalFx(t)
	h := Handler(Deps{Version: "v", Identity: fx.ids, Groups: groups.NewService(fx.cal.DB, time.Now), Feed: &feed.Service{Records: fx.cal.Records}})
	g := fx.g
	at := time.Now().Add(48 * time.Hour).UTC().Format(time.RFC3339)
	var p FeedPost
	rec := do(h, "POST", g+"/feed/posts", fx.rt.Token, map[string]any{"text": "Surprise", "changeId": "s1", "publishAt": at})
	_ = json.Unmarshal(rec.Body.Bytes(), &p)
	if rec.Code != 201 || p.Scheduled == nil || !*p.Scheduled || p.PublishAt == nil {
		t.Fatalf("%d %s", rec.Code, rec.Body)
	}
	var list FeedPostList
	_ = json.Unmarshal(do(h, "GET", g+"/feed/posts", fx.rt.Token, nil).Body.Bytes(), &list)
	if len(list.Posts) != 1 || list.Posts[0].Scheduled == nil || !*list.Posts[0].Scheduled {
		t.Fatalf("the author did not see it as scheduled: %+v", list)
	}
	list = FeedPostList{}
	_ = json.Unmarshal(do(h, "GET", g+"/feed/posts", fx.ct.Token, nil).Body.Bytes(), &list)
	if len(list.Posts) != 0 {
		t.Fatalf("someone else saw it: %+v", list)
	}
	if rec := do(h, "POST", g+"/feed/posts", fx.rt.Token, map[string]any{"text": "x", "changeId": "s2", "publishAt": "2001-01-01T00:00:00Z"}); rec.Code != 400 {
		t.Fatalf("a past time: %d", rec.Code)
	}
}

// Post retention is Keep until a Group Admin chooses; the choice shows a date a week ahead; others cannot change it.
func TestFeedPostRetentionAPI(t *testing.T) {
	fx := newCalFx(t)
	h := Handler(Deps{Version: "v", Identity: fx.ids, Groups: groups.NewService(fx.cal.DB, time.Now), Feed: &feed.Service{Records: fx.cal.Records, DB: fx.cal.DB}})
	g := fx.g
	var s FeedSettings
	rec := do(h, "GET", g+"/feed/settings", fx.ct.Token, nil)
	_ = json.Unmarshal(rec.Body.Bytes(), &s)
	if rec.Code != 200 || s.PostDays == nil || *s.PostDays != 0 || s.PostRemovalsFrom != nil || s.PostOptions == nil || len(*s.PostOptions) != 5 {
		t.Fatalf("default: %d %s", rec.Code, rec.Body)
	}
	if rec := do(h, "PUT", g+"/feed/settings", fx.rt.Token, map[string]any{"activityDays": 90, "postDays": 30}); rec.Code != 403 {
		t.Fatalf("a non-admin changed it: %d", rec.Code)
	}
	if rec := do(h, "PUT", g+"/feed/settings", fx.jt.Token, map[string]any{"activityDays": 90, "postDays": 45}); rec.Code != 400 {
		t.Fatalf("an odd period: %d %s", rec.Code, rec.Body)
	}
	rec = do(h, "PUT", g+"/feed/settings", fx.jt.Token, map[string]any{"activityDays": 90, "postDays": 30})
	s = FeedSettings{}
	_ = json.Unmarshal(rec.Body.Bytes(), &s)
	if rec.Code != 200 || *s.PostDays != 30 || s.PostRemovalsFrom == nil || !s.PostRemovalsFrom.After(time.Now().Add(6*24*time.Hour)) {
		t.Fatalf("%d %s", rec.Code, rec.Body)
	}
}
