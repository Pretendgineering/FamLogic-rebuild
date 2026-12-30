package export

import (
	"archive/zip"
	"bytes"
	"compress/flate"
	"context"
	"crypto/aes"
	"crypto/hmac"
	"crypto/pbkdf2"
	"crypto/sha1"
	"crypto/sha256"
	"encoding/binary"
	"encoding/hex"
	"encoding/json"
	"errors"
	"github.com/pretendgineering/famlogic/server/internal/health"
	"github.com/pretendgineering/famlogic/server/internal/ledger"
	"io"
	"strings"
	"testing"
	"time"

	"github.com/pretendgineering/famlogic/server/internal/albums"
	"github.com/pretendgineering/famlogic/server/internal/blobs"
	"github.com/pretendgineering/famlogic/server/internal/calendar"
	"github.com/pretendgineering/famlogic/server/internal/homelayout"
	"github.com/pretendgineering/famlogic/server/internal/meetings"
	"github.com/pretendgineering/famlogic/server/internal/profiles"
	"github.com/pretendgineering/famlogic/server/internal/recipes"
	"github.com/pretendgineering/famlogic/server/internal/records"
	"github.com/pretendgineering/famlogic/server/internal/settings"
	"github.com/pretendgineering/famlogic/server/internal/tasks"
	"github.com/pretendgineering/famlogic/server/internal/trips"
)

type fakeTasks struct{ byTab map[string][]tasks.Task }

func (f fakeTasks) List(_ context.Context, _ records.Actor, tab string) ([]tasks.Task, error) {
	return f.byTab[tab], nil
}

type fakeCals struct{ err error }

func (f fakeCals) ListCalendars(context.Context, records.Actor) ([]calendar.Calendar, error) {
	return []calendar.Calendar{{ID: "cal_1", Name: "Cedar family", Owner: "mem_jules"}, {ID: "cal_2", Name: "Cedar family", Owner: "mem_sam"}}, nil
}
func (f fakeCals) CalendarICS(_ context.Context, _ records.Actor, id string) (string, error) {
	if f.err != nil {
		return "", f.err
	}
	return "BEGIN:VCALENDAR\r\nEND:VCALENDAR\r\n" + id, nil
}

type fakeContacts struct{}

func (fakeContacts) Contacts(context.Context, records.Actor) ([]profiles.Contact, error) {
	return []profiles.Contact{{ID: "c1", Name: "Vet"}, {ID: "c2", Name: "Plumber"}}, nil
}
func (fakeContacts) ExportVCard(_ context.Context, _ records.Actor, id string, withNotes bool) (string, error) {
	if !withNotes {
		return "", errors.New("the person's own notes belong in their own export")
	}
	return "BEGIN:VCARD\r\nFN:" + id + "\r\nEND:VCARD\r\n", nil
}

func day(s string) time.Time { t, _ := time.Parse("2006-01-02", s); return t }

func svc() *Service {
	return &Service{
		Tasks: fakeTasks{byTab: map[string][]tasks.Task{
			"tasks": {
				{ID: "t1", Kind: "single", Title: "Mine, early", Status: "open", Owner: "mem_jules", CreatedAt: day("2026-12-01")},
				{ID: "t2", Kind: "single", Title: "Sam's shared", Status: "open", Owner: "mem_sam", CreatedAt: day("2026-12-20"), Notes: "line one\nline two"},
			},
			"chores": {{ID: "t3", Kind: "chore", Title: "Water, the \"plants\"", Status: "done", Owner: "mem_sam", CreatedAt: day("2026-12-21")}},
		}},
		Calendars: fakeCals{}, Contacts: fakeContacts{},
		Member: func(context.Context, records.Actor) (string, error) { return "mem_jules", nil },
		Now:    func() time.Time { return day("2026-12-23") },
	}
}

