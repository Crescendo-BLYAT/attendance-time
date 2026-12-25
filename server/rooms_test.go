package main

import (
	"database/sql"
	"path/filepath"
	"testing"
	"time"
)

func TestRoomPages(t *testing.T) {
	s := newStore(t)
	day := time.Now().Format("2006-01-02")
	x, _, err := s.JoinSession(Session{Date: day, Start: 0, End: 1440, Room: "Main room"}, false)
	if err != nil {
		t.Fatal(err)
	}
	for _, n := range []string{"Balcony", "Music studio"} {
		if err := s.SaveRoom("", n, "🌿"); err != nil {
			t.Fatal(err)
		}
	}
	reina := add(t, s, "Reina Tanaka", 1)
	budi := add(t, s, "Budi", 2)
	hand := add(t, s, "Hand", 3)
	now := time.Now().UnixMilli()
	mark := func(p Person, room string, at int64) {
		t.Helper()
		if _, err := s.AddMarks(x.ID, "phone", []Mark{{Person: p.ID, At: at, Room: room}}); err != nil {
			t.Fatal(err)
		}
	}
	mark(reina, "Main room", now)
	mark(reina, "Balcony", now-1000) // a phone that was away saw them there first
	mark(budi, "Main room", now)
	mark(budi, "Balcony", now+1000)
	if err := s.SetPresent(x.ID, hand.ID, "this PC", true); err != nil {
		t.Fatal(err)
	}
	cell := func(sheet, at string) string {
		t.Helper()
		f, err := s.Workbook(day[:7])
		if err != nil {
			t.Fatal(err)
		}
		v, err := f.GetCellValue(sheet, at)
		if err != nil {
			t.Fatal(sheet, err)
		}
		return v
	}
	if v := cell("Balcony", "B3"); v != "Reina Tanaka" || cell("Balcony", "B4") != "Present" && cell("Balcony", "B4") != "" {
		t.Fatal("Balcony", v, cell("Balcony", "B4"))
	}
	if v := cell("Main room", "B3"); v != "Budi" || cell("Main room", "B4") == "Reina Tanaka" {
		t.Fatal("Main room", v)
	}
	cell("Music studio", "A1")
	// Marked by hand: on Global, on no room page. Seen by a camera afterwards, they get its room.
	if v := cell("Global", "B4"); v != "Hand" {
		t.Fatal("Global", v)
	}
	mark(hand, "Music studio", now)
	if v := cell("Music studio", "B3"); v != "Hand" {
		t.Fatal("hand then camera", v)
	}

	// A new name shows on the past too, and a deleted room keeps its page.
	if err := s.SaveRoom("balcony", "Terrace", "🌿"); err != nil {
		t.Fatal(err)
	}
	if err := s.DeleteRoom("Terrace"); err != nil {
		t.Fatal(err)
	}
	if v := cell("Terrace", "B3"); v != "Reina Tanaka" {
		t.Fatal("deleted room", v)
	}
	list, others, err := s.Rooms()
	if err != nil || len(list) != 2 || len(others) != 1 || others[0].Name != "Terrace" || others[0].Used != 1 {
		t.Fatal(list, others, err)
	}
	if got, _ := s.Sessions(1); got[0].Room != "Main room, Music studio, Terrace" {
		t.Fatal("rooms of the session:", got[0].Room)
	}
	for _, bad := range []string{"", "Global", "new", "a/b", "a name that is much too long for a page"} {
		if s.SaveRoom("", bad, "☕") == nil {
			t.Fatal("accepted", bad)
		}
	}
	if s.SaveRoom("", "main ROOM", "☕") == nil {
		t.Fatal("accepted the same name twice")
	}
	if err := s.DeleteRoom("Music studio"); err != nil {
		t.Fatal(err)
	}
	if s.DeleteRoom("Main room") == nil {
		t.Fatal("deleted the last room")
	}
}

func TestWhen(t *testing.T) {
	s := newStore(t)
	if w := s.When(); w != (When{"", 480, 600}) {
		t.Fatal(w)
	}
	next := time.Now().AddDate(0, 0, 3).Format("2006-01-02")
	if err := s.SetWhen(When{next, 540, 660}); err != nil {
		t.Fatal(err)
	}
	if w := s.When(); w != (When{next, 540, 660}) {
		t.Fatal(w)
	}
	s.now = func() time.Time { return time.Now().AddDate(0, 0, 4) }
	if w := s.When(); w != (When{"", 540, 660}) {
		t.Fatal("a passed day is today again:", w)
	}
	if s.SetWhen(When{"2000-01-01", 540, 660}) == nil || s.SetWhen(When{"", 600, 600}) == nil {
		t.Fatal("accepted a bad date or time")
	}
}

// A database from before rooms were kept on each mark takes them from the sessions.
func TestRoomsUpgrade(t *testing.T) {
	path := filepath.Join(t.TempDir(), "old.db")
	db, err := sql.Open("sqlite", path)
	if err != nil {
		t.Fatal(err)
	}
	for _, q := range []string{schema,
		`INSERT INTO sessions(id,date,start_min,end_min,room,rev) VALUES('s','2026-12-01',480,600,'Lobby',1)`,
		`INSERT INTO presence(session_id,person_id,present,seen_at,manual,rev) VALUES('s','a',1,1,0,1),('s','b',1,1,1,1)`} {
		if _, err := db.Exec(q); err != nil {
			t.Fatal(err)
		}
	}
	db.Close()
	for range 2 {
		s, err := OpenStore(path)
		if err != nil {
			t.Fatal(err)
		}
		m, _ := s.Marks("s", 0)
		list, others, err := s.Rooms()
		rooms := map[string]string{}
		for _, x := range m {
			rooms[x.Person] = x.Room
		}
		if err != nil || rooms["a"] != "Lobby" || rooms["b"] != "" || len(list) != 1 || list[0].Name != firstRoom || len(others) != 1 {
			t.Fatal(rooms, list, others, err)
		}
		s.Close()
	}
}
