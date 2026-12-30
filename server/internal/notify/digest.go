package notify

import (
	"context"
	"database/sql"
	"strconv"
	"time"

	"github.com/pretendgineering/famlogic/server/internal/ids"
)

// Digests (03J, IDEA-010). A person can ask for ordinary updates to arrive as one summary instead of one by one,
// in the morning, the evening or both. Only ordinary updates wait: important and urgent notices, essential
// routines and anything that is only counted are never held. A digest is built when it is sent, so a record the
// person can no longer see, or a group they have left, is left out. It says how many updates it holds and which
// group, at the person's own preview level, and never what they were.

// Slot times, local to the person's notification time zone.
const (
	morningAt = 8 * 60
	eveningAt = 18 * 60
)

func (s *Service) queueDigest(ctx context.Context, n Notice, now time.Time) error {
	_, err := s.DB.ExecContext(ctx, `INSERT INTO digest_queue (id, group_id, account_id, category, record_ref, created_at) VALUES (?, ?, ?, ?, ?, ?)`,
		ids.New("dgq", now), n.GroupID, n.AccountID, n.Category, n.RecordRef, stamp(now))
	return err
}

type waiting struct{ group, account string }

// RunDigests sends the digests that have come due and answers how many it sent. It is safe to call often: each
// slot of each local day goes out once per person and group.
func (s *Service) RunDigests(ctx context.Context) (int, error) {
	if s.Settings == nil {
		return 0, nil
	}
	rows, err := s.DB.QueryContext(ctx, `SELECT DISTINCT group_id, account_id FROM digest_queue WHERE state = 'waiting'`)
	if err != nil {
		return 0, err
	}
	var who []waiting
	for rows.Next() {
		var w waiting
		if err := rows.Scan(&w.group, &w.account); err != nil {
			rows.Close()
			return 0, err
		}
		who = append(who, w)
	}
	rows.Close()
	if err := rows.Err(); err != nil {
		return 0, err
	}
	sent := 0
	for _, w := range who {
		ok, err := s.runDigest(ctx, w)
		if err != nil {
			return sent, err
		}
		if ok {
			sent++
		}
	}
	return sent, nil
}

func (s *Service) runDigest(ctx context.Context, w waiting) (bool, error) {
	now := s.now()
	var mem string
	err := s.DB.QueryRowContext(ctx, `SELECT id FROM memberships WHERE group_id = ? AND account_id = ? AND removed_at IS NULL
		AND NOT (suspended_at IS NOT NULL AND (suspended_until IS NULL OR suspended_until > ?))`, w.group, w.account, stamp(now)).Scan(&mem)
	if err == sql.ErrNoRows {
		return false, s.settle(ctx, w, "dropped", now) // no longer an active member: nothing is sent
	}
	if err != nil {
		return false, err
	}
	p, err := PrefsFor(ctx, s.Settings, w.group, mem)
	if err != nil {
		return false, err
	}
	if p.DigestMode == "" || p.DigestMode == "off" {
		return false, nil // turned off again: the rest was already sent one by one or is left alone
	}
	loc, err := time.LoadLocation(p.Timezone)
	if err != nil {
		loc = time.UTC
	}
	local := now.In(loc)
	minutes := local.Hour()*60 + local.Minute()
	day := local.Format("2006-01-02")
	var due []string
	switch p.DigestWhen {
	case "morning":
		if minutes >= morningAt {
			due = []string{"morning"}
		}
	case "both":
		if minutes >= morningAt {
			due = append(due, "morning")
		}
		if minutes >= eveningAt {
			due = append(due, "evening")
		}
	default:
		if minutes >= eveningAt {
			due = []string{"evening"}
		}
	}
	slot := ""
	for _, d := range due {
		var n int
		if err := s.DB.QueryRowContext(ctx, `SELECT COUNT(*) FROM digest_slots WHERE group_id = ? AND account_id = ? AND slot = ? AND day = ?`, w.group, w.account, d, day).Scan(&n); err != nil {
			return false, err
		}
		if n == 0 {
			slot = d // the latest slot that has come due and has not gone out
		}
	}
	if slot == "" {
		return false, nil
	}
	// Someone who is away keeps their digest until they are back; nothing is lost, it is sent then.
	if s.Away != nil && s.Away(ctx, w.group, mem, now) {
		return false, nil
	}
	rows, err := s.DB.QueryContext(ctx, `SELECT id, category FROM digest_queue WHERE group_id = ? AND account_id = ? AND state = 'waiting' ORDER BY created_at, id`, w.group, w.account)
	if err != nil {
		return false, err
	}
	type row struct{ id, category string }
	var all []row
	for rows.Next() {
		var r row
		if err := rows.Scan(&r.id, &r.category); err != nil {
			rows.Close()
			return false, err
		}
		all = append(all, r)
	}
	rows.Close()
	if err := rows.Err(); err != nil {
		return false, err
	}
	kept := 0
	allowed := map[string]bool{}
	for _, r := range all {
		ok, seen := allowed[r.category]
		if !seen {
			ok = true
			if s.Allow != nil {
				if ok, err = s.Allow(ctx, w.account, w.group, r.category, "view"); err != nil {
					return false, err
				}
			}
			allowed[r.category] = ok
		}
		state := "sent"
		if !ok {
			state = "dropped" // no longer allowed to see it, so it is left out
		} else {
			kept++
		}
		if _, err := s.DB.ExecContext(ctx, `UPDATE digest_queue SET state = ?, settled_at = ? WHERE id = ? AND state = 'waiting'`, state, stamp(now), r.id); err != nil {
			return false, err
		}
	}
	if _, err := s.DB.ExecContext(ctx, `INSERT OR IGNORE INTO digest_slots (group_id, account_id, slot, day) VALUES (?, ?, ?, ?)`, w.group, w.account, slot, day); err != nil {
		return false, err
	}
	if kept == 0 {
		return false, nil
	}
	if _, err := s.Enqueue(ctx, Notice{GroupID: w.group, AccountID: w.account, Category: "digest", RecordRef: strconv.Itoa(kept), Priority: Normal, Preview: p.PreviewLevel}); err != nil {
		return false, err
	}
	return true, nil
}

func (s *Service) settle(ctx context.Context, w waiting, state string, now time.Time) error {
	_, err := s.DB.ExecContext(ctx, `UPDATE digest_queue SET state = ?, settled_at = ? WHERE group_id = ? AND account_id = ? AND state = 'waiting'`, state, stamp(now), w.group, w.account)
	return err
}
