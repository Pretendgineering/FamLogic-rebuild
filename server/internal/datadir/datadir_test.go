package datadir

import (
	"os"
	"path/filepath"
	"testing"
)

func TestPrepareCreatesLayoutAndIsRepeatable(t *testing.T) {
	root := filepath.Join(t.TempDir(), "famlogic")
	l, err := Prepare(root)
	if err != nil {
		t.Fatal(err)
	}
	marker := filepath.Join(l.DB, "keep")
	os.WriteFile(marker, []byte("x"), 0o600)
	for _, d := range []string{l.DB, l.Vault, l.Blobs, l.Backups} {
		if st, err := os.Stat(d); err != nil || !st.IsDir() {
			t.Fatalf("%s missing", d)
		}
	}
	if _, err := Prepare(root); err != nil {
		t.Fatal(err)
	}
	if _, err := os.Stat(marker); err != nil {
		t.Fatal("a restart removed existing data")
	}
}

func TestPrepareRefusesAFile(t *testing.T) {
	f := filepath.Join(t.TempDir(), "file")
	os.WriteFile(f, nil, 0o600)
	if _, err := Prepare(f); err == nil {
		t.Fatal("expected an error for a file")
	}
}

func TestAnotherVaultFolderIsCreatedAndTheRestStaysInsideTheDataFolder(t *testing.T) {
	root, vault := t.TempDir(), filepath.Join(t.TempDir(), "notes")
	l, err := PrepareWith(root, vault)
	if err != nil {
		t.Fatal(err)
	}
	if l.Vault != vault || l.DB != filepath.Join(root, "db") || l.Blobs != filepath.Join(root, "blobs") {
		t.Fatalf("layout: %+v", l)
	}
	if st, err := os.Stat(vault); err != nil || !st.IsDir() {
		t.Fatalf("the vault folder was not created: %v", err)
	}
	if _, err := os.Stat(filepath.Join(root, "vault")); err == nil {
		t.Fatal("the default vault folder was made as well")
	}
}
