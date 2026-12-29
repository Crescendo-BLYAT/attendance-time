package main

import (
	"context"
	"crypto/hmac"
	"crypto/rand"
	"crypto/sha256"
	"database/sql"
	"encoding/base32"
	"encoding/hex"
	"encoding/json"
	"errors"
	"log"
	"net/http"
	"strconv"
	"strings"
	"sync"
	"time"
)

// ---- pairing ----

const codeLife = 5 * time.Minute

type Pairing struct {
	mu    sync.Mutex
	code  string
	until time.Time
	fails int
}

// New makes a one-time code. It is shown only on the PC.
func (p *Pairing) New() (string, time.Time) {
	p.mu.Lock()
	defer p.mu.Unlock()
	b := make([]byte, 5)
	rand.Read(b)
	p.code = strings.NewReplacer("O", "8", "I", "9").Replace(base32.StdEncoding.EncodeToString(b))
	p.until, p.fails = time.Now().Add(codeLife), 0
	return p.code[:4] + "-" + p.code[4:], p.until
}

func (p *Pairing) Active() bool {
	p.mu.Lock()
	defer p.mu.Unlock()
	return p.code != "" && time.Now().Before(p.until)
}

func (p *Pairing) Cancel() { p.mu.Lock(); p.code = ""; p.mu.Unlock() }

func proof(code, who, nonce, fp string) string {
	h := hmac.New(sha256.New, []byte(code))
	h.Write([]byte(who + "|" + nonce + "|" + fp))
	return hex.EncodeToString(h.Sum(nil))
}

// Use checks the phone's proof. The proof covers this server's certificate, so a
// machine sitting in between cannot pass it on. Returns the server's own proof.
func (p *Pairing) Use(nonce, got, fp string) (string, error) {
	p.mu.Lock()
	defer p.mu.Unlock()
	if p.code == "" || time.Now().After(p.until) {
		p.code = ""
		return "", errors.New("the pairing code has expired. Make a new one on the " + machine)
	}
	if len(nonce) < 16 || !hmac.Equal([]byte(got), []byte(proof(p.code, "phone", nonce, fp))) {
		if p.fails++; p.fails >= 5 {
			p.code = ""
			return "", errors.New("too many wrong tries. Make a new code on the " + machine)
		}
		return "", errors.New("the pairing code is not right")
	}
	r := proof(p.code, "server", nonce, fp)
	p.code = ""
	return r, nil
}

// ---- phone API (TLS) ----

type Server struct {
	st         *Store
	pair       Pairing
	helperPair Pairing // separate, so a phone code cannot make a helper
	locks      Locks
	fp         string // SHA-256 of the TLS certificate
	port       int
	version    string
	debug      *debugLog

	liveMu sync.Mutex
	live   map[string]liveInfo // device id -> what it is counting right now
	open   map[int]liveInfo    // the lines held open for pushing changes
	lines  int
}

type liveInfo struct {
	Device  string // only in open
	Session string
	At      time.Time
}

type ctxKey struct{}
type Device struct {
	ID       string `json:"id"`
	Name     string `json:"name"`
	PairedAt int64  `json:"pairedAt"`
	LastSeen int64  `json:"lastSeen"`
	Online   bool   `json:"online"`
	Counting string `json:"counting"`
	Code     string `json:"code"` // goes into the names of the strangers this phone adds
}

func sum(s string) string { h := sha256.Sum256([]byte(s)); return hex.EncodeToString(h[:]) }

func reply(w http.ResponseWriter, code int, v any) {
	w.Header().Set("Content-Type", "application/json")
	w.Header().Set("Cache-Control", "no-store")
	w.WriteHeader(code)
	json.NewEncoder(w).Encode(v)
}

func fail(w http.ResponseWriter, code int, err error) {
	log.Printf("answered %d: %v", code, err)
	reply(w, code, map[string]string{"error": err.Error()})
}

// failFor answers code when the phone should give up on this item, and 503 when it
// should keep it and send it again.
func failFor(w http.ResponseWriter, code int, err error) {
	var no Refusal
	if !errors.As(err, &no) {
		code = 503
	}
	fail(w, code, err)
}

func body(w http.ResponseWriter, r *http.Request, v any) bool {
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 1<<20)).Decode(v); err != nil {
		fail(w, 400, errors.New("the request could not be read"))
		return false
	}
	return true
}

func (s *Server) touch(id, session string) {
	s.liveMu.Lock()
	s.live[id] = liveInfo{Session: session, At: time.Now()}
	s.liveMu.Unlock()
}

