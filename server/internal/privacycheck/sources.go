package privacycheck

import (
	"context"
	"database/sql"
	"fmt"
	"strings"
	"time"

	"github.com/pretendgineering/famlogic/server/internal/journeys"
	"github.com/pretendgineering/famlogic/server/internal/privacyzones"
	"github.com/pretendgineering/famlogic/server/internal/records"
	"github.com/pretendgineering/famlogic/server/internal/safety"
	"github.com/pretendgineering/famlogic/server/internal/thereabouts"
)

// Where names the Map screens a line can send the person to.
const (
	WhereSharing = "map:sharing"
	WhereZones   = "map:zones"
	WhereHistory = "map:history"
	WhereSafety  = "safety:contacts"
	WhereTrips   = "map:journeys"
)

// Location is what the check-up reads of my location sharing.
type Location interface {
	Settings(ctx context.Context, a records.Actor) (thereabouts.Settings, error)
}

// Zones is what it reads of my private zones.
type Zones interface {
	List(ctx context.Context, a records.Actor) ([]privacyzones.Zone, error)
}

// Contacts is what it reads of who I chose to tell in an emergency.
type Contacts interface {
	Contacts(ctx context.Context, a records.Actor) ([]safety.Contact, error)
}

// Trips is what it reads of my saved trips.
type Trips interface {
	Saved(ctx context.Context, a records.Actor) ([]journeys.Saved, error)
}

// Sources are the modules the Map and Safety part of the check-up reads. A nil one is left out.
type Sources struct {
	DB       *sql.DB
	Location Location
	Zones    Zones
	Contacts Contacts
	Trips    Trips
	Now      func() time.Time
}

func (s *Sources) now() time.Time {
	if s.Now != nil {
		return s.Now()
	}
	return time.Now()
}

// names turns membership ids into the names this group knows them by.
func (s *Sources) names(ctx context.Context, group string, ids []string) string {
	var out []string
	for _, id := range ids {
		var n string
		if err := s.DB.QueryRowContext(ctx, `SELECT display_name FROM memberships WHERE id = ? AND group_id = ?`, id, group).Scan(&n); err == nil && n != "" {
			out = append(out, n)
		}
	}
	return strings.Join(out, ", ")
}

func howClose(p string) string {
	switch p {
	case thereabouts.Approximate:
		return "roughly, blurred a little"
	case thereabouts.City:
		return "only as far as the town or city"
	}
	return "exactly"
}

func count(n int, one, many string) string {
	if n == 1 {
		return "1 " + one
	}
	return fmt.Sprintf("%d %s", n, many)
}

// Provider reads the Map and Safety part of the check-up: where I am shown, who may replay it, what is hidden, and who is told
// when I need help. It reports only what I chose, in words, and changes nothing.
func (s *Sources) Provider() Provider {
	return func(ctx context.Context, a records.Actor, me string) ([]Section, error) {
		var out []Section
		if s.Location != nil {
			set, err := s.Location.Settings(ctx, a)
			if err != nil {
				return nil, err
			}
			loc := Section{ID: "location", Title: "Your location"}
			switch {
			case !set.Enabled:
				loc.Items = append(loc.Items, Item{Text: "You are not sharing your location with anyone.", Where: WhereSharing})
			default:
				who := "everyone in the group"
				if set.Audience == thereabouts.Selected {
					if n := s.names(ctx, a.GroupID, set.Viewers); n != "" {
						who = n
					} else {
						who = "nobody yet"
					}
				}
				line := fmt.Sprintf("You share your location with %s, %s.", who, howClose(set.Precision))
				if set.Mode == thereabouts.Until && set.Until != "" {
					line += " This ends " + set.Until + "."
				}
				loc.Items = append(loc.Items, Item{Text: line, Where: WhereSharing})
				if t, err := time.Parse(time.RFC3339Nano, set.PausedUntil); err == nil && t.After(s.now()) {
					loc.Items = append(loc.Items, Item{Text: "Sharing is paused until " + set.PausedUntil + ".", Where: WhereSharing})
				}
				if set.Battery {
					loc.Items = append(loc.Items, Item{Text: "The same people also see your battery level and whether it is charging.", Where: WhereSharing})
				} else {
					loc.Items = append(loc.Items, Item{Text: "Your battery level is not shared.", Where: WhereSharing})
				}
			}
			switch {
			case !set.History:
				loc.Items = append(loc.Items, Item{Text: "Your past movements are not kept.", Where: WhereHistory})
			default:
				keep := fmt.Sprintf("Your past movements are kept for %d days.", orDefault(set.HistoryDays))
				if set.HistoryDays == thereabouts.KeepForever {
					keep = "Your past movements are kept until you delete them."
				}
				if n := s.names(ctx, a.GroupID, set.HistoryViewers); n != "" {
					keep += " " + n + " can replay them."
				} else {
					keep += " Only you can replay them."
				}
				loc.Items = append(loc.Items, Item{Text: keep, Where: WhereHistory})
			}
			if s.Zones != nil {
				zs, err := s.Zones.List(ctx, a)
				if err != nil {
					return nil, err
				}
				if len(zs) == 0 {
					loc.Items = append(loc.Items, Item{Text: "You have no private zones, so your location is shown everywhere you go.", Where: WhereZones})
				} else {
					var names []string
					for _, z := range zs {
						names = append(names, z.Name)
					}
					loc.Items = append(loc.Items, Item{Text: fmt.Sprintf("%s hide your location: %s.", count(len(zs), "private zone", "private zones"), strings.Join(names, ", ")), Where: WhereZones})
				}
			}
			out = append(out, loc)
		}
		if s.Contacts != nil {
			cs, err := s.Contacts.Contacts(ctx, a)
			if err != nil {
				return nil, err
			}
			sec := Section{ID: "safety", Title: "When you need help"}
			if len(cs) == 0 {
				sec.Items = append(sec.Items, Item{Text: "You have not chosen anyone to tell if you send an SOS.", Where: WhereSafety})
			} else {
				var names []string
				for _, c := range cs {
					names = append(names, c.Name)
				}
				sec.Items = append(sec.Items, Item{Text: "If you send an SOS, " + strings.Join(names, ", ") + " are told.", Where: WhereSafety})
			}
			out = append(out, sec)
		}
		if s.Trips != nil {
			ts, err := s.Trips.Saved(ctx, a)
			if err != nil {
				return nil, err
			}
			sec := Section{ID: "trips", Title: "Your saved trips"}
			for _, t := range ts {
				var told []string
				for _, r := range t.Recipients {
					told = append(told, r.Member)
				}
				line := fmt.Sprintf("%s tells %s.", t.Name, orNobody(s.names(ctx, a.GroupID, told)))
				if t.StartsOnLeaving != "" {
					line = fmt.Sprintf("%s starts by itself when you leave a place, and tells %s.", t.Name, orNobody(s.names(ctx, a.GroupID, told)))
				}
				sec.Items = append(sec.Items, Item{Text: line, Where: WhereTrips})
			}
			out = append(out, sec)
		}
		return out, nil
	}
}

func orDefault(days int) int {
	if days <= 0 {
		return thereabouts.HistoryDays
	}
	return days
}

func orNobody(s string) string {
	if s == "" {
		return "nobody"
	}
	return s
}
