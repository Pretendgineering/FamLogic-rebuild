package tasks

import (
	"context"
	"database/sql"
	"encoding/json"
	"errors"
	"fmt"
	"strings"
	"time"

	"github.com/pretendgineering/famlogic/server/internal/jobs"
)

// ResetJobKind names the handler that starts a fresh round of a recurring checklist (06V, IDEA-109).
const ResetJobKind = "checklist.reset"

func resetKey(taskID string) string { return "checklist-reset|" + taskID }

// ResetInput says when a checklist starts again. Rule and Start are an RFC 5545 schedule and its first local time, the same
// shape routines use. OnlyKinds and ExceptKinds hold a scheduled reset back on days whose kind does not fit.
type ResetInput struct {
	Rule, Start, Zone      string
	OnlyKinds, ExceptKinds []string
	CarryOver              bool
}

// Reset is a checklist's reset settings and where its current round stands.
type Reset struct {
	TaskID                 string
	Rule, Start, Zone      string
	OnlyKinds, ExceptKinds []string
	CarryOver              bool
	Round                  int
	RoundStarted           string
	// Carried is how many steps were left undone when the last round ended, when carry-over is on.
	Carried int
}

// Round is one finished round of a recurring checklist.
type Round struct {
	Round                   int
	StartedAt, EndedAt, How string
	Done, Total             int
	Items                   []Item
}

func (s *Service) needEditList(ctx context.Context, a Actor, id string) (Task, string, error) {
	me, err := s.membership(ctx, a)
	if err != nil {
		return Task{}, "", err
	}
	t, err := s.Get(ctx, a, id)
	if err != nil {
		return Task{}, "", err
	}
	if t.Kind != KindChecklist {
		return Task{}, "", fmt.Errorf("%w: only a checklist can start again on a schedule", ErrBad)
	}
	if t.Owner != me {
		if ok, err := s.Allow(ctx, a.AccountID, a.GroupID, Family, "edit_shared"); err != nil || !ok {
			if err != nil {
				return Task{}, "", err
			}
			return Task{}, "", ErrNotAllowed
		}
	}
	return t, me, nil
}

// SetReset makes a checklist start a fresh round on a schedule. Finished rounds, assignments, categories and
// instructions are kept; only the ticks are cleared. A checklist without a reset behaves exactly as before.
func (s *Service) SetReset(ctx context.Context, a Actor, id string, in ResetInput) (Reset, error) {
	if s.Jobs == nil {
		return Reset{}, fmt.Errorf("%w: resets are not available here", ErrBad)
	}
	if _, _, err := s.needEditList(ctx, a, id); err != nil {
		return Reset{}, err
	}
	in.Rule, in.Start, in.Zone = strings.TrimSpace(in.Rule), strings.TrimSpace(in.Start), strings.TrimSpace(in.Zone)
	if in.Rule == "" || in.Start == "" {
		return Reset{}, fmt.Errorf("%w: say when it starts again", ErrBad)
	}
	if in.Zone == "" {
		in.Zone = "UTC"
	}
	for _, k := range append(append([]string(nil), in.OnlyKinds...), in.ExceptKinds...) {
		var known int
		if err := s.DB.QueryRowContext(ctx, `SELECT COUNT(*) FROM day_profiles WHERE id = ? AND group_id = ? AND retired_at IS NULL`, k, a.GroupID).Scan(&known); err != nil || known != 1 {
			return Reset{}, fmt.Errorf("%w: unknown kind of day", ErrBad)
		}
	}
	payload, _ := json.Marshal(map[string]string{"taskId": id})
	if err := s.Jobs.Put(ctx, jobs.Source{Key: resetKey(id), GroupID: a.GroupID, Kind: ResetJobKind, Start: in.Start, Zone: in.Zone,
		Rule: in.Rule, CatchUp: jobs.RunOnce, Grace: 6 * time.Hour, Payload: payload}); err != nil {
		if errors.Is(err, jobs.ErrBad) {
			return Reset{}, fmt.Errorf("%w: %v", ErrBad, err)
		}
		return Reset{}, err
	}
	only, _ := json.Marshal(nonNilStrings(in.OnlyKinds))
	except, _ := json.Marshal(nonNilStrings(in.ExceptKinds))
	co := 0
	if in.CarryOver {
		co = 1
	}
	now := s.now().UTC().Format(time.RFC3339)
	if _, err := s.DB.ExecContext(ctx, `INSERT INTO checklist_resets (task_id, group_id, set_by, rule, start_local, zone, only_kinds, except_kinds, carry_over, round, round_started, updated_at)
		VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 1, ?, ?)
		ON CONFLICT (task_id) DO UPDATE SET set_by = excluded.set_by, rule = excluded.rule, start_local = excluded.start_local, zone = excluded.zone,
			only_kinds = excluded.only_kinds, except_kinds = excluded.except_kinds, carry_over = excluded.carry_over, updated_at = excluded.updated_at`,
		id, a.GroupID, a.AccountID, in.Rule, in.Start, in.Zone, string(only), string(except), co, now, now); err != nil {
		return Reset{}, err
	}
	return s.GetReset(ctx, a, id)
}

