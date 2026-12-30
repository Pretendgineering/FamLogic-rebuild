package rewards

import (
	"context"
	"database/sql"
	"errors"
)

// Goal is the one reward a person is saving toward, with progress against their own balance. It moves no stars.
type Goal struct {
	ItemID  string `json:"itemId"`
	Title   string `json:"title"`
	Cost    int    `json:"cost"`
	Saved   int    `json:"saved"` // the balance counted toward it, never more than the cost
	Percent int    `json:"percent"`
	Reached bool   `json:"reached"`
	Earmark bool   `json:"earmark"`
}

// Goal returns my goal, or false when I have none. A reward that was retired no longer counts as a goal.
func (s *Service) Goal(ctx context.Context, a Actor) (Goal, bool, error) {
	me, err := s.membership(ctx, a)
	if err != nil {
		return Goal{}, false, err
	}
	if ok, err := s.may(ctx, a, "request"); err != nil {
		return Goal{}, false, err
	} else if !ok {
		return Goal{}, false, ErrNotAllowed
	}
	return goalOf(ctx, s.DB, me, a.GroupID)
}

type queryer interface {
	QueryRowContext(ctx context.Context, q string, args ...any) *sql.Row
}

func goalOf(ctx context.Context, q queryer, me, group string) (Goal, bool, error) {
	var g Goal
	var earmark int
	var retired sql.NullString
	err := q.QueryRowContext(ctx, `SELECT c.id, c.title, c.cost, c.retired_at, g.earmark, COALESCE((SELECT balance FROM star_accounts WHERE member_id = g.member_id), 0)
		FROM star_goals g JOIN reward_catalog c ON c.id = g.item_id WHERE g.member_id = ? AND g.group_id = ?`, me, group).Scan(&g.ItemID, &g.Title, &g.Cost, &retired, &earmark, &g.Saved)
	if errors.Is(err, sql.ErrNoRows) || retired.Valid {
		return Goal{}, false, nil
	}
	if err != nil {
		return Goal{}, false, err
	}
	g.Earmark = earmark == 1
	balance := g.Saved
	if g.Saved > g.Cost {
		g.Saved = g.Cost
	}
	if g.Saved < 0 {
		g.Saved = 0
	}
	if g.Cost > 0 {
		g.Percent = g.Saved * 100 / g.Cost
	}
	g.Reached = balance >= g.Cost
	return g, true, nil
}

// SetGoal chooses the reward I am saving toward, replacing any earlier one. Only for myself, and only from the catalog.
func (s *Service) SetGoal(ctx context.Context, a Actor, itemID string, earmark bool) (Goal, error) {
	me, err := s.membership(ctx, a)
	if err != nil {
		return Goal{}, err
	}
	if ok, err := s.may(ctx, a, "request"); err != nil {
		return Goal{}, err
	} else if !ok {
		return Goal{}, ErrNotAllowed
	}
	var retired sql.NullString
	if err := s.DB.QueryRowContext(ctx, `SELECT retired_at FROM reward_catalog WHERE id = ? AND group_id = ?`, itemID, a.GroupID).Scan(&retired); errors.Is(err, sql.ErrNoRows) || retired.Valid {
		return Goal{}, ErrNotFound
	} else if err != nil {
		return Goal{}, err
	}
	e := 0
	if earmark {
		e = 1
	}
	if _, err := s.DB.ExecContext(ctx, `INSERT INTO star_goals (member_id, group_id, item_id, earmark, created_at) VALUES (?, ?, ?, ?, ?)
		ON CONFLICT(member_id) DO UPDATE SET item_id = excluded.item_id, earmark = excluded.earmark`, me, a.GroupID, itemID, e, ts(s.now())); err != nil {
		return Goal{}, err
	}
	g, _, err := goalOf(ctx, s.DB, me, a.GroupID)
	return g, err
}

// ClearGoal stops saving toward anything.
func (s *Service) ClearGoal(ctx context.Context, a Actor) error {
	me, err := s.membership(ctx, a)
	if err != nil {
		return err
	}
	if ok, err := s.may(ctx, a, "request"); err != nil {
		return err
	} else if !ok {
		return ErrNotAllowed
	}
	_, err = s.DB.ExecContext(ctx, `DELETE FROM star_goals WHERE member_id = ? AND group_id = ?`, me, a.GroupID)
	return err
}