func (s *Server) counting(session string) (n int) {
	for _, in := range s.connected() {
		if session != "" && in == session {
			n++
		}
	}
	return
}

func (s *Server) Devices() []Device {
	out := []Device{}
	on := s.connected()
	rows, err := s.st.db.Query(`SELECT id,name,paired_at,last_seen FROM devices ORDER BY name COLLATE NOCASE`)
	if err != nil {
		return out
	}
	defer rows.Close()
	for rows.Next() {
		var d Device
		rows.Scan(&d.ID, &d.Name, &d.PairedAt, &d.LastSeen)
		d.Counting, d.Online = on[d.ID]
		out = append(out, d)
	}
	rows.Close() // there is one connection to the database: it has to be free to make a code
	for i := range out {
		out[i].Code, _, _ = codeFor(s.st.db, out[i].ID)
	}
	return out
}

func (s *Server) auth(h func(http.ResponseWriter, *http.Request, Device)) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		tok := strings.TrimPrefix(r.Header.Get("Authorization"), "Bearer ")
		var d Device
		s.st.mu.Lock()
		err := s.st.db.QueryRow(`SELECT id,name,last_seen FROM devices WHERE token_hash=?`, sum(tok)).Scan(&d.ID, &d.Name, &d.LastSeen)
		s.st.mu.Unlock()
		if err != nil && !errors.Is(err, sql.ErrNoRows) {
			fail(w, 503, errors.New("the server is busy, try again")) // never reads as "not paired"
			return
		}
		if tok == "" || err != nil {
			fail(w, 401, errors.New("this phone is not paired"))
			return
		}
		if now := time.Now().UnixMilli(); now-d.LastSeen > 60000 {
			s.st.db.Exec(`UPDATE devices SET last_seen=? WHERE id=?`, now, d.ID)
		}
		h(w, r, d)
	}
}

func (s *Server) PhoneHandler() http.Handler {
	m := http.NewServeMux()
	m.HandleFunc("POST /v1/pair", s.hPair)
	m.HandleFunc("GET /v1/sync", s.auth(s.hSync))
	m.HandleFunc("GET /v1/events", s.auth(s.hEvents))
	m.HandleFunc("POST /v1/people", s.auth(s.hAddPerson))
	m.HandleFunc("POST /v1/unknown", s.auth(s.hUnknown))
	m.HandleFunc("POST /v1/person", s.auth(func(w http.ResponseWriter, r *http.Request, d Device) {
		var p Person
		if !body(w, r, &p) {
			return
		}
		if err := s.locks.Guard("phone:"+d.ID, d.Name, []string{p.ID}, func() error { return s.st.EditPerson(p) }); err != nil {
			fail(w, 400, err)
			return
		}
		reply(w, 200, map[string]bool{"ok": true})
	}))
	m.HandleFunc("POST /v1/merge", s.auth(func(w http.ResponseWriter, r *http.Request, d Device) {
		var q struct{ Keep, Drop string }
		if !body(w, r, &q) {
			return
		}
		if err := s.locks.Guard("phone:"+d.ID, d.Name, []string{q.Keep, q.Drop}, func() error { return s.st.MergePeople(q.Keep, q.Drop) }); err != nil {
			fail(w, 400, err)
			return
		}
		s.st.Log("%s merged two entries of the same person", d.Name)
		reply(w, 200, map[string]bool{"ok": true})
	}))
	m.HandleFunc("GET /v1/photo", s.auth(func(w http.ResponseWriter, r *http.Request, _ Device) { s.photo(w, r) }))
	m.HandleFunc("POST /v1/sessions/join", s.auth(s.hJoin))
	m.HandleFunc("POST /v1/review", s.auth(s.hReview))
	m.HandleFunc("POST /v1/marks", s.auth(s.hMarks))
	m.HandleFunc("POST /v1/marks/set", s.auth(s.hSet))
	m.HandleFunc("GET /v1/notice", s.auth(func(w http.ResponseWriter, r *http.Request, _ Device) { s.hNotice(w, r) }))
	m.HandleFunc("POST /v1/roll", s.auth(s.hRoll))
	m.HandleFunc("POST /v1/unpair", s.auth(func(w http.ResponseWriter, r *http.Request, d Device) {
		s.Unpair(d.ID)
		reply(w, 200, map[string]bool{"ok": true})
	}))
	return m
}

