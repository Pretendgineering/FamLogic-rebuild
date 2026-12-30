package support

import (
	"context"
	"os"
	"path/filepath"
	"strings"
	"testing"
	"time"

	"github.com/pretendgineering/famlogic/server/internal/crypto"
	"github.com/pretendgineering/famlogic/server/internal/datadir"
	"github.com/pretendgineering/famlogic/server/internal/migrate"
	"github.com/pretendgineering/famlogic/server/internal/serverstatus"
	"github.com/pretendgineering/famlogic/server/internal/testdb"
)

func fixture(t *testing.T) *Service {
	t.Helper()
	l, err := datadir.Prepare(filepath.Join(t.TempDir(), "data"))
	if err != nil {
		t.Fatal(err)
	}
	db, err := testdb.Open(filepath.Join(l.DB, "famlogic.db"))
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { db.Close() })
	ms, _ := migrate.Embedded()
	if _, err := migrate.Up(db, ms, filepath.Join(l.DB, "recovery"), time.Now); err != nil {
		t.Fatal(err)
	}
	key, _ := crypto.NewKey()
	st := &serverstatus.Service{DB: db, Layout: l, Backup: key, Keep: 14, Version: "1.2.3-test", Started: time.Now().Add(-time.Hour)}
	return &Service{DB: db, Status: st, Logs: l.Logs, Now: time.Now}
}

func TestAReportHasVersionsAndTheDeviceAndNothingPrivate(t *testing.T) {
	s := fixture(t)
	ctx := context.Background()
	s.DB.ExecContext(ctx, `INSERT INTO accounts (id, username, username_key, password_hash, created_at) VALUES ('a1', 'Jules Cedar', 'jules cedar', 'x', '2026-12-30T00:00:00Z')`)
	s.DB.ExecContext(ctx, `INSERT INTO devices (id, account_id, name, kind, created_at, app, app_version) VALUES ('d1', 'a1', 'Jules phone', 'phone', '2026-12-30T00:00:00Z', 'android', '1.0.0-alpha.9')`)
	os.WriteFile(filepath.Join(s.Logs, "famlogic-"+time.Now().UTC().Format("2006-01-02")+".log"), []byte("jobs: started\nweb push: delivery failed token=abc123secret\nchores: ok\n"), 0o600)

	got, err := s.Report(ctx, "a1", "d1", "The Chat screen stays blank. My password=hunter2", false)
	if err != nil {
		t.Fatal(err)
	}
	for _, want := range []string{"1.2.3-test", "android 1.0.0-alpha.9", "The Chat screen stays blank", "Nothing was sent anywhere"} {
		if !strings.Contains(got, want) {
			t.Errorf("missing %q in\n%s", want, got)
		}
	}
	for _, never := range []string{"hunter2", "Jules", "Cedar", "delivery failed"} {
		if strings.Contains(got, never) {
			t.Errorf("an ordinary report holds %q:\n%s", never, got)
		}
	}

	admin, err := s.Report(ctx, "a1", "d1", "", true)
	if err != nil {
		t.Fatal(err)
	}
	if !strings.Contains(admin, "delivery failed") || strings.Contains(admin, "abc123secret") || strings.Contains(admin, "jobs: started") {
		t.Errorf("a Server Admin's report should show the error with its secret removed and skip plain lines:\n%s", admin)
	}

	long, _ := s.Report(ctx, "a1", "d1", strings.Repeat("x", MaxWords+500), false)
	if strings.Count(long, "x") > MaxWords+10 {
		t.Error("a description past the limit was kept")
	}
	if other, err := s.Report(ctx, "someone-else", "d1", "", false); err != nil || strings.Contains(other, "android 1.0.0-alpha.9") {
		t.Errorf("another account's device leaked into a report: %v", err)
	}
}