func build(t *testing.T, s *Service, r Request) map[string][]byte {
	t.Helper()
	var buf bytes.Buffer
	if _, err := s.Write(context.Background(), records.Actor{AccountID: "acc", GroupID: "g"}, r, &buf); err != nil {
		t.Fatal(err)
	}
	zr, err := zip.NewReader(bytes.NewReader(buf.Bytes()), int64(buf.Len()))
	if err != nil {
		t.Fatal(err)
	}
	out := map[string][]byte{}
	for _, f := range zr.File {
		rc, _ := f.Open()
		b, _ := io.ReadAll(rc)
		rc.Close()
		out[f.Name] = b
	}
	return out
}

func TestEveryFileIsListedWithItsChecksum(t *testing.T) {
	files := build(t, svc(), Request{Modules: []string{ModTasks, ModCalendars, ModContacts}})
	var man struct {
		Files []fileEntry `json:"files"`
	}
	if err := json.Unmarshal(files["manifest.json"], &man); err != nil {
		t.Fatal(err)
	}
	listed := map[string]bool{}
	for _, f := range man.Files {
		listed[f.Path] = true
		sum := sha256.Sum256(files[f.Path])
		if hex.EncodeToString(sum[:]) != f.SHA256 || len(files[f.Path]) != f.Size {
			t.Errorf("%s does not match its manifest line", f.Path)
		}
	}
	for name := range files {
		if name != "manifest.json" && !listed[name] {
			t.Errorf("%s is in the zip but not in the manifest", name)
		}
	}
	for _, want := range []string{"index.html", "README.txt", "tasks/tasks.json", "tasks/tasks.csv", "calendars/Cedar family.ics", "calendars/Cedar family (2).ics", "contacts/contacts.vcf"} {
		if !listed[want] {
			t.Errorf("missing %s", want)
		}
	}
}

func TestTasksAreMarkedYoursOrSharedAndCsvIsQuoted(t *testing.T) {
	files := build(t, svc(), Request{Modules: []string{ModTasks}})
	var got []taskOut
	if err := json.Unmarshal(files["tasks/tasks.json"], &got); err != nil {
		t.Fatal(err)
	}
	vis := map[string]string{}
	for _, o := range got {
		vis[o.ID] = o.Visibility
	}
	if vis["t1"] != "yours" || vis["t2"] != "shared with you" || vis["t3"] != "shared with you" {
		t.Fatalf("visibility: %v", vis)
	}
	if !strings.Contains(string(files["tasks/tasks.csv"]), `"Water, the ""plants"""`) || !strings.Contains(string(files["tasks/tasks.csv"]), "\"line one\nline two\"") {
		t.Fatalf("csv quoting:\n%s", files["tasks/tasks.csv"])
	}
}

func TestDatesLimitTasksButNotCalendars(t *testing.T) {
	s := svc()
	p, err := s.Preview(context.Background(), records.Actor{}, Request{Modules: []string{ModTasks, ModCalendars}, From: "2026-12-10"})
	if err != nil {
		t.Fatal(err)
	}
	if p.Included[0].Count != 2 || p.Included[1].Count != 2 || p.Included[0].Note == "" || p.Included[1].Note == "" {
		t.Fatalf("preview: %+v", p.Included)
	}
	files := build(t, s, Request{Modules: []string{ModTasks}, To: "2026-12-05"})
	if strings.Contains(string(files["tasks/tasks.json"]), "Sam's shared") || !strings.Contains(string(files["tasks/tasks.json"]), "Mine, early") {
		t.Fatalf("dates: %s", files["tasks/tasks.json"])
	}
}

func TestOnlyWhatWasAskedForIsRead(t *testing.T) {
	files := build(t, svc(), Request{Modules: []string{ModContacts}})
	for name := range files {
		if strings.HasPrefix(name, "tasks/") || strings.HasPrefix(name, "calendars/") {
			t.Errorf("%s was not asked for", name)
		}
	}
	if !strings.Contains(string(files["contacts/contacts.vcf"]), "FN:c2") {
		t.Fatal("contacts missing")
	}
}

