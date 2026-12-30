package thereabouts

import (
	"context"
	"database/sql"
	"errors"
	"time"

	"github.com/pretendgineering/famlogic/server/internal/notify"
	"github.com/pretendgineering/famlogic/server/internal/records"
)

// Battery-saving plans a phone follows when its charge is low. The app reads the plan and slows down its own reports; the server
// never asks a phone for more, and a safety session or an emergency is never slowed by it.
const (
	SaverOff     = "off"
	SaverSaver   = "saver"
	SaverMinimal = "minimal"
)

// DefaultLowPercent and DefaultCriticalPercent are the thresholds when none was chosen.
const (
	DefaultLowPercent      = 20
	DefaultCriticalPercent = 10
	// RecoverMargin is how far above the low threshold the charge must climb before a second low note can be sent.
	RecoverMargin = 5
)

// Power is one person's battery plan. LowAlert tells the people who already see this person's battery when it runs low; it never
// shares the battery with anyone new.
type Power struct {
	LowPercent      int    `json:"lowPercent"`
	CriticalPercent int    `json:"criticalPercent"`
	Saver           string `json:"saver"`
	// MinIntervalSec is the least time between two reports the phone makes while saving power; 0 leaves it to the app.
	MinIntervalSec int  `json:"minIntervalSec"`
	LowAlert       bool `json:"lowAlert"`
}

func defaultPower() Power {
	return Power{LowPercent: DefaultLowPercent, CriticalPercent: DefaultCriticalPercent, Saver: SaverOff}
}

func (s *Service) loadPower(ctx context.Context, me string) (Power, int, error) {
	p := defaultPower()
	var alert, told int
	err := s.DB.QueryRowContext(ctx, `SELECT low_percent, critical_percent, saver, min_interval_sec, low_alert, told FROM location_power WHERE membership_id = ?`, me).
		Scan(&p.LowPercent, &p.CriticalPercent, &p.Saver, &p.MinIntervalSec, &alert, &told)
	if err != nil && !errors.Is(err, sql.ErrNoRows) {
		return p, 0, err
	}
	p.LowAlert = alert == 1
	return p, told, nil
}

// Power returns my battery plan.
func (s *Service) Power(ctx context.Context, a records.Actor) (Power, error) {
	me, err := s.member(ctx, a)
	if err != nil {
		return Power{}, err
	}
	p, _, err := s.loadPower(ctx, me)
	return p, err
}

// SetPower replaces my battery plan. Zero thresholds mean the defaults.
func (s *Service) SetPower(ctx context.Context, a records.Actor, in Power) (Power, error) {
	me, err := s.member(ctx, a)
	if err != nil {
		return Power{}, err
	}
	if in.LowPercent == 0 {
		in.LowPercent = DefaultLowPercent
	}
	if in.CriticalPercent == 0 {
		in.CriticalPercent = DefaultCriticalPercent
	}
	if in.Saver == "" {
		in.Saver = SaverOff
	}
	switch {
	case in.Saver != SaverOff && in.Saver != SaverSaver && in.Saver != SaverMinimal:
		return Power{}, ErrBad
	case in.LowPercent < 5 || in.LowPercent > 50, in.CriticalPercent < 1 || in.CriticalPercent >= in.LowPercent:
		return Power{}, ErrBad
	case in.MinIntervalSec != 0 && (in.MinIntervalSec < 15 || in.MinIntervalSec > 3600):
		return Power{}, ErrBad
	}
	b := 0
	if in.LowAlert {
		b = 1
	}
	if _, err := s.DB.ExecContext(ctx, `INSERT INTO location_power (membership_id, group_id, low_percent, critical_percent, saver, min_interval_sec, low_alert, updated_at)
		VALUES (?, ?, ?, ?, ?, ?, ?, ?)
		ON CONFLICT (membership_id) DO UPDATE SET low_percent = excluded.low_percent, critical_percent = excluded.critical_percent, saver = excluded.saver,
		  min_interval_sec = excluded.min_interval_sec, low_alert = excluded.low_alert, told = 0, updated_at = excluded.updated_at`,
		me, a.GroupID, in.LowPercent, in.CriticalPercent, in.Saver, in.MinIntervalSec, b, s.now().UTC().Format(time.RFC3339Nano)); err != nil {
		return Power{}, err
	}
	return in, nil
}

// watchBattery notes a falling charge to the people who already see this person's battery, once at the low threshold and once at
// the critical one, and starts over when the phone charges or recovers. It tells nobody who could not see the battery, and nothing at all
// unless the person chose to share their battery and to send the note.
func (s *Service) watchBattery(ctx context.Context, a records.Actor, me string, set Settings, p Position) error {
	if p.BatteryPercent == nil {
		return nil
	}
	pw, told, err := s.loadPower(ctx, me)
	if err != nil {
		return err
	}
	level, charging := *p.BatteryPercent, p.Charging != nil && *p.Charging
	next := told
	switch {
	case charging || level > pw.LowPercent+RecoverMargin:
		next = 0
	case level <= pw.CriticalPercent && told < 2:
		next = 2
	case level <= pw.LowPercent && told < 1:
		next = 1
	}
	if next == told {
		return nil
	}
	if _, err := s.DB.ExecContext(ctx, `UPDATE location_power SET told = ? WHERE membership_id = ?`, next, me); err != nil {
		return err
	}
	if next == 0 || next < told || !pw.LowAlert || !set.Battery || s.Notify == nil || !set.Sharing {
		return nil
	}
	viewers, err := s.Viewers(ctx, a)
	if err != nil {
		return err
	}
	for _, v := range viewers {
		var acc string
		if err := s.DB.QueryRowContext(ctx, `SELECT account_id FROM memberships WHERE id = ? AND group_id = ? AND removed_at IS NULL`, v.MembershipID, a.GroupID).Scan(&acc); err != nil {
			continue
		}
		pre := "Battery is low"
		if next == 2 {
			pre = "Battery is very low"
		}
		_, _, _ = s.Notify.Notify(ctx, notify.Notice{GroupID: a.GroupID, AccountID: acc, Category: "map", RecordRef: me, Preview: pre, Priority: notify.Normal})
	}
	return nil
}
