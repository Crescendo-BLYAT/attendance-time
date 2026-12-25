package main

import (
	"database/sql"
	"errors"
	"net/http"
	"sort"
	"strings"
	"time"
)

// A roll call checks that everyone counted today is still with you: a fire drill, a
// bus, the end of a trip. It has its own list and never changes the attendance.

const rollSchema = `
CREATE TABLE IF NOT EXISTS rolls(id TEXT PRIMARY KEY, started_at INTEGER NOT NULL, ended_at INTEGER NOT NULL DEFAULT 0, created_by TEXT NOT NULL DEFAULT '');
CREATE TABLE IF NOT EXISTS roll_people(roll_id TEXT NOT NULL, person_id TEXT NOT NULL, expected INTEGER NOT NULL DEFAULT 0, found INTEGER NOT NULL DEFAULT 0,
  at INTEGER NOT NULL DEFAULT 0, device TEXT NOT NULL DEFAULT '', manual INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(roll_id, person_id));
`

// rollLife ends a roll call someone forgot about.
const rollLife = 12 * time.Hour

type RollPerson struct {
	Person   string `json:"person"`
	Expected bool   `json:"expected"`
	Found    bool   `json:"found"`
	At       int64  `json:"at"`
	Device   string `json:"device"`
	Manual   bool   `json:"manual"`
}

type Roll struct {
	ID      string       `json:"id"`
	Started int64        `json:"started"`
	Ended   int64        `json:"ended"` // 0 while it runs
	By      string       `json:"by"`
	People  []RollPerson `json:"people"`
}

// RollCall is everything a phone knows about a roll call. Sending it twice is harmless,
// so a phone that was out of reach simply sends it again.
type RollCall struct {
	ID       string       `json:"id"`
	Started  int64        `json:"started"`
	Ended    int64        `json:"ended"`
	Expected []string     `json:"expected"`
	Seen     []RollPerson `json:"seen"`
}

func (s *Store) readRoll(q querier, id string) (r Roll, err error) {
	rows, err := q.Query(`SELECT id,started_at,ended_at,created_by FROM rolls WHERE id=?`, id)
	if err != nil {
		return
	}
	for rows.Next() {
		err = rows.Scan(&r.ID, &r.Started, &r.Ended, &r.By)
	}
	rows.Close()
	if err != nil {
		return
	}
	if r.ID == "" {
		return r, Refusal("this roll call is gone")
	}
	rows, err = q.Query(`SELECT x.person_id,x.expected,x.found,x.at,x.device,x.manual FROM roll_people x JOIN people p ON p.id=x.person_id WHERE x.roll_id=? AND p.deleted=0 ORDER BY p.name COLLATE NOCASE`, id)
	if err != nil {
		return
	}
	defer rows.Close()
	r.People = []RollPerson{}
	for rows.Next() {
		var x RollPerson
		if err = rows.Scan(&x.Person, &x.Expected, &x.Found, &x.At, &x.Device, &x.Manual); err != nil {
			return
		}
		r.People = append(r.People, x)
	}
	return r, rows.Err()
}

// here lists everyone counted on a date.
func here(q querier, date string) ([]string, error) {
	rows, err := q.Query(`SELECT DISTINCT x.person_id FROM presence x JOIN sessions s ON s.id=x.session_id JOIN people p ON p.id=x.person_id WHERE x.present=1 AND s.deleted=0 AND p.deleted=0 AND s.date=?`, date)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	out := []string{}
	for rows.Next() {
		var id string
		if err = rows.Scan(&id); err != nil {
			return nil, err
		}
		out = append(out, id)
	}
	return out, rows.Err()
}

// ActiveRoll is the one running now, or nil.
func (s *Store) ActiveRoll() *Roll {
	var id string
	if s.db.QueryRow(`SELECT id FROM rolls WHERE ended_at=0 AND started_at>? ORDER BY started_at DESC LIMIT 1`, s.now().Add(-rollLife).UnixMilli()).Scan(&id) != nil {
		return nil
	}
	r, err := s.readRoll(s.db, id)
	if err != nil {
		return nil
	}
	return &r
}