func TestBadRequestsAreRefused(t *testing.T) {
	s := svc()
	for _, r := range []Request{{}, {Modules: []string{"health"}}, {Modules: []string{ModTasks}, From: "yesterday"}} {
		if _, err := s.Preview(context.Background(), records.Actor{}, r); !errors.Is(err, ErrBad) {
			t.Errorf("%+v: %v", r, err)
		}
	}
	s.Contacts = nil
	if _, err := s.Preview(context.Background(), records.Actor{}, Request{Modules: []string{ModContacts}}); !errors.Is(err, ErrBad) {
		t.Fatalf("a module the server lacks: %v", err)
	}
}

func TestAReadFailureStopsTheExportInsteadOfWritingAShortOne(t *testing.T) {
	s := svc()
	s.Calendars = fakeCals{err: errors.New("no")}
	var buf bytes.Buffer
	if _, err := s.Write(context.Background(), records.Actor{}, Request{Modules: []string{ModCalendars}}, &buf); err == nil {
		t.Fatal("a calendar that could not be read was skipped quietly")
	}
}

func TestThePreviewNamesWhatIsLeftOut(t *testing.T) {
	p, _ := svc().Preview(context.Background(), records.Actor{}, Request{Modules: []string{ModTasks}})
	joined := strings.Join(p.Excluded, "|")
	for _, w := range []string{"private records", "Passwords", "Encryption keys"} {
		if !strings.Contains(joined, w) {
			t.Errorf("exclusions lack %q", w)
		}
	}
}

type fakeAlbums struct{}

func (fakeAlbums) Albums(context.Context, records.Actor) ([]albums.Album, error) {
	return []albums.Album{{ID: "al1", Name: "Cedar picnic", Owner: "mem_sam"}}, nil
}
func (fakeAlbums) Photos(context.Context, records.Actor, string) ([]albums.Photo, error) {
	return []albums.Photo{{ID: "p1", BlobID: "b1", Caption: "Lunch"}, {ID: "p2", BlobID: "b2", Caption: "Lunch"}, {ID: "p3", BlobID: "bad"}}, nil
}

type fakeFiles struct{ unreadable string }

func (f fakeFiles) Info(_ context.Context, _ records.Actor, id string) (blobs.Blob, error) {
	return blobs.Blob{ID: id, Name: id + ".png", Size: int64(len("picture " + id))}, nil
}
func (f fakeFiles) Open(_ context.Context, _ records.Actor, id string) (blobs.Blob, io.ReadCloser, error) {
	if id == f.unreadable {
		return blobs.Blob{}, nil, errors.New("not found")
	}
	return blobs.Blob{ID: id}, io.NopCloser(strings.NewReader("picture " + id)), nil
}

func withAlbums(unreadable string) *Service {
	s := svc()
	s.Albums, s.Files = fakeAlbums{}, fakeFiles{unreadable: unreadable}
	return s
}

func TestAlbumPhotosComeOutAsTheOriginalFilesWithTheirChecksums(t *testing.T) {
	s := withAlbums("")
	p, err := s.Preview(context.Background(), records.Actor{}, Request{Modules: []string{ModAlbums}})
	if err != nil || p.Included[0].Count != 3 || p.Included[0].Bytes != int64(len("picture b1")+len("picture b2")+len("picture bad")) {
		t.Fatalf("preview: %+v %v", p, err)
	}
	files := build(t, s, Request{Modules: []string{ModAlbums}})
	if string(files["albums/Cedar picnic/Lunch.png"]) != "picture b1" || string(files["albums/Cedar picnic/Lunch (2).png"]) != "picture b2" || string(files["albums/Cedar picnic/bad.png"]) != "picture bad" {
		names := []string{}
		for n := range files {
			names = append(names, n)
		}
		t.Fatalf("files: %v", names)
	}
	var man struct {
		Files []fileEntry `json:"files"`
	}
	_ = json.Unmarshal(files["manifest.json"], &man)
	for _, f := range man.Files {
		sum := sha256.Sum256(files[f.Path])
		if hex.EncodeToString(sum[:]) != f.SHA256 {
			t.Errorf("%s does not match its manifest line", f.Path)
		}
		if f.Path == "albums/Cedar picnic/Lunch.png" && f.Note != "shared with you" {
			t.Errorf("a picture in another person's album should say so: %q", f.Note)
		}
	}
}

type damagedFiles struct {
	fakeFiles
	damaged string
}

