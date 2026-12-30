package screenid

import (
	"context"
	"crypto/rand"
	"crypto/subtle"
	"database/sql"
	"errors"
	"fmt"
	"time"
)

// The parent PIN is one PIN per group, set by a Group Admin, that a grown-up types on a child's device or a shared
// screen to unlock its settings. It is hashed like any PIN. Wrong tries are counted per member and lock that member
// out for a few minutes, so a child holding the device cannot guess it. It opens nothing on the server by itself:
// the server's own permissions still decide every action; this only gates settings kept on the device.

// SetParentPIN sets or replaces the group's parent PIN. Obvious ones are refused.
func (s *Service) SetParentPIN(ctx context.Context, groupID, setBy, pin string) error {
	if !validPIN(pin) || weak[pin] {
		return fmt.Errorf("%w, and not an obvious one such as 1234", ErrBad)
	}
	salt := make([]byte, 16)
	if _, err := rand.Read(salt); err != nil {
		return err
	}
	if _, err := s.DB.ExecContext(ctx, `INSERT INTO parent_pins (group_id, salt, hash, set_by, updated_at) VALUES (?, ?, ?, ?, ?)
		ON CONFLICT (group_id) DO UPDATE SET salt = excluded.salt, hash = excluded.hash, set_by = excluded.set_by, updated_at = excluded.updated_at`,
		groupID, salt, hash(pin, salt), setBy, s.now().Format(time.RFC3339)); err != nil {
		return err
	}
	// A new PIN starts everyone's count again.
	_, err := s.DB.ExecContext(ctx, `DELETE FROM parent_pin_tries WHERE group_id = ?`, groupID)
	return err
}

// ClearParentPIN removes the group's parent PIN.
func (s *Service) ClearParentPIN(ctx context.Context, groupID string) error {
	if _, err := s.DB.ExecContext(ctx, `DELETE FROM parent_pins WHERE group_id = ?`, groupID); err != nil {
		return err
	}
	_, err := s.DB.ExecContext(ctx, `DELETE FROM parent_pin_tries WHERE group_id = ?`, groupID)
	return err
}

// HasParentPIN says whether the group has one. It never returns the PIN.
func (s *Service) HasParentPIN(ctx context.Context, groupID string) (bool, error) {
	var n int
	err := s.DB.QueryRowContext(ctx, `SELECT COUNT(*) FROM parent_pins WHERE group_id = ?`, groupID).Scan(&n)
	return n == 1, err
}

// CheckParentPIN is nil when the PIN is right. A wrong PIN and a group with none look the same (ErrWrong), and
// after MaxWrong wrong tries the member is locked out for LockFor (ErrLocked), even for the right PIN.
func (s *Service) CheckParentPIN(ctx context.Context, groupID, membershipID, pin string) error {
	now := s.now()
	var until sql.NullString
	err := s.DB.QueryRowContext(ctx, `SELECT locked_until FROM parent_pin_tries WHERE group_id = ? AND membership_id = ?`, groupID, membershipID).Scan(&until)
	if err != nil && !errors.Is(err, sql.ErrNoRows) {
		return err
	}
	if until.Valid {
		if t, e := time.Parse(time.RFC3339, until.String); e == nil && now.Before(t) {
			return ErrLocked
		}
	}
	var salt, want []byte
	err = s.DB.QueryRowContext(ctx, `SELECT salt, hash FROM parent_pins WHERE group_id = ?`, groupID).Scan(&salt, &want)
	if errors.Is(err, sql.ErrNoRows) {
		return ErrWrong
	}
	if err != nil {
		return err
	}
	if validPIN(pin) && subtle.ConstantTimeCompare(hash(pin, salt), want) == 1 {
		_, err := s.DB.ExecContext(ctx, `DELETE FROM parent_pin_tries WHERE group_id = ? AND membership_id = ?`, groupID, membershipID)
		return err
	}
	var failures int
	_ = s.DB.QueryRowContext(ctx, `SELECT failures FROM parent_pin_tries WHERE group_id = ? AND membership_id = ?`, groupID, membershipID).Scan(&failures)
	failures++
	var lock any
	if failures >= MaxWrong {
		lock = now.Add(LockFor).Format(time.RFC3339)
		failures = 0
	}
	if _, err := s.DB.ExecContext(ctx, `INSERT INTO parent_pin_tries (group_id, membership_id, failures, locked_until) VALUES (?, ?, ?, ?)
		ON CONFLICT (group_id, membership_id) DO UPDATE SET failures = excluded.failures, locked_until = excluded.locked_until`, groupID, membershipID, failures, lock); err != nil {
		return err
	}
	return ErrWrong
}