func nonNilStrings(l []string) []string {
	if l == nil {
		return []string{}
	}
	return l
}

// ClearReset stops a checklist starting again by itself. Its finished rounds stay.
func (s *Service) ClearReset(ctx context.Context, a Actor, id string) error {
	if _, _, err := s.needEditList(ctx, a, id); err != nil {
		return err
	}
	if s.Jobs != nil {
		if err := s.Jobs.Delete(ctx, resetKey(id)); err != nil {
			return err
		}
	}
	_, err := s.DB.ExecContext(ctx, `DELETE FROM checklist_resets WHERE task_id = ? AND group_id = ?`, id, a.GroupID)
	return err
}

type resetRow struct {
	Reset
	group, setBy string
	lastKey      string
}

func (s *Service) loadReset(ctx context.Context, id string) (resetRow, error) {
	var r resetRow
	var only, except string
	var co int
	err := s.DB.QueryRowContext(ctx, `SELECT task_id, group_id, set_by, rule, start_local, zone, only_kinds, except_kinds, carry_over, round, round_started, last_key, carried
		FROM checklist_resets WHERE task_id = ?`, id).Scan(&r.TaskID, &r.group, &r.setBy, &r.Rule, &r.Start, &r.Zone, &only, &except, &co, &r.Round, &r.RoundStarted, &r.lastKey, &r.Carried)
	if errors.Is(err, sql.ErrNoRows) {
		return r, ErrNotFound
	}
	if err != nil {
		return r, err
	}
	_ = json.Unmarshal([]byte(only), &r.OnlyKinds)
	_ = json.Unmarshal([]byte(except), &r.ExceptKinds)
	r.OnlyKinds, r.ExceptKinds, r.CarryOver = nonNilStrings(r.OnlyKinds), nonNilStrings(r.ExceptKinds), co == 1
	return r, nil
}

// GetReset returns a checklist's reset settings, or ErrNotFound when it has none. Anyone who can see the checklist may read them.
func (s *Service) GetReset(ctx context.Context, a Actor, id string) (Reset, error) {
	if _, err := s.Get(ctx, a, id); err != nil {
		return Reset{}, err
	}
	r, err := s.loadReset(ctx, id)
	if err != nil {
		return Reset{}, err
	}
	if r.group != a.GroupID {
		return Reset{}, ErrNotFound
	}
	return r.Reset, nil
}

// Rounds lists the finished rounds of a checklist, newest first.
func (s *Service) Rounds(ctx context.Context, a Actor, id string) ([]Round, error) {
	if _, err := s.Get(ctx, a, id); err != nil {
		return nil, err
	}
	rows, err := s.DB.QueryContext(ctx, `SELECT round, started_at, ended_at, how, done, total, items FROM checklist_rounds WHERE task_id = ? AND group_id = ? ORDER BY round DESC`, id, a.GroupID)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	out := []Round{}
	for rows.Next() {
		var r Round
		var items string
		if err := rows.Scan(&r.Round, &r.StartedAt, &r.EndedAt, &r.How, &r.Done, &r.Total, &items); err != nil {
			return nil, err
		}
		_ = json.Unmarshal([]byte(items), &r.Items)
		out = append(out, r)
	}
	return out, rows.Err()
}

// ResetNow starts a fresh round now, the early manual reset. It needs the same right as editing the list.
func (s *Service) ResetNow(ctx context.Context, a Actor, id string) (Task, error) {
	if _, _, err := s.needEditList(ctx, a, id); err != nil {
		return Task{}, err
	}
	r, err := s.loadReset(ctx, id)
	if errors.Is(err, ErrNotFound) {
		r = resetRow{Reset: Reset{TaskID: id, Round: 1, RoundStarted: s.now().UTC().Format(time.RFC3339)}, group: a.GroupID, setBy: a.AccountID}
		if _, err := s.DB.ExecContext(ctx, `INSERT INTO checklist_resets (task_id, group_id, set_by, rule, start_local, zone, round, round_started, updated_at)
			VALUES (?, ?, ?, '', '', 'UTC', 1, ?, ?)`, id, a.GroupID, a.AccountID, r.RoundStarted, r.RoundStarted); err != nil {
			return Task{}, err
		}
	} else if err != nil {
		return Task{}, err
	}
	if r.group != a.GroupID {
		return Task{}, ErrNotFound
	}
	key := "manual|" + s.now().UTC().Format(time.RFC3339Nano)
	if err := s.roll(ctx, r, key, "manual", Actor{AccountID: a.AccountID, GroupID: a.GroupID}); err != nil {
		return Task{}, err
	}
	return s.Get(ctx, a, id)
}

