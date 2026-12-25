package main

// The server decides where and when a count happens: the rooms phones can choose
// from, one date and one time frame. Each mark remembers the room that saw the
// person, and the month's file has a page per room.

import (
	"database/sql"
	"errors"
	"fmt"
	"net/http"
	"strings"
	"time"
)

type Room struct {
	Name string `json:"name"`
	Icon string `json:"icon"`
	Used int    `json:"used"` // sessions it was counted in
}

// When is the date and time phones count in. Day is empty for "today".
type When struct {
	Day  string `json:"day"`
	From int    `json:"from"`
	Till int    `json:"till"`
}

const (
	firstRoom = "Main room"
	roomIcon  = "☕"
	roomMax   = 31 // the longest name an Excel page can have
)

const roomSchema = `
CREATE TABLE IF NOT EXISTS rooms(name TEXT NOT NULL UNIQUE COLLATE NOCASE, icon TEXT NOT NULL);
`

// roomsUpgrade adds what older databases lack. Attendance from before rooms were
// kept on each mark takes the room of its session.
func roomsUpgrade(db *sql.DB) error {
	has := func(table string) (n int, err error) {
		err = db.QueryRow(`SELECT COUNT(*) FROM pragma_table_info(?) WHERE name='room'`, table).Scan(&n)
		return
	}
	for _, t := range []struct{ table, fill string }{
		{"presence", `UPDATE presence SET room=IFNULL((SELECT TRIM(room) FROM sessions WHERE id=presence.session_id),'') WHERE manual=0`},
		{"reviews", ""},
	} {
		n, err := has(t.table)
		if err != nil {
			return err
		}
		if n > 0 {
			continue
		}
		tx, err := db.Begin()
		if err != nil {
			return err
		}
		if _, err = tx.Exec(`ALTER TABLE ` + t.table + ` ADD COLUMN room TEXT NOT NULL DEFAULT ''`); err == nil && t.fill != "" {
			_, err = tx.Exec(t.fill)
		}
		if err != nil {
			tx.Rollback()
			return err
		}
		if err = tx.Commit(); err != nil {
			return err
		}
	}
	_, err := db.Exec(`INSERT INTO rooms(name,icon) SELECT ?,? WHERE NOT EXISTS(SELECT 1 FROM rooms)`, firstRoom, roomIcon)
	return err
}

func cleanRoom(s string) string {
	s = strings.Join(strings.Fields(s), " ")
	if r := []rune(s); len(r) > 60 {
		s = string(r[:60])
	}
	return s
}