type brokenReader struct{ done bool }

func (r *brokenReader) Read(p []byte) (int, error) {
	if r.done {
		return 0, errors.New("the file's integrity check failed")
	}
	r.done = true
	return copy(p, "half a pic"), nil
}

func (d damagedFiles) Open(ctx context.Context, a records.Actor, id string) (blobs.Blob, io.ReadCloser, error) {
	if id == d.damaged {
		return blobs.Blob{ID: id}, io.NopCloser(&brokenReader{}), nil
	}
	return d.fakeFiles.Open(ctx, a, id)
}

func TestOneUnreadableOrDamagedPictureIsLeftOutAndSaidSoButTheRestComes(t *testing.T) {
	s := withAlbums("b2")
	s.Files = damagedFiles{fakeFiles: fakeFiles{unreadable: "b2"}, damaged: "bad"}
	var buf bytes.Buffer
	res, err := s.Write(context.Background(), records.Actor{}, Request{Modules: []string{ModAlbums}}, &buf)
	if err != nil || len(res.Skipped) != 2 {
		t.Fatalf("one missing and one damaged file should be skipped and listed: %+v %v", res, err)
	}
	zr, _ := zip.NewReader(bytes.NewReader(buf.Bytes()), int64(buf.Len()))
	got := map[string]string{}
	for _, f := range zr.File {
		rc, _ := f.Open()
		b, _ := io.ReadAll(rc)
		rc.Close()
		got[f.Name] = string(b)
	}
	if got["albums/Cedar picnic/Lunch.png"] != "picture b1" {
		t.Fatalf("the readable picture is missing: %v", got)
	}
	for name := range got {
		if strings.Contains(name, "bad.png") || strings.Contains(name, "(2)") {
			t.Errorf("%s should have been left out", name)
		}
	}
	for _, where := range []string{"README.txt", "index.html", "manifest.json"} {
		text := got[where]
		if !strings.Contains(text, "its file is damaged") || !strings.Contains(text, "its file could not be opened") {
			t.Errorf("%s does not say what is missing: %s", where, text)
		}
	}
	if strings.Contains(got["albums/photos.json"], "Lunch (2)") {
		t.Error("the captions list names a file that is not there")
	}
}

type fakeMeetings struct{ off bool }

func (f fakeMeetings) List(context.Context, records.Actor) ([]meetings.Meeting, error) {
	if f.off {
		return nil, meetings.ErrOff
	}
	return []meetings.Meeting{{ID: "m1", Title: "Weekend plans", Scheduled: "2026-12-20", State: "ended", Organizer: "mem_sam",
		Items: []meetings.Item{{Title: "Picnic", Text: "Where?", Notes: "Cedar park", Jobs: []meetings.Job{{Text: "Book the shelter", Due: "2026-12-22"}}}}, Minutes: "We chose the park."}}, nil
}

func TestMeetingsComeOutAsMarkdownAndSwitchedOffIsNotAnError(t *testing.T) {
	s := svc()
	s.Meetings = fakeMeetings{}
	files := build(t, s, Request{Modules: []string{ModMeetings}})
	md := string(files["meetings/2026-12-20 Weekend plans.md"])
	for _, want := range []string{"# Weekend plans", "## Picnic", "Notes: Cedar park", "- [ ] Book the shelter (due 2026-12-22)", "## Minutes", "We chose the park."} {
		if !strings.Contains(md, want) {
			t.Errorf("meeting file lacks %q:\n%s", want, md)
		}
	}
	s.Meetings = fakeMeetings{off: true}
	p, err := s.Preview(context.Background(), records.Actor{}, Request{Modules: []string{ModMeetings}})
	if err != nil || p.Included[0].Count != 0 || p.Included[0].Note == "" {
		t.Fatalf("a tool switched off: %+v %v", p, err)
	}
	files = build(t, s, Request{Modules: []string{ModMeetings}})
	for n := range files {
		if strings.HasPrefix(n, "meetings/") {
			t.Errorf("%s from a tool that is off", n)
		}
	}
}

type fakeRecipes struct{}