func (s *Server) hPair(w http.ResponseWriter, r *http.Request) {
	var q struct{ Nonce, Proof, Name string }
	if !body(w, r, &q) {
		return
	}
	back, err := s.pair.Use(q.Nonce, q.Proof, s.fp)
	if err != nil {
		fail(w, 403, err)
		return
	}
	name := strings.Join(strings.Fields(q.Name), " ")
	if name == "" {
		name = "Phone"
	}
	if n := []rune(name); len(n) > 40 {
		name = string(n[:40])
	}
	// Two phones with the same name would be hard to tell apart in the list.
	base := name
	for i := 2; ; i++ {
		var n int
		s.st.db.QueryRow(`SELECT COUNT(*) FROM devices WHERE name=? COLLATE NOCASE`, name).Scan(&n)
		if n == 0 {
			break
		}
		name = base + " (" + strconv.Itoa(i) + ")"
	}
	id, tok := newID(), newID()+newID()
	now := time.Now().UnixMilli()
	if _, err := s.st.db.Exec(`INSERT INTO devices(id,name,token_hash,paired_at,last_seen) VALUES(?,?,?,?,?)`, id, name, sum(tok), now, now); err != nil {
		fail(w, 500, err)
		return
	}
	s.st.Log("%s paired", name)
	reply(w, 200, map[string]string{"deviceId": id, "deviceName": name, "token": tok, "proof": back, "serverId": s.ID(), "serverName": s.Name()})
}

func (s *Server) ID() string { return s.fp[:16] }

func (s *Server) Name() string {
	if n := s.st.meta("name"); n != "" {
		return n
	}
	return hostName()
}

func (s *Server) Unpair(id string) error {
	err := one(s.st.db.Exec(`DELETE FROM devices WHERE id=?`, id))
	s.liveMu.Lock()
	delete(s.live, id)
	s.liveMu.Unlock()
	return err
}

// hSync returns everything that changed since the phone's last revision and waits
// up to 20 s when there is nothing yet, so a count on one phone shows on the rest at once.
func (s *Server) hSync(w http.ResponseWriter, r *http.Request, d Device) {
	q := r.URL.Query()
	since, _ := strconv.ParseInt(q.Get("since"), 10, 64)
	session := q.Get("session")
	wait, _ := strconv.Atoi(q.Get("wait"))
	if wait < 0 || wait > 20 {
		wait = 20
	}
	full := q.Get("epoch") != s.st.meta("epoch")
	if q.Get("counting") == "1" {
		s.touch(d.ID, session)
	} else {
		s.touch(d.ID, "")
	}
	ctx, cancel := context.WithTimeout(r.Context(), time.Duration(wait)*time.Second)
	defer cancel()
	for {
		wake := s.st.Wait()
		s.st.mu.Lock()
		rev := s.st.rev
		s.st.mu.Unlock()
		if full || rev > since || wait == 0 {
			break
		}
		select {
		case <-wake:
			continue
		case <-ctx.Done():
			wait = 0
			continue
		}
	}
	if r.Context().Err() != nil {
		return
	}
	s.st.mu.Lock()
	res, err := s.snapshot(d, q.Get("epoch"), since, session, q.Get("sessions") != "")
	s.st.mu.Unlock()
	if err != nil {
		fail(w, 500, err)
		return
	}
	reply(w, 200, res)
}

// snapshot is everything a phone needs to hear after revision since. Caller holds st.mu.
func (s *Server) snapshot(d Device, epoch string, since int64, session string, sessions bool) (map[string]any, error) {
	full := epoch != s.st.meta("epoch")
	if full {
		since = 0
	}
	people, err := s.st.People(since, !full)
	if err != nil {
		return nil, err
	}
	code, last, err := codeFor(s.st.db, d.ID)
	if err != nil {
		return nil, err
	}
	_, zone := s.st.now().Zone() // phones keep days and times by this, not by their own time zone
	res := map[string]any{"epoch": s.st.meta("epoch"), "rev": s.st.rev, "full": full, "now": time.Now().UnixMilli(), "zone": zone, "initial": s.st.meta("initial") == "1",
		"people": people, "serverName": s.Name(), "phones": len(s.Devices()), "counting": s.counting(session), "reviews": s.st.ReviewCount(), "code": code, "unknowns": last}
	if session != "" {
		// The session's own list is always sent whole: it is small and never out of step.
		if res["marks"], err = s.st.Marks(session, 0); err != nil {
			return nil, err
		}
		if l, _ := scanSessions(s.st.db, `WHERE s.id=?`, session); len(l) == 1 {
			res["session"] = l[0]
		}
	}
	rooms, _, err := s.st.Rooms()
	if err != nil {
		return nil, err
	}
	res["rooms"], res["when"] = rooms, s.st.When() // what a phone may choose, and when it counts
	res["roll"], res["noticing"] = s.st.ActiveRoll(), s.st.meta("notice") != "0"
	if res["here"], err = here(s.st.db, s.st.now().Format("2006-01-02")); err != nil { // a phone needs this to call the roll out of reach
		return nil, err
	}
	if sessions {
		res["sessions"], _ = s.st.Sessions(20)
	}
	return res, nil
}

