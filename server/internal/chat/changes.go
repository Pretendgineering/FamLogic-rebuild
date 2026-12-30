package chat

import (
	"context"
	"errors"
	"strings"
	"unicode/utf8"

	"github.com/pretendgineering/famlogic/server/internal/records"
)

// ErrInFlight says the first send with this change id is still being made; the client tries again shortly.
var ErrInFlight = errors.New("chat: that message is still being sent")

const maxChangeID = 100

// reserve claims a change id for a sender. fresh is true for the first send; otherwise ref is what that send made.
func (s *Service) reserve(ctx context.Context, a records.Actor, kind, change string) (ref string, fresh bool, err error) {
	change = strings.TrimSpace(change)
	if change == "" || utf8.RuneCountInString(change) > maxChangeID {
		return "", false, ErrBad
	}
	me, err := s.me(ctx, a)
	if err != nil {
		return "", false, err
	}
	res, err := s.DB.ExecContext(ctx, `INSERT OR IGNORE INTO chat_changes (membership_id, change_id, kind, group_id, created_at) VALUES (?, ?, ?, ?, ?)`, me.id, change, kind, a.GroupID, stamp(s.now()))
	if err != nil {
		return "", false, err
	}
	if n, _ := res.RowsAffected(); n == 1 {
		return "", true, nil
	}
	if err := s.DB.QueryRowContext(ctx, `SELECT ref_id FROM chat_changes WHERE membership_id = ? AND change_id = ? AND kind = ?`, me.id, change, kind).Scan(&ref); err != nil {
		return "", false, err
	}
	if ref == "" {
		return "", false, ErrInFlight
	}
	return ref, false, nil
}

func (s *Service) settle(ctx context.Context, a records.Actor, kind, change, ref string, failed bool) {
	me, err := s.me(ctx, a)
	if err != nil {
		return
	}
	change = strings.TrimSpace(change)
	if failed {
		_, _ = s.DB.ExecContext(ctx, `DELETE FROM chat_changes WHERE membership_id = ? AND change_id = ? AND kind = ? AND ref_id = ''`, me.id, change, kind)
		return
	}
	_, _ = s.DB.ExecContext(ctx, `UPDATE chat_changes SET ref_id = ? WHERE membership_id = ? AND change_id = ? AND kind = ?`, ref, me.id, change, kind)
}

// SendOnce is SendWith with a change id: a repeat of the same send, by the same person, returns the first message and posts nothing.
// With no change id it is plain SendWith.
func (s *Service) SendOnce(ctx context.Context, a records.Actor, convID, text string, files []string, change string) (Message, error) {
	if strings.TrimSpace(change) == "" {
		return s.SendWith(ctx, a, convID, text, files)
	}
	ref, fresh, err := s.reserve(ctx, a, "message", change)
	if err != nil {
		return Message{}, err
	}
	if !fresh {
		return s.sent(ctx, a, ref)
	}
	m, err := s.SendWith(ctx, a, convID, text, files)
	if err != nil {
		s.settle(ctx, a, "message", change, "", true)
		return Message{}, err
	}
	s.settle(ctx, a, "message", change, m.ID, false)
	return m, nil
}

// sent loads a message the person sent, as the send itself returned it.
func (s *Service) sent(ctx context.Context, a records.Actor, id string) (Message, error) {
	var m Message
	var sealed []byte
	var deleted string
	err := s.DB.QueryRowContext(ctx, `SELECT m.id, m.sender, COALESCE(x.display_name, ''), m.kind, m.sent_at, m.sealed, m.edited_at, m.deleted_at FROM chat_messages m LEFT JOIN memberships x ON x.id = m.sender
		WHERE m.id = ? AND m.group_id = ?`, id, a.GroupID).Scan(&m.ID, &m.SenderID, &m.Sender, &m.Kind, &m.SentAt, &sealed, &m.EditedAt, &deleted)
	if err != nil {
		return Message{}, ErrNotFound
	}
	me, err := s.me(ctx, a)
	if err != nil || m.SenderID != me.id {
		return Message{}, ErrNotFound
	}
	m.Mine, m.Edited, m.Deleted = true, m.EditedAt != "", deleted != ""
	if !m.Deleted {
		if m.Text, err = s.open(ctx, a.GroupID, sealed, aad(m.ID)); err != nil {
			return Message{}, err
		}
	}
	list := []Message{m}
	if err := s.fillAttachments(ctx, list); err != nil {
		return Message{}, err
	}
	return list[0], nil
}

// ScheduleOnce is ScheduleWith with a change id: a repeat returns the first scheduled message and schedules nothing more.
func (s *Service) ScheduleOnce(ctx context.Context, a records.Actor, in ScheduleInput, change string) (Scheduled, error) {
	if strings.TrimSpace(change) == "" {
		return s.ScheduleWith(ctx, a, in)
	}
	ref, fresh, err := s.reserve(ctx, a, "scheduled", change)
	if err != nil {
		return Scheduled{}, err
	}
	if !fresh {
		list, err := s.Scheduled(ctx, a)
		if err != nil {
			return Scheduled{}, err
		}
		for _, x := range list {
			if x.ID == ref {
				return x, nil
			}
		}
		// It has gone out or been cancelled since: say which one it was, never schedule it again.
		return Scheduled{ID: ref, ConversationID: in.ConversationID, SendAt: in.SendAt, State: "sent"}, nil
	}
	x, err := s.ScheduleWith(ctx, a, in)
	if err != nil {
		s.settle(ctx, a, "scheduled", change, "", true)
		return Scheduled{}, err
	}
	s.settle(ctx, a, "scheduled", change, x.ID, false)
	return x, nil
}