// checkRoom says why a name cannot be a room, which is also the name of an Excel page.
func checkRoom(name string) error {
	switch {
	case name == "":
		return errors.New("give the room a name")
	case len([]rune(name)) > roomMax:
		return errors.New("use a name of up to 31 characters")
	case strings.ContainsAny(name, `[]:*?/\`) || strings.HasPrefix(name, "'") || strings.HasSuffix(name, "'"):
		return errors.New(`a room name cannot have [ ] : * ? / \ in it, or an apostrophe at either end`)
	case strings.EqualFold(name, "Global") || strings.EqualFold(name, "New") || strings.EqualFold(name, "History"):
		return errors.New("that name is already used by the Excel file")
	}
	return nil
}

// Rooms lists what phones can choose from, oldest first, and the names found in
// attendance that are not on the list.
func (s *Store) Rooms() (list, others []Room, err error) {
	list, others = []Room{}, []Room{}
	const used = `SELECT COUNT(DISTINCT x.session_id) FROM presence x JOIN sessions s ON s.id=x.session_id WHERE x.present=1 AND s.deleted=0 AND x.room=`
	read := func(into *[]Room, q string) error {
		rows, err := s.db.Query(q)
		if err != nil {
			return err
		}
		defer rows.Close()
		for rows.Next() {
			var r Room
			if err := rows.Scan(&r.Name, &r.Icon, &r.Used); err != nil {
				return err
			}
			*into = append(*into, r)
		}
		return rows.Err()
	}
	if err = read(&list, `SELECT name,icon,(`+used+`rooms.name COLLATE NOCASE) FROM rooms ORDER BY rowid`); err != nil {
		return
	}
	err = read(&others, `SELECT MIN(o.room),'',COUNT(DISTINCT o.session_id) FROM presence o JOIN sessions t ON t.id=o.session_id
	 WHERE o.present=1 AND t.deleted=0 AND o.room<>'' AND o.room COLLATE NOCASE NOT IN (SELECT name FROM rooms)
	 GROUP BY o.room COLLATE NOCASE ORDER BY 1 COLLATE NOCASE`)
	return
}

// SaveRoom adds a room, or changes the one called was. A new name also takes the
// place of the old one in past attendance.
func (s *Store) SaveRoom(was, name, icon string) error {
	name, icon = cleanRoom(name), strings.TrimSpace(icon)
	if icon == "" || len([]rune(icon)) > 8 {
		return errors.New("pick one emoji for the room")
	}
	if err := checkRoom(name); err != nil {
		return err
	}
	return s.write(func(tx *sql.Tx, rev int64) error {
		var n int
		if err := tx.QueryRow(`SELECT COUNT(*) FROM rooms WHERE name=? AND name<>?`, name, was).Scan(&n); err != nil {
			return err
		}
		if n > 0 {
			return errors.New("there is already a room with that name")
		}
		if was == "" {
			_, err := tx.Exec(`INSERT INTO rooms(name,icon) VALUES(?,?)`, name, icon)
			return err
		}
		if err := one(tx.Exec(`UPDATE rooms SET name=?,icon=? WHERE name=?`, name, icon, was)); err != nil {
			return err
		}
		for _, table := range []string{"presence", "sessions", "reviews"} {
			if _, err := tx.Exec(`UPDATE `+table+` SET room=? WHERE room=? COLLATE NOCASE`, name, was); err != nil {
				return err
			}
		}
		return nil
	})
}

// DeleteRoom takes a room off the list. Its attendance stays.
func (s *Store) DeleteRoom(name string) error {
	return s.write(func(tx *sql.Tx, rev int64) error {
		var n int
		if err := tx.QueryRow(`SELECT COUNT(*) FROM rooms`).Scan(&n); err != nil {
			return err
		}
		if n < 2 {
			return errors.New("phones need at least one room")
		}
		return one(tx.Exec(`DELETE FROM rooms WHERE name=?`, name))
	})
}

// When gives the date and time set for counting. A set date that has passed is
// today again. Until a time is set it is that of the last session, or 8 till 10.
func (s *Store) When() When {
	w := When{Day: s.meta("day"), From: 480, Till: 600}
	if w.Day < s.now().Format("2006-01-02") {
		w.Day = ""
	}
	s.db.QueryRow(`SELECT start_min,end_min FROM sessions WHERE deleted=0 ORDER BY date DESC,start_min DESC LIMIT 1`).Scan(&w.From, &w.Till)
	var from, till int
	if _, err := fmt.Sscan(s.meta("hours"), &from, &till); err == nil {
		w.From, w.Till = from, till
	}
	return w
}

func (s *Store) SetWhen(w When) error {
	if w.Day != "" {
		if _, err := time.Parse("2006-01-02", w.Day); err != nil || w.Day < s.now().Format("2006-01-02") {
			return errors.New("choose today or a later date")
		}
		if w.Day == s.now().Format("2006-01-02") {
			w.Day = ""
		}
	}
	if w.From < 0 || w.Till > 1440 || w.Till <= w.From {
		return errors.New("the end time must be after the start time")
	}
	return s.write(func(tx *sql.Tx, rev int64) error {
		for k, v := range map[string]string{"day": w.Day, "hours": fmt.Sprint(w.From, " ", w.Till)} {
			if _, err := tx.Exec(`INSERT INTO meta(key,value) VALUES(?,?) ON CONFLICT(key) DO UPDATE SET value=excluded.value`, k, v); err != nil {
				return err
			}
		}
		return nil
	})
}

// adminRooms adds the Rooms page's calls. Helpers are not allowed to make them.
func (a *Admin) adminRooms(do func(string, func(http.ResponseWriter, *http.Request)), done func(http.ResponseWriter, error)) {
	do("POST /a/room", func(w http.ResponseWriter, r *http.Request) {
		var q struct{ Was, Name, Icon string }
		if body(w, r, &q) {
			err := a.st.SaveRoom(q.Was, q.Name, q.Icon)
			if err != nil && err.Error() == "not found" {
				err = errors.New("this room was already removed")
			}
			done(w, err)
		}
	})
	do("POST /a/room/delete", func(w http.ResponseWriter, r *http.Request) {
		var q struct{ Name string }
		if body(w, r, &q) {
			err := a.st.DeleteRoom(q.Name)
			if err == nil {
				a.st.Log("Deleted the room %s", q.Name)
			}
			done(w, err)
		}
	})
	do("POST /a/when", func(w http.ResponseWriter, r *http.Request) {
		var q When
		if body(w, r, &q) {
			done(w, a.st.SetWhen(q))
		}
	})
}
