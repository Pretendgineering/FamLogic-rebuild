// Package support builds the "Report a problem" text. It sends nothing anywhere: the person reads it, copies it
// or saves it, and shares it however they choose. It holds versions, the device's app, and (for a Server Admin) the
// server's recent errors, with passwords and keys taken out. It never holds names, places or family data.
package support

import (
	"bufio"
	"context"
	"database/sql"
	"fmt"
	"os"
	"path/filepath"
	"regexp"
	"sort"
	"strings"
	"time"

	"github.com/pretendgineering/famlogic/server/internal/serverlog"
	"github.com/pretendgineering/famlogic/server/internal/serverstatus"
)

// MaxWords is the longest description a person may add.
const MaxWords = 2000

// RecentLines is how many server error lines a Server Admin's report holds.
const RecentLines = 30

// Service builds reports.
type Service struct {
	DB     *sql.DB
	Status *serverstatus.Service
	Logs   string // the folder the server log is kept in
	Now    func() time.Time
}

var errorish = regexp.MustCompile(`(?i)\b(error|failed|failure|cannot|panic|refused|timeout|denied)\b`)

// Report is the text for one person's device. includeServer adds what only a Server Admin should see.
func (s *Service) Report(ctx context.Context, accountID, deviceID, words string, includeServer bool) (string, error) {
	words = strings.TrimSpace(words)
	if len([]rune(words)) > MaxWords {
		words = string([]rune(words)[:MaxWords])
	}
	var b strings.Builder
	now := s.Now().UTC()
	fmt.Fprintf(&b, "FamLogic problem report\nMade: %s\n\n", now.Format("2006-01-02 15:04 UTC"))
	if words != "" {
		fmt.Fprintf(&b, "What happened (as written):\n%s\n\n", serverlog.Redact(words))
	}
	st, err := s.Status.Status(ctx)
	if err != nil {
		return "", err
	}
	fmt.Fprintf(&b, "Server: version %s, database version %d, running for %s\n", st.Version, st.SchemaVersion, (time.Duration(st.UptimeSeconds) * time.Second).Round(time.Minute))
	var app, ver, kind sql.NullString
	err = s.DB.QueryRowContext(ctx, `SELECT app, app_version, kind FROM devices WHERE id = ? AND account_id = ? AND revoked_at IS NULL`, deviceID, accountID).Scan(&app, &ver, &kind)
	if err != nil && err != sql.ErrNoRows {
		return "", err
	}
	if app.Valid && ver.Valid {
		fmt.Fprintf(&b, "This device: %s %s (%s)\n", app.String, ver.String, kind.String)
	} else if kind.Valid {
		fmt.Fprintf(&b, "This device: %s (the app has not said its version)\n", kind.String)
	}
	if includeServer {
		if len(st.Problems) > 0 {
			b.WriteString("\nWhat the server says needs attention:\n")
			for _, p := range st.Problems {
				fmt.Fprintf(&b, "- %s\n", serverlog.Redact(p))
			}
		}
		lines := s.recentErrors()
		if len(lines) > 0 {
			b.WriteString("\nRecent server errors (passwords and keys removed):\n")
			for _, l := range lines {
				fmt.Fprintf(&b, "%s\n", l)
			}
		}
	}
	b.WriteString("\nThis report has no names, places or family data. Nothing was sent anywhere.\n")
	return b.String(), nil
}

// recentErrors reads the last few error-like lines from today's and yesterday's log files.
func (s *Service) recentErrors() []string {
	if s.Logs == "" {
		return nil
	}
	files, _ := filepath.Glob(filepath.Join(s.Logs, "famlogic-*.log"))
	sort.Strings(files)
	if len(files) > 2 {
		files = files[len(files)-2:]
	}
	var out []string
	for _, f := range files {
		fh, err := os.Open(f)
		if err != nil {
			continue
		}
		sc := bufio.NewScanner(fh)
		sc.Buffer(make([]byte, 1<<16), 1<<20)
		for sc.Scan() {
			if line := sc.Text(); errorish.MatchString(line) {
				if len(line) > 300 {
					line = line[:300]
				}
				out = append(out, serverlog.Redact(line))
			}
		}
		fh.Close()
	}
	if len(out) > RecentLines {
		out = out[len(out)-RecentLines:]
	}
	return out
}
