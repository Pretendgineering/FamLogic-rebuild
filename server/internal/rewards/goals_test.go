package rewards

import (
	"errors"
	"testing"
)

func TestASavingsGoalShowsProgressAndMovesNoStars(t *testing.T) {
	f, ctx := newFx(t)
	f.earn(t, f.caseyMem, "k1", 4)
	bike, _ := f.s.AddItem(ctx, f.jules, "New bike light", 10, ApprovalNone)
	if _, ok, err := f.s.Goal(ctx, f.casey); err != nil || ok {
		t.Fatalf("no goal at first: %v %v", ok, err)
	}
	g, err := f.s.SetGoal(ctx, f.casey, bike.ID, false)
	if err != nil || g.Saved != 4 || g.Percent != 40 || g.Reached || g.Cost != 10 || g.Title != "New bike light" {
		t.Fatalf("progress: %+v %v", g, err)
	}
	if b := f.balance(t, f.casey, ""); b != 4 {
		t.Fatalf("a goal is a label, not a second balance: %d", b)
	}
	f.earn(t, f.caseyMem, "k2", 9)
	if g, _, _ := f.s.Goal(ctx, f.casey); g.Saved != 10 || g.Percent != 100 || !g.Reached {
		t.Fatalf("reached, and never more than the cost: %+v", g)
	}
	if _, err := f.s.SetGoal(ctx, f.casey, "no-such", false); !errors.Is(err, ErrNotFound) {
		t.Fatalf("only a reward in the catalog: %v", err)
	}
	if _, ok, _ := f.s.Goal(ctx, f.robin); ok {
		t.Fatal("one person's goal is not another's")
	}
	if err := f.s.RetireItem(ctx, f.jules, bike.ID); err != nil {
		t.Fatal(err)
	}
	if _, ok, _ := f.s.Goal(ctx, f.casey); ok {
		t.Fatal("a retired reward is no longer a goal")
	}
}

func TestEarmarkedStarsNeedAnAdultToSpendOnSomethingElseAndTheGoalRewardIsNeverHeldBack(t *testing.T) {
	f, ctx := newFx(t)
	f.earn(t, f.caseyMem, "k1", 12)
	big, _ := f.s.AddItem(ctx, f.jules, "Bike light", 10, ApprovalNone)
	small, _ := f.s.AddItem(ctx, f.jules, "Sticker", 3, ApprovalNone)
	if _, err := f.s.SetGoal(ctx, f.casey, big.ID, true); err != nil {
		t.Fatal(err)
	}
	// 12 stars, a goal of 10 earmarked: a 3 star sticker would dip into the earmark, so an adult decides.
	r, err := f.s.Redeem(ctx, f.casey, small.ID, "s1")
	if err != nil || r.Status != StatusPending {
		t.Fatalf("spending earmarked stars waits: %+v %v", r, err)
	}
	if b := f.balance(t, f.casey, ""); b != 12 {
		t.Fatalf("nothing spent while it waits: %d", b)
	}
	if ok, err := f.s.Approve(ctx, f.robin, r.ID); err != nil || ok.Status != StatusApproved {
		t.Fatalf("an adult can say yes: %+v %v", ok, err)
	}
	// The goal reward itself is never held back, and asking for it finishes the goal.
	f.earn(t, f.caseyMem, "k2", 20)
	r2, err := f.s.Redeem(ctx, f.casey, big.ID, "b1")
	if err != nil || r2.Status != StatusApproved {
		t.Fatalf("the goal reward goes through: %+v %v", r2, err)
	}
	if _, ok, _ := f.s.Goal(ctx, f.casey); ok {
		t.Fatal("asking for it finishes the goal")
	}
	// Without the earmark, nothing is held back.
	f.earn(t, f.caseyMem, "k3", 5)
	if _, err := f.s.SetGoal(ctx, f.casey, big.ID, false); err != nil {
		t.Fatal(err)
	}
	if r3, err := f.s.Redeem(ctx, f.casey, small.ID, "s2"); err != nil || r3.Status != StatusApproved {
		t.Fatalf("no earmark, no hold: %+v %v", r3, err)
	}
}
