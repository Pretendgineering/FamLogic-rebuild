package export

import (
	"archive/zip"
	"bytes"
	"encoding/json"
	"errors"
	"testing"
)

func jsonFiles(f []fileEntry) ([]byte, error) { return json.Marshal(f) }

// build makes a small valid archive the way the exporter does, optionally locked.
func makeArchive(t *testing.T, password string, tamper func(*bundle)) []byte {
	t.Helper()
	var buf bytes.Buffer
	b := &bundle{zw: zip.NewWriter(&buf), password: password}
	if err := b.add("tasks/tasks.json", "", []byte(`[{"id":"t1","title":"Bins out"}]`)); err != nil {
		t.Fatal(err)
	}
	if tamper != nil {
		tamper(b)
	}
	man := []byte(`{"format":"famlogic-export","version":1,"made":"2026-12-30T00:00:00Z","modules":["tasks"],"counts":{"tasks":1},"encrypted":` + map[bool]string{true: "true", false: "false"}[password != ""] + `,"files":`)
	files := b.files
	js, _ := jsonFiles(files)
	man = append(append(man, js...), '}')
	if _, _, err := b.put("manifest.json", zip.Deflate, bytes.NewReader(man)); err != nil {
		t.Fatal(err)
	}
	if err := b.zw.Close(); err != nil {
		t.Fatal(err)
	}
	return buf.Bytes()
}

func TestAnExportOpensAndAChangedOneIsRefusedWhole(t *testing.T) {
	for _, pw := range []string{"", "a long enough password"} {
		a, err := Open(makeArchive(t, pw, nil), pw)
		if err != nil || a.Counts["tasks"] != 1 || a.Modules[0] != "tasks" || a.Encrypted != (pw != "") {
			t.Fatalf("pw=%q: %+v %v", pw, a, err)
		}
	}
	if _, err := Open(makeArchive(t, "a long enough password", nil), "the wrong password!!"); !errors.Is(err, ErrWrongPassword) {
		t.Fatalf("wrong password: %v", err)
	}
	// A file added that the manifest does not list is refused.
	extra := makeArchive(t, "", func(b *bundle) { _ = b.add("tasks/extra.json", "", []byte("{}")); b.files = b.files[:1] })
	if _, err := Open(extra, ""); !errors.Is(err, errChanged) {
		t.Fatalf("an unlisted file: %v", err)
	}
	// A file changed after the manifest was made is refused.
	changed := makeArchive(t, "", func(b *bundle) { b.files[0].SHA256 = "00" + b.files[0].SHA256[2:] })
	if _, err := Open(changed, ""); !errors.Is(err, errChanged) {
		t.Fatalf("a changed file: %v", err)
	}
	// Names that climb out or are absolute are refused before anything is read.
	for _, bad := range []string{"../evil.json", "/etc/passwd", "a\\b.json", "tasks/../../x"} {
		arc := makeArchive(t, "", func(b *bundle) { _ = b.add(bad, "", []byte("{}")) })
		if _, err := Open(arc, ""); err == nil {
			t.Fatalf("%q was read", bad)
		}
	}
	if _, err := Open([]byte("not a zip"), ""); err == nil {
		t.Fatal("a non-archive was read")
	}
}
