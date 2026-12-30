package maintenance

import (
	"context"
	"strings"

	"github.com/pretendgineering/famlogic/server/internal/records"
)

// CloseDoneReminders records the service when its reminder task has been ticked off, so the history shows the job
// whichever way it was done: logged on the asset, or completed as the reminder task. The service is dated the day the
// task was completed and is made as whoever made the rule, like the task itself. One already logged for that rule on or
// after that day is left alone, and a repeat never adds a second (the change id carries the task). It returns how many
// services it recorded.
func (s *Service) CloseDoneReminders(ctx context.Context, group string) (int, error) {
	recs, err := s.Records.ListUnfiltered(ctx, group, Family)
	if err != nil {
		return 0, err
	}
	made := 0
	for _, rr := range recs {
		if str(rr.Payload, "type") != typeRule {
			continue
		}
		rule := ruleOf(rr)
		rows, err := s.Records.DB.QueryContext(ctx, `SELECT record_id FROM record_changes WHERE change_id LIKE ? AND revision = 1`, "maint:"+rule.ID+":%")
		if err != nil {
			return made, err
		}
		var taskIDs []string
		for rows.Next() {
			var id string
			if err := rows.Scan(&id); err != nil {
				rows.Close()
				return made, err
			}
			taskIDs = append(taskIDs, id)
		}
		rows.Close()
		for _, tid := range taskIDs {
			t, err := s.Records.GetUnfiltered(ctx, group, tid)
			if err != nil || str(t.Payload, "status") != "done" {
				continue
			}
			doneOn := str(t.Payload, "completed_at")
			if len(doneOn) < 10 {
				continue
			}
			doneOn = doneOn[:10]
			already := false
			for _, sr := range recs {
				if str(sr.Payload, "type") == typeService && str(sr.Payload, "rule") == rule.ID && str(sr.Payload, "state") == StateDone && str(sr.Payload, "on") >= doneOn {
					already = true
					break
				}
			}
			if already {
				continue
			}
			var account string
			if err := s.Records.DB.QueryRowContext(ctx, `SELECT account_id FROM memberships WHERE id = ? AND group_id = ? AND removed_at IS NULL`, rr.CreatedBy, group).Scan(&account); err != nil {
				continue
			}
			title := strings.TrimSpace(rule.Title)
			if _, err := s.LogService(ctx, records.Actor{AccountID: account, GroupID: group}, ServiceInput{Asset: rule.Asset, Rule: rule.ID, State: StateDone, Title: title,
				On: doneOn, Notes: "Done through the reminder task.", ChangeID: "maint:done:" + tid}); err != nil {
				continue
			}
			made++
		}
	}
	return made, nil
}
