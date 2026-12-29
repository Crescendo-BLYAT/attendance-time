package main

import (
	"testing"
	"time"
)

func TestOnlyTheSessionsTimeCounts(t *testing.T) {
	s := newStore(t)
	a, b, c, d := add(t, s, "Aisha", 1), add(t, s, "Budi", 2), add(t, s, "Citra", 3), add(t, s, "Dewi", 4)
	const day = "2026-12-20"
	clock, _ := time.ParseInLocation("2006-01-02 15:04", day+" 08:00", time.Local)
	ms := func(h, m int) int64 {
		return clock.Add(time.Duration((h-8)*60+m) * time.Minute).UnixMilli()
	}
	now := func(h, m int) { s.now = func() time.Time { return time.UnixMilli(ms(h, m)) } }
	now(8, 0)
	ask := Session{Date: day, Start: 480, End: 600}
	x, _, err := s.JoinSession(ask, false)
	if err != nil {
		t.Fatal(err)
	}
	mark := func(p Person, at int64) string {
		r, err := s.AddMarks(x.ID, "P1", []Mark{{Person: p.ID, At: at}})
		if err != nil {
			t.Fatal(err)
		}
		return r[0].Status
	}
	late := func(p Person) bool {
		l, _ := s.Marks(x.ID, 0)
		for _, m := range l {
			if m.Person == p.ID {
				return m.Late
			}
		}
		t.Fatal("not counted", p.Name)
		return false
	}

	// Ended early at 9:00 while a phone was away: what it saw later is thrown away.
	now(9, 0)
	s.CloseSession(x.ID, true)
	if mark(a, ms(8, 30)) != "counted" || mark(b, ms(9, 30)) != "unknown" {
		t.Fatal("the time on the count was not used")
	}
	// A new start in the same hours gets the ended session, not a new one.
	if got, joined, _ := s.JoinSession(ask, false); !joined || got.ID != x.ID || !got.Closed {
		t.Fatal("counting started over beside an ended session", got)
	}

	// Opened again after its end time, and counted there until ended once more.
	now(11, 0)
	s.CloseSession(x.ID, false)
	if got, joined, _ := s.JoinSession(ask, false); !joined || got.ID != x.ID || !got.Reopened {
		t.Fatal("the opened session cannot be joined", got)
	}
	now(11, 30)
	s.CloseSession(x.ID, true)
	if mark(b, ms(10, 30)) != "unknown" || mark(c, ms(11, 10)) != "counted" || mark(d, ms(11, 40)) != "unknown" {
		t.Fatal("wrong counts around the opened time")
	}
	if late(a) || !late(c) {
		t.Fatal("only the opened time is late")
	}

	// A mark by hand is orange only when made in opened time, also if a phone sends it later.
	if err := s.SetPresent(x.ID, d.ID, "PC", true, ms(11, 15)); err != nil || !late(d) {
		t.Fatal("a hand mark from the opened time should be orange", err)
	}
	if err := s.SetPresent(x.ID, b.ID, "PC", true); err != nil || late(b) {
		t.Fatal("a correction made afterwards is not orange", err)
	}

	for _, present := range []bool{false, true} {
		if err := s.SetPresent(x.ID, a.ID, "PC", present, ms(11, 15)); err != nil {
			t.Fatal(err)
		}
	}
	if late(a) {
		t.Fatal("ticking someone again must not change their colour")
	}

	f, err := s.Workbook("2026-12", 20)
	if err != nil {
		t.Fatal(err)
	}
	colour := func(cell string) string {
		if v, _ := f.GetCellValue("Global", cell); v != "●" {
			t.Fatal(cell, "has no dot")
		}
		id, _ := f.GetCellStyle("Global", cell)
		st, _ := f.GetStyle(id)
		return st.Font.Color
	}
	if colour("C3") == "F2801F" || colour("C5") != "F2801F" {
		t.Fatal("the opened time should be the orange dot")
	}
}

// With the time run out and nobody opening it, a longer time frame starts a session of its own.
func TestRunOutSessionIsNotJoined(t *testing.T) {
	s := newStore(t)
	at(s, "2026-12-20", 8)
	x, _, _ := s.JoinSession(Session{Date: "2026-12-20", Start: 480, End: 600}, false)
	at(s, "2026-12-20", 11)
	if y, joined, _ := s.JoinSession(Session{Date: "2026-12-20", Start: 480, End: 720}, false); joined || y.ID == x.ID {
		t.Fatal("joined a session whose time was over")
	}
}
