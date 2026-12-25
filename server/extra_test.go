package main

import (
	"testing"
	"time"
)

// at runs the store on a chosen day.
func at(s *Store, day string, hour int) {
	d, _ := time.ParseInLocation("2006-01-02", day, time.Local)
	s.now = func() time.Time { return d.Add(time.Duration(hour) * time.Hour) }
}

func countOn(t *testing.T, s *Store, day string, start int, ids ...string) Session {
	t.Helper()
	at(s, day, start/60)
	x, _, err := s.JoinSession(Session{Date: day, Start: start, End: start + 60}, false)
	if err != nil {
		t.Fatal(err)
	}
	for _, id := range ids {
		if _, err := s.AddMarks(x.ID, "P1", []Mark{{Person: id, At: s.now().UnixMilli()}}); err != nil {
			t.Fatal(err)
		}
	}
	return x
}

func ids(l []Away) (o []string) {
	for _, x := range l {
		o = append(o, x.ID)
	}
	return
}

func TestNoticeLearnsHabits(t *testing.T) {
	s := newStore(t)
	daily, sunday, gone, evening := add(t, s, "Daily", 1).ID, add(t, s, "Sunday", 2).ID, add(t, s, "Gone", 3).ID, add(t, s, "Evening", 4).ID
	d := time.Date(2026, 11, 2, 0, 0, 0, 0, time.UTC) // a Monday
	for i := range 35 {
		day := d.AddDate(0, 0, i)
		who := []string{daily}
		if day.Weekday() == time.Sunday {
			who = append(who, sunday)
		}
		if i < 30 {
			who = append(who, gone)
		}
		countOn(t, s, day.Format("2006-01-02"), 480, who...)
		countOn(t, s, day.Format("2006-01-02"), 1140, evening)
	}
	// Monday morning: Daily is expected, Gone still is, Sunday and Evening are not.
	x := countOn(t, s, "2026-12-07", 480)
	n, err := s.Notice(x.ID)
	if err != nil {
		t.Fatal(err)
	}
	if len(n.Expected) != 1 || n.Expected[0] != daily {
		t.Fatalf("Monday morning expects only Daily, got %v (daily %s gone %s)", n.Expected, daily, gone)
	}
	if a := ids(n.Away); len(a) != 1 || a[0] != gone || n.Away[0].Missed != 5 || n.Away[0].Last != "2026-12-01" {
		t.Fatalf("Gone missed five days, got %+v", n.Away)
	}
	for _, k := range n.Streak {
		if k.ID == daily && k.Days != 35 || k.ID == gone {
			t.Fatalf("wrong streak %+v", k)
		}
	}
	// Sunday morning: Sunday's streak counts Sundays only, and today itself is never part of it.
	x = countOn(t, s, "2026-12-13", 480, sunday)
	n, _ = s.Notice(x.ID)
	ok := false
	for _, e := range n.Expected {
		ok = ok || e == sunday
	}
	if !ok {
		t.Fatal("Sunday should be expected on a Sunday")
	}
	for _, k := range n.Streak {
		if k.ID == sunday && k.Days != 5 {
			t.Fatal("five Sundays in a row, got", k.Days)
		}
	}
	s.setMeta("notice", "0")
	if n, _ = s.Notice(x.ID); n.On || len(n.Expected)+len(n.Away)+len(n.Birthdays) != 0 {
		t.Fatal("switched off should say nothing")
	}
}

func TestBirthdays(t *testing.T) {
	for _, c := range []struct {
		born, from, want string
		age              int
	}{
		{"1998-05-14", "2026-05-14", "2026-05-14", 28}, {"1998-01-02", "2026-12-29", "2027-01-02", 29},
		{"2000-02-29", "2026-02-27", "2026-02-28", 26}, {"2000-02-29", "2028-02-28", "2028-02-29", 28},
	} {
		f, _ := time.Parse("2006-01-02", c.from)
		d, age, ok := nextBirthday(c.born, f)
		if !ok || d.Format("2006-01-02") != c.want || age != c.age {
			t.Errorf("%+v gave %s, %d", c, d.Format("2006-01-02"), age)
		}
	}
	if _, _, ok := nextBirthday("", time.Now()); ok {
		t.Error("no birthday set")
	}
}