func (s *Store) Rolls(limit int) ([]Roll, error) {
	rows, err := s.db.Query(`SELECT id FROM rolls ORDER BY started_at DESC LIMIT ?`, limit)
	if err != nil {
		return nil, err
	}
	ids := []string{}
	for rows.Next() {
		var id string
		rows.Scan(&id)
		ids = append(ids, id)
	}
	rows.Close()
	out := []Roll{}
	for _, id := range ids {
		r, err := s.readRoll(s.db, id)
		if err != nil {
			return nil, err
		}
		out = append(out, r)
	}
	return out, rows.Err()
}

// PutRoll starts a roll call, or adds what this phone found to the one going on. Two
// phones that both started one, even without the PC in reach, end up in the same list.
func (s *Store) PutRoll(q RollCall, device string) (r Roll, err error) {
	now := s.now().UnixMilli()
	if len(q.ID) < 8 || len(q.ID) > 64 || len(q.Expected) > 5000 || len(q.Seen) > 5000 {
		return r, Refusal("the roll call could not be read")
	}
	if q.Started <= 0 || q.Started > now {
		q.Started = now
	}
	if q.Ended != 0 {
		q.Ended = min(max(q.Ended, q.Started), now)
	}
	err = s.write(func(tx *sql.Tx, rev int64) error {
		id := q.ID
		var have int
		tx.QueryRow(`SELECT COUNT(*) FROM rolls WHERE id=?`, id).Scan(&have)
		if have == 0 {
			// One that was running at any moment this one was. An open one lasts until rollLife.
			until := q.Ended
			if until == 0 {
				until = now
			}
			e := tx.QueryRow(`SELECT id FROM rolls WHERE started_at<=?1 AND started_at>?2 AND (ended_at=0 OR ended_at>=?3) ORDER BY started_at DESC LIMIT 1`, until, q.Started-rollLife.Milliseconds(), q.Started).Scan(&id)
			if e != nil && !errors.Is(e, sql.ErrNoRows) {
				return e
			}
			if errors.Is(e, sql.ErrNoRows) {
				l, err := here(tx, time.UnixMilli(q.Started).Format("2006-01-02"))
				if err != nil {
					return err
				}
				if len(l)+len(q.Expected) == 0 {
					return Refusal("nobody has been counted today yet")
				}
				q.Expected = append(l, q.Expected...)
				id = q.ID
				if _, err := tx.Exec(`INSERT INTO rolls(id,started_at,created_by) VALUES(?,?,?)`, id, q.Started, device); err != nil {
					return err
				}
			}
		}
		for _, p := range q.Expected {
			if _, err := tx.Exec(`INSERT INTO roll_people(roll_id,person_id,expected) SELECT ?1,id,1 FROM people WHERE id=?2 AND deleted=0 ON CONFLICT(roll_id,person_id) DO UPDATE SET expected=1`, id, p); err != nil {
				return err
			}
		}
		for _, x := range q.Seen {
			// The latest word on someone wins, but a camera does not undo what a person set by hand.
			if _, err := tx.Exec(`INSERT INTO roll_people(roll_id,person_id,found,at,device,manual) SELECT ?1,id,?3,?4,?5,?6 FROM people WHERE id=?2 AND deleted=0
				ON CONFLICT(roll_id,person_id) DO UPDATE SET found=excluded.found,at=excluded.at,device=excluded.device,manual=excluded.manual
				WHERE excluded.at>roll_people.at AND (excluded.manual=1 OR (roll_people.manual=0 AND roll_people.found=0))`,
				id, x.Person, x.Found, min(x.At, now), device, x.Manual); err != nil {
				return err
			}
		}
		// A phone that was away and ended its own does not end the one others are still on.
		if q.Ended != 0 && id == q.ID {
			if _, err := tx.Exec(`UPDATE rolls SET ended_at=? WHERE id=? AND ended_at=0`, q.Ended, id); err != nil {
				return err
			}
		}
		var err error
		r, err = s.readRoll(tx, id)
		return err
	})
	return
}