func (s *Server) hAddPerson(w http.ResponseWriter, r *http.Request, d Device) {
	var q struct {
		Person
		Force bool `json:"force"`
	}
	if !body(w, r, &q) {
		return
	}
	q.Person.CreatedBy = d.Name
	p, err := s.st.AddPerson(q.Person, q.Force)
	var dup DuplicateError
	if errors.As(err, &dup) {
		reply(w, 409, map[string]string{"error": err.Error(), "id": dup.ID, "name": dup.Name})
		return
	}
	if err != nil {
		fail(w, 400, err)
		return
	}
	p.Faces, p.Photo = nil, nil
	reply(w, 200, p)
}

// hUnknown adds a face nobody has named yet and counts it in the same step.
func (s *Server) hUnknown(w http.ResponseWriter, r *http.Request, d Device) {
	var q struct {
		Person
		Session string `json:"session"`
		At      int64  `json:"at"`
		Room    string `json:"room"`
	}
	if !body(w, r, &q) {
		return
	}
	q.Person.CreatedBy = d.Name
	// A stranger seen outside the session's time is not added at all.
	if ok, err := s.st.Counts(q.Session, q.At); err != nil {
		fail(w, 503, err)
		return
	} else if !ok {
		failFor(w, 400, Refusal("seen outside the session's time"))
		return
	}
	p, err := s.st.AddUnknown(q.Person, d.ID)
	if err != nil {
		failFor(w, 400, err)
		return
	}
	res, err := s.st.AddMarks(q.Session, d.Name, []Mark{{Person: p.ID, At: q.At, Room: q.Room}})
	var no Refusal
	if errors.As(err, &no) {
		res = []MarkResult{{Person: p.ID, Status: "unknown"}} // session deleted meanwhile; the person stays
	} else if err != nil {
		fail(w, 503, err)
		return
	}
	p.Photo = nil
	reply(w, 200, map[string]any{"person": p, "result": res[0]})
}

// hReview keeps a face the phone was unsure about for someone to look at on the PC.
func (s *Server) hReview(w http.ResponseWriter, r *http.Request, d Device) {
	var q Review
	if !body(w, r, &q) {
		return
	}
	q.Device, q.Room = d.Name, cleanRoom(q.Room)
	if err := s.st.AddReview(q); err != nil {
		failFor(w, 400, err)
		return
	}
	reply(w, 200, map[string]bool{"ok": true})
}

func (s *Server) photo(w http.ResponseWriter, r *http.Request) {
	jpg(w, s.st.Photo(r.URL.Query().Get("id")))
}

func jpg(w http.ResponseWriter, b []byte) {
	if b == nil {
		fail(w, 404, errors.New("there is no photo of this person"))
		return
	}
	w.Header().Set("Content-Type", "image/jpeg")
	w.Header().Set("Cache-Control", "no-store")
	w.Write(b)
}

func (s *Server) hJoin(w http.ResponseWriter, r *http.Request, d Device) {
	var q struct {
		Session
		Late bool `json:"late"`
	}
	if !body(w, r, &q) {
		return
	}
	q.By, q.Room = d.Name, cleanRoom(q.Room)
	x, joined, err := s.st.JoinSession(q.Session, q.Late)
	if err != nil {
		fail(w, 400, err)
		return
	}
	reply(w, 200, map[string]any{"session": x, "joined": joined})
}

func (s *Server) hMarks(w http.ResponseWriter, r *http.Request, d Device) {
	var q struct {
		Session string `json:"session"`
		Marks   []Mark `json:"marks"`
	}
	if !body(w, r, &q) {
		return
	}
	res, err := s.st.AddMarks(q.Session, d.Name, q.Marks)
	if err != nil {
		failFor(w, 410, err)
		return
	}
	reply(w, 200, map[string]any{"results": res})
}

func (s *Server) hSet(w http.ResponseWriter, r *http.Request, d Device) {
	var q Mark
	if !body(w, r, &q) {
		return
	}
	if err := s.st.SetPresent(q.Session, q.Person, d.Name, q.Present, q.At); err != nil {
		failFor(w, 400, err)
		return
	}
	reply(w, 200, map[string]bool{"ok": true})
}