// handleReset runs when a scheduled reset comes due.
func (s *Service) handleReset(ctx context.Context, run jobs.Run) error {
	var p struct {
		TaskID string `json:"taskId"`
	}
	if err := json.Unmarshal(run.Payload, &p); err != nil || p.TaskID == "" {
		return nil
	}
	r, err := s.loadReset(ctx, p.TaskID)
	if errors.Is(err, ErrNotFound) {
		return nil
	}
	if err != nil {
		return err
	}
	var gone sql.NullString
	if err := s.DB.QueryRowContext(ctx, `SELECT deleted_at FROM records WHERE id = ?`, p.TaskID).Scan(&gone); err != nil || gone.Valid {
		return nil // deleted or missing: nothing to start again
	}
	if r.lastKey == run.Key() {
		return nil // a retry of one already done
	}
	if !s.followsDay(ctx, r, run.OccurrenceKey) {
		return nil
	}
	return s.roll(ctx, r, run.Key(), "schedule", Actor{AccountID: r.setBy, GroupID: r.group})
}

// followsDay says whether the kind of day on the occurrence's date lets this reset run. With no limits it always does, and a failure
// to find the kind of day lets it run, so a broken lookup never leaves a list stuck.
func (s *Service) followsDay(ctx context.Context, r resetRow, occurrenceKey string) bool {
	if len(r.OnlyKinds) == 0 && len(r.ExceptKinds) == 0 {
		return true
	}
	if s.Kind == nil {
		return true
	}
	var member string
	if err := s.DB.QueryRowContext(ctx, `SELECT id FROM memberships WHERE group_id = ? AND account_id = ? AND removed_at IS NULL`, r.group, r.setBy).Scan(&member); err != nil {
		return true
	}
	date := occurrenceKey
	if i := strings.IndexByte(date, 'T'); i > 0 {
		date = date[:i]
	}
	kind, _, err := s.Kind(ctx, r.group, member, date)
	if err != nil || kind == "" {
		return len(r.OnlyKinds) == 0
	}
	for _, k := range r.ExceptKinds {
		if k == kind {
			return false
		}
	}
	if len(r.OnlyKinds) == 0 {
		return true
	}
	for _, k := range r.OnlyKinds {
		if k == kind {
			return true
		}
	}
	return false
}

// roll ends the current round and starts the next. The finished round is written first and by its number, so a retry after a
// crash finds it already there; the round only moves on once the ticks are cleared, and only once per key.
func (s *Service) roll(ctx context.Context, r resetRow, key, how string, actor Actor) error {
	t, err := s.Get(ctx, actor, r.TaskID)
	if err != nil {
		if errors.Is(err, ErrNotFound) || errors.Is(err, ErrNotAllowed) {
			return nil // the person who set it up can no longer reach the list: it is left as it is
		}
		return err
	}
	done := 0
	for _, it := range t.Items {
		if it.Done {
			done++
		}
	}
	items, _ := json.Marshal(t.Items)
	now := s.now().UTC().Format(time.RFC3339)
	if _, err := s.DB.ExecContext(ctx, `INSERT OR IGNORE INTO checklist_rounds (task_id, round, group_id, started_at, ended_at, how, done, total, items)
		VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)`, r.TaskID, r.Round, r.group, r.RoundStarted, now, how, done, len(t.Items), string(items)); err != nil {
		return err
	}
	if done > 0 {
		if _, err := s.UncheckAll(ctx, actor, r.TaskID, t.Revision, "reset|"+key); err != nil {
			return err
		}
	}
	carried := 0
	if r.CarryOver {
		carried = len(t.Items) - done
	}
	_, err = s.DB.ExecContext(ctx, `UPDATE checklist_resets SET round = round + 1, round_started = ?, last_key = ?, carried = ?, updated_at = ?
		WHERE task_id = ? AND round = ? AND last_key != ?`, now, key, carried, now, r.TaskID, r.Round, key)
	return err
}