func (r Roll) tally() (found, all int) {
	for _, p := range r.People {
		if p.Expected {
			all++
			if p.Found {
				found++
			}
		}
	}
	return
}

// mergeRolls keeps the person who stays on every list the other one was on.
func mergeRolls(tx *sql.Tx, keep, drop string) error {
	if _, err := tx.Exec(`INSERT INTO roll_people(roll_id,person_id,expected,found,at,device,manual) SELECT roll_id,?1,expected,found,at,device,manual FROM roll_people WHERE person_id=?2
		ON CONFLICT(roll_id,person_id) DO UPDATE SET expected=MAX(expected,excluded.expected),
		at=CASE WHEN roll_people.found=0 AND excluded.found=1 THEN excluded.at ELSE roll_people.at END,
		device=CASE WHEN roll_people.found=0 AND excluded.found=1 THEN excluded.device ELSE roll_people.device END,
		manual=CASE WHEN roll_people.found=0 AND excluded.found=1 THEN excluded.manual ELSE roll_people.manual END,
		found=MAX(found,excluded.found)`, keep, drop); err != nil {
		return err
	}
	_, err := tx.Exec(`DELETE FROM roll_people WHERE person_id=?`, drop)
	return err
}

func (s *Server) putRoll(w http.ResponseWriter, q RollCall, device string) {
	was := s.st.ActiveRoll()
	r, err := s.st.PutRoll(q, device)
	if err != nil {
		failFor(w, 400, err) // a full disk must not make a phone drop what it found
		return
	}
	if was == nil && r.Ended == 0 {
		s.st.Log("%s started a roll call", device)
	}
	if was != nil && was.ID == r.ID && r.Ended != 0 {
		f, n := r.tally()
		s.st.Log("Roll call ended: %d of %d found", f, n)
	}
	reply(w, 200, r)
}

func (s *Server) hRoll(w http.ResponseWriter, r *http.Request, d Device) {
	var q RollCall
	if body(w, r, &q) {
		s.putRoll(w, q, d.Name)
	}
}

// adminExtra adds the calls behind the window's Roll call and Moments pages.
func (a *Admin) adminExtra(do func(string, func(http.ResponseWriter, *http.Request))) {
	do("GET /a/extra", func(w http.ResponseWriter, r *http.Request) {
		a.st.mu.Lock()
		defer a.st.mu.Unlock()
		n, err := a.st.Notice("")
		if err != nil {
			fail(w, 500, err)
			return
		}
		rolls, err := a.st.Rolls(10)
		if err != nil {
			fail(w, 500, err)
			return
		}
		l, err := here(a.st.db, a.st.now().Format("2006-01-02"))
		if err != nil {
			fail(w, 500, err)
			return
		}
		sort.Strings(l)
		reply(w, 200, map[string]any{"notice": n, "rolls": rolls, "roll": a.st.ActiveRoll(), "here": l})
	})
	do("POST /a/roll", func(w http.ResponseWriter, r *http.Request) {
		var q RollCall
		if !body(w, r, &q) {
			return
		}
		if strings.TrimSpace(q.ID) == "" {
			q.ID = newID()
		}
		for i := range q.Seen {
			q.Seen[i].At, q.Seen[i].Manual = a.st.now().UnixMilli(), true
		}
		if q.Ended != 0 {
			q.Ended = a.st.now().UnixMilli()
		}
		a.putRoll(w, q, "this "+machine)
	})
	do("POST /a/notice", func(w http.ResponseWriter, r *http.Request) {
		var q struct{ On bool }
		if !body(w, r, &q) {
			return
		}
		v := "0"
		if q.On {
			v = "1"
		}
		a.st.mu.Lock()
		a.st.setMeta("notice", v)
		a.st.notify()
		a.st.mu.Unlock()
		reply(w, 200, map[string]bool{"ok": true})
	})
}
