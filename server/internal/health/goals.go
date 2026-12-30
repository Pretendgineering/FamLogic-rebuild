package health

import (
	"context"
	"fmt"
	"strings"

	"github.com/pretendgineering/famlogic/server/internal/ids"
	"github.com/pretendgineering/famlogic/server/internal/records"
)

const typeGoal = "goal"

// Kinds of goal: a day's water and a night's sleep.
const (
	GoalWater = "water"
	GoalSleep = "sleep"
)

// Goal is a figure the person chose to aim for. It is theirs alone, kept like their other entries, and it
// only sits beside their trend: nothing is said about whether it is a good goal, and nobody else is told.
// Sleep goals are in hours; a water goal keeps the unit the person typed.
type Goal struct {
	ID       string
	Revision int
	Kind     string
	Target   string // as typed
	Number   float64
	Unit     string
}

func goalOf(r records.Record) Goal {
	return Goal{ID: r.ID, Revision: r.Revision, Kind: str(r.Payload, "kind"), Target: str(r.Payload, "target"), Number: num(r.Payload, "number"), Unit: str(r.Payload, "unit")}
}

// Goals returns the actor's own goals, water first.
func (s *Service) Goals(ctx context.Context, a Actor) ([]Goal, error) {
	if err := s.may(ctx, a, "view"); err != nil {
		return nil, err
	}
	me, err := s.Records.MembershipOf(ctx, a)
	if err != nil {
		return nil, ErrNotFound
	}
	recs, err := s.Records.List(ctx, a, Family)
	if err != nil {
		return nil, err
	}
	out := []Goal{}
	for _, r := range recs {
		if r.OwnerID == me && str(r.Payload, "type") == typeGoal {
			out = append(out, goalOf(r))
		}
	}
	if len(out) == 2 && out[0].Kind == GoalSleep {
		out[0], out[1] = out[1], out[0]
	}
	return out, nil
}

// SetGoal keeps the actor's goal of one kind, replacing the one they had.
func (s *Service) SetGoal(ctx context.Context, a Actor, kind, target, unit string) (Goal, error) {
	if err := s.may(ctx, a, "create_personal"); err != nil {
		return Goal{}, err
	}
	if kind != GoalWater && kind != GoalSleep {
		return Goal{}, fmt.Errorf("%w: a goal is for water or sleep", ErrBad)
	}
	target, unit = strings.TrimSpace(target), strings.TrimSpace(unit)
	n, ok := parseFigure(target)
	if !ok || n <= 0 || !text(target, 20) {
		return Goal{}, fmt.Errorf("%w: type a number above zero", ErrBad)
	}
	if kind == GoalSleep {
		unit = "hours"
		if n > 24 {
			return Goal{}, fmt.Errorf("%w: a night is up to 24 hours", ErrBad)
		}
	} else if unit == "" || !text(unit, 20) {
		return Goal{}, fmt.Errorf("%w: give the unit, in up to 20 characters", ErrBad)
	}
	payload := map[string]any{"type": typeGoal, "kind": kind, "target": target, "number": n, "unit": unit}
	have, err := s.Goals(ctx, a)
	if err != nil {
		return Goal{}, err
	}
	for _, g := range have {
		if g.Kind == kind {
			res, err := s.Records.Update(ctx, a, g.ID, g.Revision, payload, ids.New("hg", s.now()))
			if err != nil {
				return Goal{}, err
			}
			return goalOf(res.Record), nil
		}
	}
	res, err := s.Records.Create(ctx, a, s.privately(records.CreateInput{Payload: payload, ChangeID: ids.New("hg", s.now())}))
	if err != nil {
		return Goal{}, err
	}
	return goalOf(res.Record), nil
}

// ClearGoal removes the actor's goal of one kind. Clearing one they never set is not an error.
func (s *Service) ClearGoal(ctx context.Context, a Actor, kind string) error {
	if err := s.may(ctx, a, "delete_own"); err != nil {
		return err
	}
	have, err := s.Goals(ctx, a)
	if err != nil {
		return err
	}
	for _, g := range have {
		if g.Kind == kind {
			return s.Records.Delete(ctx, a, g.ID)
		}
	}
	return nil
}
