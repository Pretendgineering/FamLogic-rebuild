package cameras

import (
	"context"
	"database/sql"
	"errors"
	"time"

	"github.com/pretendgineering/famlogic/server/internal/records"
)

// A shared screen shows a camera only when an admin has granted that one screen that one
// camera. Nobody's own viewing grant, and no setting on the screen, stands in for it, and a
// screen that was never granted a camera is told the camera does not exist.

// ScreenCamera is a camera as a shared screen is shown it: its name and nothing else.
type ScreenCamera struct {
	ID   string
	Name string
}

func (s *Service) displayInGroup(ctx context.Context, groupID, displayID string) error {
	var n int
	if err := s.DB.QueryRowContext(ctx, `SELECT COUNT(*) FROM displays WHERE id = ? AND group_id = ? AND retired_at IS NULL`, displayID, groupID).Scan(&n); err != nil {
		return err
	}
	if n == 0 {
		return ErrNotFound
	}
	return nil
}

// GrantDisplay lets one shared screen show one camera. Only an admin may.
func (s *Service) GrantDisplay(ctx context.Context, a records.Actor, cameraID, displayID string) error {
	if !s.isAdmin(ctx, a) {
		return ErrNotAllowed
	}
	if err := s.cameraInGroup(ctx, a.GroupID, cameraID); err != nil {
		return err
	}
	if err := s.displayInGroup(ctx, a.GroupID, displayID); err != nil {
		return err
	}
	by, err := s.member(ctx, a)
	if err != nil {
		return err
	}
	_, err = s.DB.ExecContext(ctx, `INSERT INTO camera_display_grants (camera_id, display_id, granted_by, granted_at) VALUES (?, ?, ?, ?)
		ON CONFLICT(camera_id, display_id) DO NOTHING`, cameraID, displayID, by, s.now().UTC().Format(time.RFC3339Nano))
	return err
}

// RevokeDisplay takes the grant back. The screen's next picture is refused.
func (s *Service) RevokeDisplay(ctx context.Context, a records.Actor, cameraID, displayID string) error {
	if !s.isAdmin(ctx, a) {
		return ErrNotAllowed
	}
	if err := s.cameraInGroup(ctx, a.GroupID, cameraID); err != nil {
		return err
	}
	_, err := s.DB.ExecContext(ctx, `DELETE FROM camera_display_grants WHERE camera_id = ? AND display_id = ?`, cameraID, displayID)
	return err
}

// DisplayGrants lists the shared screens allowed to show a camera. Only an admin may ask.
func (s *Service) DisplayGrants(ctx context.Context, a records.Actor, cameraID string) ([]string, error) {
	if !s.isAdmin(ctx, a) {
		return nil, ErrNotAllowed
	}
	if err := s.cameraInGroup(ctx, a.GroupID, cameraID); err != nil {
		return nil, err
	}
	rows, err := s.DB.QueryContext(ctx, `SELECT display_id FROM camera_display_grants WHERE camera_id = ? ORDER BY granted_at, display_id`, cameraID)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	out := []string{}
	for rows.Next() {
		var id string
		if err := rows.Scan(&id); err != nil {
			return nil, err
		}
		out = append(out, id)
	}
	return out, rows.Err()
}

// ScreenCameras lists the cameras one shared screen may show. The group and screen come from the
// screen's own sign-in, never from the request.
func (s *Service) ScreenCameras(ctx context.Context, groupID, displayID string) ([]ScreenCamera, error) {
	rows, err := s.DB.QueryContext(ctx, `SELECT c.id, c.name FROM cameras c
		JOIN camera_display_grants g ON g.camera_id = c.id AND g.display_id = ?
		WHERE c.group_id = ? ORDER BY c.created_at, c.id`, displayID, groupID)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	out := []ScreenCamera{}
	for rows.Next() {
		var c ScreenCamera
		if err := rows.Scan(&c.ID, &c.Name); err != nil {
			return nil, err
		}
		out = append(out, c)
	}
	return out, rows.Err()
}

// ScreenSnapshot reads a picture for a shared screen that was granted this camera. Any other
// screen is told "not found", and a grant taken back while the camera was answering still
// stops the picture.
func (s *Service) ScreenSnapshot(ctx context.Context, groupID, displayID, cameraID string) (Snapshot, error) {
	var address string
	var sealed []byte
	err := s.DB.QueryRowContext(ctx, `SELECT c.snapshot_url, c.sealed_login FROM cameras c
		JOIN camera_display_grants g ON g.camera_id = c.id AND g.display_id = ?
		JOIN displays d ON d.id = g.display_id AND d.group_id = c.group_id AND d.retired_at IS NULL
		WHERE c.id = ? AND c.group_id = ?`, displayID, cameraID, groupID).Scan(&address, &sealed)
	if errors.Is(err, sql.ErrNoRows) {
		return Snapshot{}, ErrNotFound
	}
	if err != nil {
		return Snapshot{}, err
	}
	return s.fetch(ctx, groupID, cameraID, address, sealed, func() (bool, error) {
		var n int
		err := s.DB.QueryRowContext(ctx, `SELECT COUNT(*) FROM camera_display_grants WHERE camera_id = ? AND display_id = ?`, cameraID, displayID).Scan(&n)
		return n > 0, err
	})
}