func (fakeRecipes) List(context.Context, records.Actor) ([]recipes.Recipe, error) {
	two := 2.0
	return []recipes.Recipe{{ID: "r1", OwnerID: "mem_sam", Title: "Pancakes", Servings: 4, Body: recipes.Body{
		Ingredients: []recipes.Ingredient{{Name: "Flour", Quantity: &two, Unit: "cups"}, {Name: "Salt", ToTaste: true}},
		Steps:       []string{"Mix.", "Fry."}, Notes: "Good cold too.", Source: "Gran"}}}, nil
}

func TestRecipesComeOutAsMarkdown(t *testing.T) {
	s := svc()
	s.Recipes = fakeRecipes{}
	files := build(t, s, Request{Modules: []string{ModRecipes}})
	md := string(files["recipes/Pancakes.md"])
	for _, want := range []string{"# Pancakes", "Servings: 4", "- 2 cups Flour", "- Salt, to taste", "1. Mix.", "2. Fry.", "Good cold too.", "Source: Gran"} {
		if !strings.Contains(md, want) {
			t.Errorf("recipe file lacks %q:\n%s", want, md)
		}
	}
	p, err := s.Preview(context.Background(), records.Actor{}, Request{Modules: []string{ModRecipes}})
	if err != nil || p.Included[0].Count != 1 {
		t.Fatalf("preview: %+v %v", p, err)
	}
}

type fakeTrips struct{ noBookings bool }

func (fakeTrips) Trips(context.Context, records.Actor) ([]trips.Trip, error) {
	return []trips.Trip{{ID: "t1", Name: "Lake week", Destination: "Cedar Lake", Start: "2026-07-04", End: "2026-07-11", Owner: "mem_sam", Guests: []string{"Nan"}}}, nil
}

func (fakeTrips) Itinerary(context.Context, records.Actor, string) ([]trips.Stop, error) {
	return []trips.Stop{{Day: "2026-07-04", Title: "Check in", Place: "The cabin", Start: "15:00"}}, nil
}

func (f fakeTrips) Bookings(context.Context, records.Actor, string) ([]trips.Booking, error) {
	if f.noBookings {
		return nil, trips.ErrNotAllowed
	}
	return []trips.Booking{{Title: "Cabin", Provider: "Lake Stays", Reference: "ABC123"}}, nil
}

func TestTripsComeOutAsMarkdownAndHiddenBookingsStayOut(t *testing.T) {
	s := svc()
	s.Trips = fakeTrips{}
	md := string(build(t, s, Request{Modules: []string{ModTrips}})["trips/2026-07-04 Lake week.md"])
	for _, want := range []string{"# Lake week", "Destination: Cedar Lake", "Guests: Nan", "### 2026-07-04", "- 15:00 Check in, The cabin", "reference ABC123"} {
		if !strings.Contains(md, want) {
			t.Errorf("trip file lacks %q:\n%s", want, md)
		}
	}
	s.Trips = fakeTrips{noBookings: true}
	md = string(build(t, s, Request{Modules: []string{ModTrips}})["trips/2026-07-04 Lake week.md"])
	if strings.Contains(md, "ABC123") || strings.Contains(md, "Bookings") {
		t.Errorf("a booking the person may not read is in the export:\n%s", md)
	}
}

type fakePrefs struct{}

func (fakePrefs) Mine(_ context.Context, g, m string) ([]settings.Entry, error) {
	if m != "mem_jules" {
		return nil, nil
	}
	return []settings.Entry{{Key: "notice.preview", Label: "Preview", Value: "sender"}}, nil
}

func (fakePrefs) Saved(_ context.Context, m string) ([]homelayout.Saved, error) {
	return []homelayout.Saved{{Surface: "phone", Mode: "standard", Layout: homelayout.Layout{Columns: 4, Items: []homelayout.Item{{ID: "a", Tile: "clock", W: 2, H: 1}}}}}, nil
}

