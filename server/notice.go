package main

import (
	"net/http"
	"sort"
	"time"
)

// What the app notices about people: who usually comes and is not here yet, who is
// back after a while, who has been missing. Worked out on this PC from days already
// counted, never stored and never sent anywhere but the paired phones.

const (
	lookBack  = 120 // days of history that say something about someone's habits
	recent    = 8   // of their own days, the ones that decide if they usually come
	missLimit = 3   // own days in a row before someone counts as missing
)

type Away struct {
	ID     string `json:"id"`
	Last   string `json:"last"`   // the last date they were here
	Missed int    `json:"missed"` // of their usual days since then
}

type Birthday struct {
	ID   string `json:"id"`
	Date string `json:"date"` // when it is this time around
	Age  int    `json:"age"`
}

type Notice struct {
	On        bool       `json:"on"`
	Expected  []string   `json:"expected"`  // usually here at this time on this weekday
	Streak    []Streak   `json:"streak"`    // own days in a row before today
	Away      []Away     `json:"away"`      // missing lately
	Birthdays []Birthday `json:"birthdays"` // today and the next six days
}

type Streak struct {
	ID   string `json:"id"`
	Days int    `json:"days"`
}

// habit reads one person's days, newest first. A person's own days are the weekdays
// they have come at least twice, so someone who comes on Sundays is not missed on Monday.
type habit struct {
	usual  bool // comes on this weekday, and most times lately
	streak int
	missed int
	last   string
	steady bool // came to most of their own days before the gap
}

func readHabit(counted []string, here map[string]bool, today time.Weekday) (h habit) {
	week := map[string]time.Weekday{}
	times := map[time.Weekday]int{}
	first := ""
	for _, d := range counted {
		t, err := time.Parse("2006-01-02", d)
		if err != nil {
			continue
		}
		week[d] = t.Weekday()
		if here[d] {
			times[t.Weekday()]++
			if h.last == "" {
				h.last = d
			}
			first = d
		}
	}
	own := []bool{}
	for _, d := range counted {
		if d >= first && first != "" && times[week[d]] >= 2 {
			own = append(own, here[d])
		}
	}
	for _, x := range own {
		if x {
			break
		}
		h.missed++
	}
	for _, x := range own {
		if !x {
			break
		}
		h.streak++
	}
	h.steady = most(own[h.missed:])
	h.usual = times[today] >= 2 && most(own)
	return
}

func most(own []bool) bool {
	own = own[:min(len(own), recent)]
	n := 0
	for _, x := range own {
		if x {
			n++
		}
	}
	return n >= 3 && n*10 >= len(own)*6
}

// nextBirthday gives the birthday on or after a day. 29 February is kept on the 28th in short years.
func nextBirthday(born string, from time.Time) (time.Time, int, bool) {
	b, err := time.Parse("2006-01-02", born)
	if err != nil {
		return b, 0, false
	}
	for y := from.Year(); ; y++ {
		d := time.Date(y, b.Month(), b.Day(), 0, 0, 0, 0, time.UTC)
		if d.Month() != b.Month() {
			d = d.AddDate(0, 0, -1)
		}
		if !d.Before(from) {
			return d, y - b.Year(), true
		}
	}
}

// Notice looks at sessions at the same time of day as the given one, so an evening
// group is not missed in the morning. Without a session it looks at all of them.
func (s *Store) Notice(session string) (Notice, error) {
	n := Notice{On: s.meta("notice") != "0", Expected: []string{}, Streak: []Streak{}, Away: []Away{}, Birthdays: []Birthday{}}
	if !n.On {
		return n, nil
	}
	date, start, end := s.now().Format("2006-01-02"), 0, 1440
	if session != "" {
		if l, err := scanSessions(s.db, `WHERE s.id=? AND s.deleted=0`, session); err != nil {
			return n, err
		} else if len(l) == 1 {
			date, start, end = l[0].Date, l[0].Start, l[0].End
		}
	}
	day, err := time.Parse("2006-01-02", date)
	if err != nil {
		return n, err
	}
	rows, err := s.db.Query(`SELECT DISTINCT s.date,x.person_id FROM presence x JOIN sessions s ON s.id=x.session_id
		WHERE x.present=1 AND s.deleted=0 AND s.date<? AND s.date>=? AND s.start_min<? AND s.end_min>? ORDER BY s.date DESC`, date, day.AddDate(0, 0, -lookBack).Format("2006-01-02"), end, start)
	if err != nil {
		return n, err
	}
	counted := []string{}
	here := map[string]map[string]bool{}
	for rows.Next() {
		var d, id string
		if err = rows.Scan(&d, &id); err != nil {
			break
		}
		if len(counted) == 0 || counted[len(counted)-1] != d {
			counted = append(counted, d)
		}
		if here[id] == nil {
			here[id] = map[string]bool{}
		}
		here[id][d] = true
	}
	rows.Close()
	if err == nil {
		err = rows.Err()
	}
	if err != nil {
		return n, err
	}
	people, err := s.db.Query(`SELECT id,birthday FROM people WHERE deleted=0 ORDER BY name COLLATE NOCASE`)
	if err != nil {
		return n, err
	}
	defer people.Close()
	for people.Next() {
		var id, born string
		if err := people.Scan(&id, &born); err != nil {
			return n, err
		}
		if d, age, ok := nextBirthday(born, day); ok && d.Sub(day) < 7*24*time.Hour {
			n.Birthdays = append(n.Birthdays, Birthday{id, d.Format("2006-01-02"), age})
		}
		if here[id] == nil {
			continue
		}
		h := readHabit(counted, here[id], day.Weekday())
		if h.usual {
			n.Expected = append(n.Expected, id)
		}
		if h.streak > 0 {
			n.Streak = append(n.Streak, Streak{id, h.streak})
		}
		if h.missed >= missLimit && h.steady {
			n.Away = append(n.Away, Away{id, h.last, h.missed})
		}
	}
	sort.SliceStable(n.Birthdays, func(i, j int) bool { return n.Birthdays[i].Date < n.Birthdays[j].Date })
	sort.SliceStable(n.Away, func(i, j int) bool { return n.Away[i].Missed > n.Away[j].Missed })
	return n, people.Err()
}

func (s *Server) hNotice(w http.ResponseWriter, r *http.Request) {
	s.st.mu.Lock()
	n, err := s.st.Notice(r.URL.Query().Get("session"))
	s.st.mu.Unlock()
	if err != nil {
		fail(w, 500, err)
		return
	}
	reply(w, 200, n)
}
