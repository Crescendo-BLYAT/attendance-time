package main

// Changes are pushed: a client opens one call and keeps it open, and the server
// writes to it only when something changed, so nobody has to keep asking. A short
// empty line now and then tells the client the line is still there.

import (
	"encoding/json"
	"fmt"
	"net/http"
	"os"
	"sort"
	"strconv"
	"strings"
	"time"
)

var (
	beat   = 10 * time.Second       // the longest a quiet line stays silent
	settle = 150 * time.Millisecond // changes that come together go out together
)

// Poke tells everyone listening that something changed which has no revision of
// its own, such as who is connected or a setting.
func (s *Store) Poke() {
	s.mu.Lock()
	defer s.mu.Unlock()
	s.notify()
}

// listen counts who has a line open. The others are told when someone comes or goes.
func (s *Server) listen(id, session string) (done func()) {
	s.liveMu.Lock()
	if s.open == nil {
		s.open = map[int]liveInfo{}
	}
	s.lines++
	n := s.lines
	s.open[n] = liveInfo{Device: id, Session: session}
	delete(s.live, id) // from here on the line itself says they are there
	s.liveMu.Unlock()
	s.st.Poke()
	return func() {
		s.liveMu.Lock()
		delete(s.open, n)
		s.liveMu.Unlock()
		s.st.Poke()
	}
}

// connected maps each connected device to the session it counts in, "" for none. A
// phone of an older version holds no line and is here for a while after each call.
func (s *Server) connected() map[string]string {
	s.liveMu.Lock()
	defer s.liveMu.Unlock()
	out := map[string]string{}
	for id, l := range s.live {
		if time.Since(l.At) < 40*time.Second {
			out[id] = l.Session
		}
	}
	for _, l := range s.open {
		if out[l.Device] == "" { // a line about to be replaced may still be open
			out[l.Device] = l.Session
		}
	}
	return out
}

// push writes to an open line until the other side goes. next gives what there is
// to say, or nil for nothing; it is asked at once and after every change.
func (s *Server) push(w http.ResponseWriter, r *http.Request, next func() ([]byte, error)) {
	rc := http.NewResponseController(w)
	w.Header().Set("Content-Type", "application/x-ndjson")
	w.Header().Set("Cache-Control", "no-store")
	// Tells the other side how soon silence means the server is gone.
	w.Header().Set("X-Beat", strconv.Itoa(int(beat/time.Second)))
	send := func(b []byte) bool {
		rc.SetWriteDeadline(time.Now().Add(30 * time.Second))
		if _, err := w.Write(append(b, '\n')); err != nil {
			return false
		}
		return rc.Flush() == nil
	}
	quiet := time.NewTicker(beat)
	defer quiet.Stop()
	for {
		wake := s.st.Wait() // taken first, so nothing is missed while next runs
		b, err := next()
		if err != nil {
			return // the client connects again and hears why
		}
		if b != nil {
			if !send(b) {
				return
			}
			quiet.Reset(beat)
		}
	idle:
		for {
			select {
			case <-wake:
				time.Sleep(settle)
				break idle
			case <-quiet.C:
				if !send(nil) {
					return
				}
			case <-r.Context().Done():
				return
			}
		}
	}
}

// hEvents is the phone's open line. Each line is what GET /v1/sync would answer.
func (s *Server) hEvents(w http.ResponseWriter, r *http.Request, d Device) {
	q := r.URL.Query()
	since, _ := strconv.ParseInt(q.Get("since"), 10, 64)
	epoch, session := q.Get("epoch"), q.Get("session")
	counting := ""
	if q.Get("counting") == "1" {
		counting = session
	}
	done := s.listen(d.ID, counting)
	defer done()
	defer func() { // "Last seen" is when the line ended, not when it opened
		s.st.mu.Lock()
		defer s.st.mu.Unlock()
		s.st.db.Exec(`UPDATE devices SET last_seen=? WHERE id=?`, time.Now().UnixMilli(), d.ID)
	}()
	last := ""
	s.push(w, r, func() ([]byte, error) {
		s.st.mu.Lock()
		defer s.st.mu.Unlock()
		// Unpaired meanwhile: end the line, and the next try is told so.
		var one int
		if err := s.st.db.QueryRow(`SELECT 1 FROM devices WHERE id=?`, d.ID).Scan(&one); err != nil {
			return nil, err
		}
		res, err := s.snapshot(d, epoch, since, session, true)
		if err != nil {
			return nil, err
		}
		// Nothing new for this phone: say nothing and leave its radio alone.
		same := map[string]any{}
		for k, v := range res {
			if k != "now" && k != "people" && k != "full" {
				same[k] = v
			}
		}
		key, err := json.Marshal(same)
		if err != nil {
			return nil, err
		}
		if string(key) == last && res["full"] == false && len(res["people"].([]Person)) == 0 {
			return nil, nil
		}
		last, epoch, since = string(key), res["epoch"].(string), res["rev"].(int64)
		return json.Marshal(res)
	})
}

// events is the open line of the window's pages: a number each time something
// changed, on which the page fetches what it shows.
func (a *Admin) events(w http.ResponseWriter, r *http.Request) {
	x := who(r)
	if x.helper {
		done := a.listen(x.id, "")
		defer done()
	}
	n := 0
	a.push(w, r, func() ([]byte, error) {
		if x.helper { // removed meanwhile: end the line
			a.st.mu.Lock()
			defer a.st.mu.Unlock()
			var one int
			if err := a.st.db.QueryRow(`SELECT 1 FROM helpers WHERE id=?`, strings.TrimPrefix(x.id, "helper:")).Scan(&one); err != nil {
				return nil, err
			}
		}
		n++
		return []byte(strconv.Itoa(n)), nil
	})
}

// pokes tells the open lines after a call that may have changed something.
func (s *Server) pokes(h http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		h.ServeHTTP(w, r)
		p := strings.TrimPrefix(r.URL.Path, "/h")
		// Holding a lock is told by watch, and only when the holder changes. A look
		// at what a cleanup would delete changes nothing.
		if r.Method == "POST" && p != "/a/lock" && p != "/a/clean" && s.st != nil {
			s.st.Poke()
		}
	})
}

func there(folder string) bool {
	fi, err := os.Stat(folder)
	return err == nil && fi.IsDir()
}

// outside is what can change with no call at all: the day, the clocks, a lock
// running out, the network, the backup drive being pulled out.
func (s *Server) outside() string {
	s.st.mu.Lock()
	folder := s.st.meta("backup_folder")
	_, zone := s.st.now().Zone()
	day := s.st.now().Format("2006-01-02")
	s.st.mu.Unlock()
	ips := append([]string{}, lanIPs()...)
	sort.Strings(ips)
	return fmt.Sprint(day, zone, ips, s.locks.Others(""), there(folder), len(s.st.Backups(folder)))
}

// watch looks at those on this machine; nothing goes over the network unless
// one of them changed.
func (s *Server) watch(every time.Duration) {
	was := s.outside()
	for range time.Tick(every) {
		if now := s.outside(); now != was {
			was = now
			s.st.Poke()
		}
	}
}