func TestRollCall(t *testing.T) {
	s := newStore(t)
	a, b, c, late := add(t, s, "A", 1).ID, add(t, s, "B", 2).ID, add(t, s, "C", 3).ID, add(t, s, "Late", 4).ID
	at(s, "2026-12-07", 9)
	if _, err := s.PutRoll(RollCall{ID: "roll-none"}, "P1"); err == nil {
		t.Fatal("nobody counted yet, so there is nobody to call")
	}
	x := countOn(t, s, "2026-12-07", 480, a, b, c)
	at(s, "2026-12-07", 9)
	now := func() int64 { return s.now().UnixMilli() }
	r, err := s.PutRoll(RollCall{ID: "roll-one", Started: now()}, "P1")
	if f, n := r.tally(); err != nil || f != 0 || n != 3 {
		t.Fatal(r, err)
	}
	// A second phone starts its own and lands in the same one. Late was not counted today, so is extra.
	seen := func(id string, found, manual bool, ms int64) RollPerson {
		return RollPerson{Person: id, Found: found, Manual: manual, At: now() + ms - 1000}
	}
	r, err = s.PutRoll(RollCall{ID: "roll-two", Started: now(), Seen: []RollPerson{seen(a, true, false, 1), seen(late, true, false, 1)}}, "P2")
	if f, n := r.tally(); err != nil || r.ID != "roll-one" || f != 1 || n != 3 || len(r.People) != 4 {
		t.Fatal(r, err)
	}
	// Taken off by hand stays off for the camera, and the same message twice changes nothing.
	s.PutRoll(RollCall{ID: "roll-one", Seen: []RollPerson{seen(a, false, true, 10)}}, "P1")
	s.PutRoll(RollCall{ID: "roll-one", Seen: []RollPerson{seen(a, true, false, 20), seen(b, true, false, 20)}}, "P2")
	r, _ = s.PutRoll(RollCall{ID: "roll-one", Seen: []RollPerson{seen(b, true, false, 20)}}, "P3")
	if f, _ := r.tally(); f != 1 || r.People[1].Device != "P2" {
		t.Fatal("want only B, found by P2", r)
	}
	// A phone that was away and ended its own must not end this one.
	r, _ = s.PutRoll(RollCall{ID: "roll-away", Started: now(), Ended: now(), Seen: []RollPerson{seen(c, true, false, 0)}}, "P4")
	if f, _ := r.tally(); r.ID != "roll-one" || r.Ended != 0 || f != 2 || s.ActiveRoll() == nil {
		t.Fatal("still running with two found", r)
	}
	// Merging and removing people keeps the list right.
	if err := s.MergePeople(a, b); err != nil {
		t.Fatal(err)
	}
	if r := s.ActiveRoll(); len(r.People) != 3 {
		t.Fatal("B is A now", r)
	}
	r, _ = s.PutRoll(RollCall{ID: "roll-one", Ended: now()}, "P1")
	if r.Ended == 0 || s.ActiveRoll() != nil {
		t.Fatal("should have ended")
	}
	if m, _ := s.Marks(x.ID, 0); len(m) != 3 {
		t.Fatal("a roll call must not touch attendance")
	}
	at(s, "2026-12-07", 11)
	if r, _ = s.PutRoll(RollCall{ID: "roll-next", Started: now()}, "P1"); r.ID != "roll-next" {
		t.Fatal("a later roll call is a new one")
	}
	at(s, "2026-12-08", 1)
	if s.ActiveRoll() != nil {
		t.Fatal("a forgotten one ends by itself")
	}
}
