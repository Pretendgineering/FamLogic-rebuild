// Package privacycheck is the optional yearly privacy check-up (spec 06F, IDEA-320). It collects, in plain words, who can see
// what about the person asking, from the modules that hold those choices, so they can look it over and change anything where
// it lives. It keeps only when each person last finished it.
package privacycheck

import (
	"context"
	"database/sql"
	"errors"
	"time"

	"github.com/pretendgineering/famlogic/server/internal/records"
)

// Every is how long a finished check-up counts before the next is due.
const Every = 365 * 24 * time.Hour

// Item is one plain line, with the screen where it can be changed.
type Item struct {
	Text string `json:"text"`
	// Where names the screen that changes it, or is empty.
	Where string `json:"where,omitempty"`
}

// Section is one area of what a person shares.
type Section struct {
	ID    string `json:"id"`
	Title string `json:"title"`
	Items []Item `json:"items"`
}

// Provider reads one module's part of the picture for one person. It must only report what that person may already see.
type Provider func(ctx context.Context, a records.Actor, member string) ([]Section, error)

// CheckUp is what a person sees.
type CheckUp struct {
	Sections []Section `json:"sections"`
	// LastDoneAt is empty when they have never finished one.
	LastDoneAt string `json:"lastDoneAt"`
	// Due is true when none was finished in the last year.
	Due bool `json:"due"`
}

// Service builds check-ups.
type Service struct {
	DB        *sql.DB
	Providers []Provider
	Now       func() time.Time
}

func (s *Service) now() time.Time {
	if s.Now != nil {
		return s.Now()
	}
	return time.Now()
}

var ErrNotFound = errors.New("privacycheck: no such member")

func (s *Service) member(ctx context.Context, a records.Actor) (string, error) {
	var id string
	err := s.DB.QueryRowContext(ctx, `SELECT id FROM memberships WHERE group_id = ? AND account_id = ? AND removed_at IS NULL`, a.GroupID, a.AccountID).Scan(&id)
	if errors.Is(err, sql.ErrNoRows) {
		return "", ErrNotFound
	}
	return id, err
}

// Get builds my check-up from the modules, fresh each time.
func (s *Service) Get(ctx context.Context, a records.Actor) (CheckUp, error) {
	me, err := s.member(ctx, a)
	if err != nil {
		return CheckUp{}, err
	}
	out := CheckUp{Sections: []Section{}}
	for _, p := range s.Providers {
		secs, err := p(ctx, a, me)
		if err != nil {
			return CheckUp{}, err
		}
		for _, sec := range secs {
			if len(sec.Items) > 0 {
				out.Sections = append(out.Sections, sec)
			}
		}
	}
	var last string
	err = s.DB.QueryRowContext(ctx, `SELECT last_done_at FROM privacy_checkups WHERE membership_id = ?`, me).Scan(&last)
	if err != nil && !errors.Is(err, sql.ErrNoRows) {
		return CheckUp{}, err
	}
	out.LastDoneAt = last
	if last == "" {
		out.Due = true
	} else if t, err := time.Parse(time.RFC3339, last); err != nil || s.now().Sub(t) >= Every {
		out.Due = true
	}
	return out, nil
}

// Done records that I have been through it, so it is not offered again for a year.
func (s *Service) Done(ctx context.Context, a records.Actor) (CheckUp, error) {
	me, err := s.member(ctx, a)
	if err != nil {
		return CheckUp{}, err
	}
	now := s.now().UTC().Format(time.RFC3339)
	if _, err := s.DB.ExecContext(ctx, `INSERT INTO privacy_checkups (membership_id, group_id, last_done_at) VALUES (?, ?, ?)
		ON CONFLICT (membership_id) DO UPDATE SET last_done_at = excluded.last_done_at`, me, a.GroupID, now); err != nil {
		return CheckUp{}, err
	}
	return s.Get(ctx, a)
}