// A camera event may pop up on a shared screen only when an admin turned that on for that one camera
// on that one screen. It is a separate permission from showing the camera in a tile and it starts
// off. The screen is told a camera name and a kind of object, never a picture; it asks for the
// picture with its own pop-up permission, and a permission taken back stops the next picture.

// ScreenEvent is one alert as a shared screen is told of it.
type ScreenEvent struct {
	ID         int64
	CameraID   string
	CameraName string
	Label      string
	At         string
}

// PopupFresh is how old an alert may be and still pop up. A screen that was off or offline does not
// replay the evening's doorbell.
const PopupFresh = 2 * time.Minute

// SetDisplayPopup turns the pop-up on or off for one camera on one screen that was granted it. Only an admin may.
func (s *Service) SetDisplayPopup(ctx context.Context, a records.Actor, cameraID, displayID string, on bool) error {
	if !s.isAdmin(ctx, a) {
		return ErrNotAllowed
	}
	if err := s.cameraInGroup(ctx, a.GroupID, cameraID); err != nil {
		return err
	}
	v := 0
	if on {
		v = 1
	}
	res, err := s.DB.ExecContext(ctx, `UPDATE camera_display_grants SET popup = ? WHERE camera_id = ? AND display_id = ?`, v, cameraID, displayID)
	if err != nil {
		return err
	}
	if n, _ := res.RowsAffected(); n == 0 {
		return ErrNotFound
	}
	return nil
}

// DisplayPopups lists the screens that may pop this camera up. Only an admin may ask.
func (s *Service) DisplayPopups(ctx context.Context, a records.Actor, cameraID string) ([]string, error) {
	if !s.isAdmin(ctx, a) {
		return nil, ErrNotAllowed
	}
	if err := s.cameraInGroup(ctx, a.GroupID, cameraID); err != nil {
		return nil, err
	}
	rows, err := s.DB.QueryContext(ctx, `SELECT display_id FROM camera_display_grants WHERE camera_id = ? AND popup = 1 ORDER BY display_id`, cameraID)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	out := []string{}
	for rows.Next() {
		var id string
		if err := rows.Scan(&id); err != nil {
			return nil, err
		}
		out = append(out, id)
	}
	return out, rows.Err()
}

// ScreenEvents returns the alerts after a point that this screen may pop up. With no point (after is
// negative) it returns none and only says where "now" is, so a screen that has just started never replays.
func (s *Service) ScreenEvents(ctx context.Context, groupID, displayID string, after int64) ([]ScreenEvent, int64, error) {
	var newest int64
	if err := s.DB.QueryRowContext(ctx, `SELECT COALESCE(MAX(id), 0) FROM camera_screen_events`).Scan(&newest); err != nil {
		return nil, 0, err
	}
	if after < 0 {
		return []ScreenEvent{}, newest, nil
	}
	since := s.now().UTC().Add(-PopupFresh).Format(time.RFC3339Nano)
	rows, err := s.DB.QueryContext(ctx, `SELECT e.id, e.camera_id, c.name, e.label, e.at FROM camera_screen_events e
		JOIN cameras c ON c.id = e.camera_id AND c.group_id = ?
		JOIN camera_display_grants g ON g.camera_id = e.camera_id AND g.display_id = ? AND g.popup = 1
		JOIN displays d ON d.id = g.display_id AND d.group_id = c.group_id AND d.retired_at IS NULL
		WHERE e.id > ? AND e.at >= ? ORDER BY e.id LIMIT 5`, groupID, displayID, after, since)
	if err != nil {
		return nil, 0, err
	}
	defer rows.Close()
	out := []ScreenEvent{}
	for rows.Next() {
		var e ScreenEvent
		if err := rows.Scan(&e.ID, &e.CameraID, &e.CameraName, &e.Label, &e.At); err != nil {
			return nil, 0, err
		}
		out = append(out, e)
	}
	return out, newest, rows.Err()
}

// PopupSnapshot reads a picture for a pop-up on a screen that may pop this camera up. A screen with only
// an ordinary grant is told "not found".
func (s *Service) PopupSnapshot(ctx context.Context, groupID, displayID, cameraID string) (Snapshot, error) {
	var address string
	var sealed []byte
	err := s.DB.QueryRowContext(ctx, `SELECT c.snapshot_url, c.sealed_login FROM cameras c
		JOIN camera_display_grants g ON g.camera_id = c.id AND g.display_id = ? AND g.popup = 1
		JOIN displays d ON d.id = g.display_id AND d.group_id = c.group_id AND d.retired_at IS NULL
		WHERE c.id = ? AND c.group_id = ?`, displayID, cameraID, groupID).Scan(&address, &sealed)
	if errors.Is(err, sql.ErrNoRows) {
		return Snapshot{}, ErrNotFound
	}
	if err != nil {
		return Snapshot{}, err
	}
	return s.fetch(ctx, groupID, cameraID, address, sealed, func() (bool, error) {
		var n int
		err := s.DB.QueryRowContext(ctx, `SELECT COUNT(*) FROM camera_display_grants WHERE camera_id = ? AND display_id = ? AND popup = 1`, cameraID, displayID).Scan(&n)
		return n > 0, err
	})
}
