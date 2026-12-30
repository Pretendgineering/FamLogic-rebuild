package screenid

import (
	"errors"
	"testing"
	"time"
)

func TestTheParentPINIsPerGroupHashedAndValidated(t *testing.T) {
	e := setup(t)
	if on, _ := e.s.HasParentPIN(e.ctx, e.group); on {
		t.Fatal("none to start with")
	}
	for _, bad := range []string{"", "123", "12a4", "1234", "0000"} {
		if err := e.s.SetParentPIN(e.ctx, e.group, e.jules, bad); !errors.Is(err, ErrBad) {
			t.Fatalf("accepted %q: %v", bad, err)
		}
	}
	if err := e.s.CheckParentPIN(e.ctx, e.group, e.mo, "2580"); !errors.Is(err, ErrWrong) {
		t.Fatalf("a group with none looks like a wrong PIN: %v", err)
	}
	if err := e.s.SetParentPIN(e.ctx, e.group, e.jules, "2580"); err != nil {
		t.Fatal(err)
	}
	var stored []byte
	_ = e.s.DB.QueryRow(`SELECT hash FROM parent_pins WHERE group_id = ?`, e.group).Scan(&stored)
	if len(stored) == 0 || string(stored) == "2580" {
		t.Fatalf("kept in the clear: %q", stored)
	}
	if err := e.s.CheckParentPIN(e.ctx, e.group, e.mo, "2580"); err != nil {
		t.Fatalf("the right PIN: %v", err)
	}
	// Another group has its own, and this one does not open it.
	if err := e.s.CheckParentPIN(e.ctx, e.other, e.other, "2580"); !errors.Is(err, ErrWrong) {
		t.Fatalf("another group: %v", err)
	}
	if err := e.s.ClearParentPIN(e.ctx, e.group); err != nil {
		t.Fatal(err)
	}
	if err := e.s.CheckParentPIN(e.ctx, e.group, e.mo, "2580"); !errors.Is(err, ErrWrong) {
		t.Fatalf("cleared: %v", err)
	}
}

func TestWrongParentPINsLockTheMemberOutEvenForTheRightOne(t *testing.T) {
	e := setup(t)
	if err := e.s.SetParentPIN(e.ctx, e.group, e.jules, "2580"); err != nil {
		t.Fatal(err)
	}
	for i := 0; i < MaxWrong; i++ {
		if err := e.s.CheckParentPIN(e.ctx, e.group, e.mo, "9999"); !errors.Is(err, ErrWrong) {
			t.Fatalf("try %d: %v", i, err)
		}
	}
	if err := e.s.CheckParentPIN(e.ctx, e.group, e.mo, "2580"); !errors.Is(err, ErrLocked) {
		t.Fatalf("locked, even for the right PIN: %v", err)
	}
	// Someone else is not locked by it.
	if err := e.s.CheckParentPIN(e.ctx, e.group, e.jules, "2580"); err != nil {
		t.Fatalf("another member: %v", err)
	}
	*e.now = e.now.Add(LockFor + time.Second)
	if err := e.s.CheckParentPIN(e.ctx, e.group, e.mo, "2580"); err != nil {
		t.Fatalf("after the lock ends: %v", err)
	}
}

func TestARightParentPINClearsTheCountAndANewPINResetsEveryone(t *testing.T) {
	e := setup(t)
	_ = e.s.SetParentPIN(e.ctx, e.group, e.jules, "2580")
	for i := 0; i < MaxWrong-1; i++ {
		_ = e.s.CheckParentPIN(e.ctx, e.group, e.mo, "9999")
	}
	if err := e.s.CheckParentPIN(e.ctx, e.group, e.mo, "2580"); err != nil {
		t.Fatal(err)
	}
	for i := 0; i < MaxWrong-1; i++ {
		if err := e.s.CheckParentPIN(e.ctx, e.group, e.mo, "9999"); !errors.Is(err, ErrWrong) {
			t.Fatalf("a right PIN started the count again: %v", err)
		}
	}
	_ = e.s.SetParentPIN(e.ctx, e.group, e.jules, "1357")
	var n int
	_ = e.s.DB.QueryRow(`SELECT COUNT(*) FROM parent_pin_tries WHERE group_id = ?`, e.group).Scan(&n)
	if n != 0 {
		t.Fatalf("a new PIN clears the counts: %d", n)
	}
}