func TestPreferencesAndHomesComeOutAsJSON(t *testing.T) {
	s := svc()
	s.Prefs = fakePrefs{}
	files := build(t, s, Request{Modules: []string{ModPrefs}})
	if !strings.Contains(string(files["preferences/settings.json"]), `"notice.preview"`) || !strings.Contains(string(files["preferences/settings.json"]), `"sender"`) {
		t.Errorf("settings: %s", files["preferences/settings.json"])
	}
	if !strings.Contains(string(files["preferences/home-phone-standard.json"]), `"tile": "clock"`) {
		t.Errorf("home: %s", files["preferences/home-phone-standard.json"])
	}
	p, err := s.Preview(context.Background(), records.Actor{}, Request{Modules: []string{ModPrefs}})
	if err != nil || p.Included[0].Count != 2 {
		t.Fatalf("preview: %+v %v", p, err)
	}
}

// readEncrypted opens a WinZip AES-256 (AE-2) archive the way the format defines it, written here from the
// description of the format and not from the code that makes the archive.
func readEncrypted(t *testing.T, data []byte, password string) (map[string][]byte, error) {
	t.Helper()
	zr, err := zip.NewReader(bytes.NewReader(data), int64(len(data)))
	if err != nil {
		t.Fatal(err)
	}
	out := map[string][]byte{}
	for _, f := range zr.File {
		if f.Method != 99 {
			t.Fatalf("%s is stored with method %d, not as an encrypted file", f.Name, f.Method)
		}
		raw, err := f.OpenRaw()
		if err != nil {
			t.Fatal(err)
		}
		all, _ := io.ReadAll(raw)
		salt, rest := all[:16], all[16:]
		verify, rest := rest[:2], rest[2:]
		body, auth := rest[:len(rest)-10], rest[len(rest)-10:]
		key, err := pbkdf2.Key(sha1.New, password, salt, 1000, 66)
		if err != nil {
			t.Fatal(err)
		}
		if !bytes.Equal(key[64:], verify) {
			return nil, errors.New("wrong password")
		}
		mac := hmac.New(sha1.New, key[32:64])
		mac.Write(body)
		if !hmac.Equal(mac.Sum(nil)[:10], auth) {
			return nil, errors.New("damaged")
		}
		block, _ := aes.NewCipher(key[:32])
		plain := make([]byte, len(body))
		var ctr, ks [16]byte
		for i := range body {
			if i%16 == 0 {
				n := uint64(i/16 + 1)
				binary.LittleEndian.PutUint64(ctr[:8], n)
				block.Encrypt(ks[:], ctr[:])
			}
			plain[i] = body[i] ^ ks[i%16]
		}
		if len(f.Extra) < 11 || binary.LittleEndian.Uint16(f.Extra[0:]) != 0x9901 || f.Extra[8] != 3 {
			t.Fatalf("%s has no AES-256 extra field", f.Name)
		}
		if binary.LittleEndian.Uint16(f.Extra[9:]) == zip.Deflate {
			plain, _ = io.ReadAll(flate.NewReader(bytes.NewReader(plain)))
		}
		out[f.Name] = plain
	}
	return out, nil
}

func TestAPasswordLocksEveryFileAndOnlyThePasswordOpensIt(t *testing.T) {
	s := svc()
	plain := build(t, s, Request{Modules: []string{ModTasks, ModContacts}})
	var buf bytes.Buffer
	if _, err := s.Write(context.Background(), records.Actor{AccountID: "acc", GroupID: "g"}, Request{Modules: []string{ModTasks, ModContacts}, Password: "a long quiet password"}, &buf); err != nil {
		t.Fatal(err)
	}
	// Nothing readable is in the archive itself.
	for name, content := range plain {
		if len(content) > 12 && bytes.Contains(buf.Bytes(), content[:12]) && name != "manifest.json" {
			t.Errorf("the start of %s can be read in the locked archive", name)
		}
	}
	// The right password gives back every file, and each matches the checksum in its own manifest.
	got, err := readEncrypted(t, buf.Bytes(), "a long quiet password")
	if err != nil {
		t.Fatal(err)
	}
	var man struct {
		Encrypted bool
		Files     []fileEntry
	}
	if err := json.Unmarshal(got["manifest.json"], &man); err != nil || !man.Encrypted || len(man.Files) == 0 {
		t.Fatalf("manifest: %v %+v", err, man)
	}
	for _, f := range man.Files {
		sum := sha256.Sum256(got[f.Path])
		if hex.EncodeToString(sum[:]) != f.SHA256 || len(got[f.Path]) != f.Size {
			t.Errorf("%s does not match its checksum after unlocking", f.Path)
		}
	}
	if !strings.Contains(string(got["README.txt"]), "encrypted with the password") {
		t.Error("the README does not say the archive is locked")
	}
	// A wrong password opens nothing.
	if _, err := readEncrypted(t, buf.Bytes(), "another quiet password"); err == nil {
		t.Error("a wrong password opened the archive")
	}
	// A password that is too short is refused before anything is made.
	if _, err := s.Write(context.Background(), records.Actor{AccountID: "acc", GroupID: "g"}, Request{Modules: []string{ModTasks}, Password: "short"}, &bytes.Buffer{}); !errors.Is(err, ErrPassword) {
		t.Errorf("a short password: %v", err)
	}
}

