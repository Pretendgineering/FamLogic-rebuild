package displays

import (
	"context"
	"database/sql"
	"errors"
	"time"

	"github.com/pretendgineering/famlogic/server/internal/records"
)

// JoinCode is the group invitation a screen is showing as a QR code (spec 06AX, IDEA-324).
type JoinCode struct {
	Token     string
	ExpiresAt time.Time
}

// SetJoinCode remembers which invitation one of the group's screens shows, replacing any earlier one.
// It returns the earlier invitation's id, if there was one, so the caller can cancel it. The caller has
// already made the invitation, which only a Group Admin can do; this checks the screen is the group's.
func (s *Service) SetJoinCode(ctx context.Context, a records.Actor, displayID, invitationID, token string) (previous string, err error) {
	if _, err := s.member(ctx, a); err != nil {
		return "", err
	}
	tx, err := s.DB.BeginTx(ctx, nil)
	if err != nil {
		return "", err
	}
	defer tx.Rollback()
	var n int
	if err := tx.QueryRowContext(ctx, `SELECT COUNT(*) FROM displays WHERE id = ? AND group_id = ? AND retired_at IS NULL`, displayID, a.GroupID).Scan(&n); err != nil {
		return "", err
	}
	if n != 1 {
		return "", ErrNotFound
	}
	err = tx.QueryRowContext(ctx, `SELECT invitation_id FROM display_join_codes WHERE display_id = ?`, displayID).Scan(&previous)
	if err != nil && !errors.Is(err, sql.ErrNoRows) {
		return "", err
	}
	if _, err := tx.ExecContext(ctx, `INSERT INTO display_join_codes (display_id, invitation_id, token, created_at) VALUES (?, ?, ?, ?)
		ON CONFLICT (display_id) DO UPDATE SET invitation_id = excluded.invitation_id, token = excluded.token, created_at = excluded.created_at`,
		displayID, invitationID, token, s.now().UTC().Format(time.RFC3339Nano)); err != nil {
		return "", err
	}
	return previous, tx.Commit()
}

// ClearJoinCode stops one of the group's screens showing a code and returns the invitation it showed.
func (s *Service) ClearJoinCode(ctx context.Context, a records.Actor, displayID string) (invitationID string, err error) {
	if _, err := s.member(ctx, a); err != nil {
		return "", err
	}
	err = s.DB.QueryRowContext(ctx, `DELETE FROM display_join_codes WHERE display_id = ? AND display_id IN (SELECT id FROM displays WHERE group_id = ?) RETURNING invitation_id`, displayID, a.GroupID).Scan(&invitationID)
	if errors.Is(err, sql.ErrNoRows) {
		return "", ErrNotFound
	}
	return invitationID, err
}

// ScreenJoinCode is what a screen shows: its invitation while that is still waiting to be used. Once it is
// used, expired or cancelled the row is removed and the screen is told there is none.
func (s *Service) ScreenJoinCode(ctx context.Context, displayID string) (JoinCode, bool, error) {
	var token, exp string
	err := s.DB.QueryRowContext(ctx, `SELECT c.token, i.expires_at FROM display_join_codes c JOIN invitations i ON i.id = c.invitation_id
		WHERE c.display_id = ? AND i.accepted_at IS NULL AND i.revoked_at IS NULL AND i.expires_at > ?`,
		displayID, s.now().UTC().Format(time.RFC3339Nano)).Scan(&token, &exp)
	if errors.Is(err, sql.ErrNoRows) {
		_, derr := s.DB.ExecContext(ctx, `DELETE FROM display_join_codes WHERE display_id = ?`, displayID)
		return JoinCode{}, false, derr
	}
	if err != nil {
		return JoinCode{}, false, err
	}
	t, _ := time.Parse(time.RFC3339Nano, exp)
	return JoinCode{Token: token, ExpiresAt: t}, true, nil
}