type fakeLedger struct{ off bool }

func (f fakeLedger) Accounts(context.Context, records.Actor) ([]ledger.Account, []ledger.CurrencyTotal, error) {
	if f.off {
		return nil, nil, ledger.ErrOff
	}
	return []ledger.Account{{ID: "a1", Name: "=Current", Kind: "checking", Currency: "USD", Opening: 5000, Balance: 3766}}, nil, nil
}
func (fakeLedger) Categories(context.Context, records.Actor) ([]ledger.Category, error) {
	return []ledger.Category{{ID: "c1", Name: "Food", Flow: "out"}}, nil
}
func (fakeLedger) Transactions(_ context.Context, _ records.Actor, _, from, to string, limit int) ([]ledger.Transaction, error) {
	if limit != ledger.AllTransactions {
		return nil, errors.New("an export is whole: it must ask for every transaction")
	}
	all := []ledger.Transaction{
		{ID: "x1", AccountID: "a1", Currency: "USD", Date: "2026-12-01", Amount: -1234, Payee: "@Corner shop", Note: "weekly", Status: "cleared", Splits: []ledger.Split{{CategoryID: "c1", Amount: -1234}}},
		{ID: "x2", AccountID: "a1", Currency: "USD", Date: "2026-12-20", Amount: 20000, Payee: "Pay", Status: "pending"},
	}
	var out []ledger.Transaction
	for _, t := range all {
		if (from == "" || t.Date >= from) && (to == "" || t.Date <= to) {
			out = append(out, t)
		}
	}
	return out, nil
}

type fakeHealth struct{}

func (fakeHealth) List(_ context.Context, _ records.Actor, f health.Filter) ([]health.Entry, error) {
	return []health.Entry{{ID: "e1", Kind: "measure", Metric: "weight", Value: "72.5", Unit: "kg", At: "2026-12-10T08:00:00Z"}}, nil
}
func (fakeHealth) ListMedicines(context.Context, records.Actor) ([]health.Medicine, error) {
	return []health.Medicine{{ID: "m1", Name: "Vitamin D", Dose: "1 tablet"}}, nil
}
func (fakeHealth) ListDoses(_ context.Context, _ records.Actor, id string) ([]health.Dose, error) {
	return []health.Dose{{ID: "d1", MedicineID: id, At: "2026-12-11T08:00:00Z", Outcome: "taken"}}, nil
}
func (fakeHealth) ListConditions(context.Context, records.Actor) ([]health.Condition, error) {
	return []health.Condition{{ID: "k1", Kind: "allergy", Name: "Peanuts"}}, nil
}
func (fakeHealth) ListAppointments(context.Context, records.Actor) ([]health.Appointment, error) {
	return nil, nil
}
func (fakeHealth) ListIllnesses(context.Context, records.Actor) ([]health.Illness, error) {
	return nil, nil
}

func TestBudgetAndHealthAreOnlyExportedLockedAndNothingElseIsLeftIn(t *testing.T) {
	s := svc()
	s.Ledger, s.Health = fakeLedger{}, fakeHealth{}
	a := records.Actor{AccountID: "acc", GroupID: "g"}
	// Without a password they are refused, before anything is written.
	for _, mod := range []string{ModBudget, ModHealth} {
		var buf bytes.Buffer
		if _, err := s.Write(context.Background(), a, Request{Modules: []string{mod}}, &buf); !errors.Is(err, ErrNeedsPassword) {
			t.Errorf("%s without a password: %v", mod, err)
		}
		if buf.Len() != 0 {
			t.Errorf("%s without a password wrote %d bytes", mod, buf.Len())
		}
	}
	// A preview still says what they hold, and that they are locked.
	pv, err := s.Preview(context.Background(), a, Request{Modules: []string{ModBudget, ModHealth}})
	if err != nil || len(pv.Included) != 2 || !strings.Contains(pv.Included[0].Note, "password") {
		t.Fatalf("preview: %v %+v", err, pv)
	}
	// Locked, the archive holds every file and nothing readable.
	var buf bytes.Buffer
	if _, err := s.Write(context.Background(), a, Request{Modules: []string{ModBudget, ModHealth}, Password: "a long quiet password"}, &buf); err != nil {
		t.Fatal(err)
	}
	for _, word := range []string{"Corner shop", "Vitamin", "Peanuts"} {
		if bytes.Contains(buf.Bytes(), []byte(word)) {
			t.Errorf("%q can be read in the locked archive", word)
		}
	}
	got, err := ReadLocked(buf.Bytes(), "a long quiet password")
	if err != nil {
		t.Fatal(err)
	}
	if _, err := ReadLocked(buf.Bytes(), "another quiet password"); !errors.Is(err, ErrWrongPassword) {
		t.Errorf("a wrong password: %v", err)
	}
	tx := string(got["budget/transactions.csv"])
	if !strings.Contains(tx, "-1234") || !strings.Contains(tx, "'@Corner shop") || strings.Contains(tx, ",@Corner") {
		t.Errorf("transactions.csv: %s", tx)
	}
	if !strings.Contains(string(got["budget/accounts.csv"]), "'=Current") {
		t.Errorf("a name that opens as a formula was not made safe: %s", got["budget/accounts.csv"])
	}
	if !strings.Contains(string(got["budget/splits.csv"]), "x1,c1,-1234") {
		t.Errorf("splits.csv: %s", got["budget/splits.csv"])
	}
	var h struct {
		Medicines []struct {
			Name  string
			Doses []struct{ Outcome string }
		}
		Conditions []struct{ Name string }
	}
	if err := json.Unmarshal(got["health/health.json"], &h); err != nil || len(h.Medicines) != 1 || len(h.Medicines[0].Doses) != 1 || h.Conditions[0].Name != "Peanuts" {
		t.Errorf("health.json: %v %s", err, got["health/health.json"])
	}
	if !strings.Contains(string(got["health/entries.csv"]), "72.5") {
		t.Errorf("entries.csv: %s", got["health/entries.csv"])
	}
	// The dates limit the transactions.
	buf.Reset()
	if _, err := s.Write(context.Background(), a, Request{Modules: []string{ModBudget}, From: "2026-12-15", Password: "a long quiet password"}, &buf); err != nil {
		t.Fatal(err)
	}
	got, _ = ReadLocked(buf.Bytes(), "a long quiet password")
	if strings.Contains(string(got["budget/transactions.csv"]), "x1") || !strings.Contains(string(got["budget/transactions.csv"]), "x2") {
		t.Errorf("dates did not limit the transactions: %s", got["budget/transactions.csv"])
	}
	// Budget switched off is said, not an error.
	s.Ledger = fakeLedger{off: true}
	buf.Reset()
	if _, err := s.Write(context.Background(), a, Request{Modules: []string{ModBudget}, Password: "a long quiet password"}, &buf); err != nil {
		t.Fatal(err)
	}
	got, _ = ReadLocked(buf.Bytes(), "a long quiet password")
	if !strings.Contains(string(got["budget/README.txt"]), "switched off") {
		t.Errorf("budget off: %v", got)
	}
}
