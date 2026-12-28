package main

// Helpers are other PCs and tablets that manage the list kept here. They see the
// same pages as the window on this machine, over the same TLS port as the phones,
// minus backups, settings and pairing.

import (
	"context"
	"database/sql"
	"errors"
	"fmt"
	"net/http"
	"strconv"
	"strings"
	"time"
)

const helperSchema = `
CREATE TABLE IF NOT EXISTS helpers(id TEXT PRIMARY KEY, name TEXT NOT NULL, kind TEXT NOT NULL, token_hash TEXT NOT NULL UNIQUE, paired_at INTEGER NOT NULL, last_seen INTEGER NOT NULL);
`

type Helper struct {
	ID       string `json:"id"`
	Name     string `json:"name"`
	Kind     string `json:"kind"` // PC or tablet
	LastSeen int64  `json:"lastSeen"`
	Online   bool   `json:"online"`
}

// actor is who is asking: a helper, or (with no helper set) this machine itself.
type actor struct {
	id, name string
	helper   bool
}

type actorKey struct{}

func who(r *http.Request) actor {
	if a, ok := r.Context().Value(actorKey{}).(actor); ok {
		return a
	}
	return actor{id: "server", name: "The server " + machine}
}

// helperMay lists everything a helper may call. All else stays on the server.
var helperMay = map[string]bool{
	"GET /a/state": true, "GET /a/photo": true, "GET /a/duplicates": true, "GET /a/marks": true, "GET /a/reviews": true,
	"GET /a/events": true, "GET /a/alike": true, "GET /a/review/photo": true, "GET /a/month": true, "GET /a/extra": true,
	"POST /a/lock": true, "POST /a/move": true, "POST /a/person": true, "POST /a/person/remove": true, "POST /a/merge": true,
	"POST /a/mark": true, "POST /a/session/close": true, "POST /a/session/delete": true, "POST /a/initial/end": true,
	"POST /a/review": true, "POST /a/roll": true,
	"POST /a/group/closest": true, "POST /a/group/face": true, "POST /a/group/undo": true,
}

func (s *Server) Helpers() []Helper {
	out := []Helper{}
	rows, err := s.st.db.Query(`SELECT id,name,kind,last_seen FROM helpers ORDER BY name COLLATE NOCASE`)
	if err != nil {
		return out
	}
	defer rows.Close()
	for rows.Next() {
		var h Helper
		rows.Scan(&h.ID, &h.Name, &h.Kind, &h.LastSeen)
		s.liveMu.Lock()
		l, ok := s.live["helper:"+h.ID]
		h.Online = ok && time.Since(l.At) < 15*time.Second
		for _, l := range s.open {
			h.Online = h.Online || l.Device == "helper:"+h.ID
		}
		s.liveMu.Unlock()
		out = append(out, h)
	}
	return out
}

func (s *Server) RemoveHelper(id string) error {
	err := one(s.st.db.Exec(`DELETE FROM helpers WHERE id=?`, id))
	s.locks.Release("helper:" + id)
	return err
}

func (a *Admin) hHelperPair(w http.ResponseWriter, r *http.Request) {
	var q struct{ Nonce, Proof, Name, Kind string }
	if !body(w, r, &q) {
		return
	}
	back, err := a.helperPair.Use(q.Nonce, q.Proof, a.fp)
	if err != nil {
		fail(w, 403, err)
		return
	}
	name := strings.Join(strings.Fields(q.Name), " ")
	if n := []rune(name); len(n) > 30 {
		name = string(n[:30])
	}
	if name == "" {
		name = "Helper"
	}
	if q.Kind != "tablet" {
		q.Kind = "PC"
	}
	// Two helpers with the same name would be hard to tell apart.
	base := name
	for i := 2; ; i++ {
		var n int
		a.st.db.QueryRow(`SELECT COUNT(*) FROM helpers WHERE name=? COLLATE NOCASE`, name).Scan(&n)
		if n == 0 {
			break
		}
		name = base + " (" + strconv.Itoa(i) + ")"
	}
	id, tok := newID(), newID()+newID()
	now := time.Now().UnixMilli()
	if _, err := a.st.db.Exec(`INSERT INTO helpers(id,name,kind,token_hash,paired_at,last_seen) VALUES(?,?,?,?,?,?)`, id, name, q.Kind, sum(tok), now, now); err != nil {
		fail(w, 500, err)
		return
	}
	a.st.Log("%s joined as a helper", name)
	reply(w, 200, map[string]string{"token": tok, "name": name, "proof": back, "serverId": a.ID(), "serverName": a.Name()})
}

// Network is what the server offers on the local network: the phones' calls, and
// under /h/ the helpers'.
func (a *Admin) Network() http.Handler {
	m := http.NewServeMux()
	m.Handle("/", a.PhoneHandler())
	m.HandleFunc("POST /h/pair", a.hHelperPair)
	pages := a.pages()
	m.HandleFunc("/h/", func(w http.ResponseWriter, r *http.Request) {
		tok := strings.TrimPrefix(r.Header.Get("Authorization"), "Bearer ")
		h := actor{helper: true}
		var seen int64
		a.st.mu.Lock()
		err := a.st.db.QueryRow(`SELECT id,name,last_seen FROM helpers WHERE token_hash=?`, sum(tok)).Scan(&h.id, &h.name, &seen)
		a.st.mu.Unlock()
		if err != nil && !errors.Is(err, sql.ErrNoRows) {
			fail(w, 503, errors.New("the server is busy, try again"))
			return
		}
		if tok == "" || err != nil {
			fail(w, 401, errors.New("this "+"device is no longer a helper of this server"))
			return
		}
		if r.Method == "POST" && r.URL.Path == "/h/leave" {
			a.RemoveHelper(h.id)
			a.st.Log("%s left", h.name)
			reply(w, 200, map[string]bool{"ok": true})
			return
		}
		path := strings.TrimPrefix(r.URL.Path, "/h")
		if strings.HasPrefix(path, "/a/") && !helperMay[r.Method+" "+path] {
			fail(w, 403, errors.New("only the server can do that"))
			return
		}
		h.id = "helper:" + h.id
		a.touch(h.id, "")
		if now := time.Now().UnixMilli(); now-seen > 60000 {
			a.st.db.Exec(`UPDATE helpers SET last_seen=? WHERE token_hash=?`, now, sum(tok))
		}
		r2 := r.Clone(context.WithValue(r.Context(), actorKey{}, h))
		r2.URL.Path, r2.URL.RawPath = path, ""
		pages.ServeHTTP(w, r2)
	})
	return a.pokes(m)
}

// adminHelpers adds the calls about helpers and edit locks to the window.
func (a *Admin) adminHelpers(do func(string, func(http.ResponseWriter, *http.Request))) {
	do("POST /a/lock", func(w http.ResponseWriter, r *http.Request) {
		var q struct {
			IDs  []string
			Take bool
		}
		if !body(w, r, &q) {
			return
		}
		x := who(r)
		if len(q.IDs) > 2 {
			fail(w, 400, errors.New("too many at once"))
			return
		}
		// Only the server itself may take an entry over.
		was := fmt.Sprint(a.locks.Others(""))
		if err := a.locks.Hold(x.id, x.name, q.IDs, q.Take && !x.helper); err != nil {
			fail(w, 409, err)
			return
		}
		// Renewing a lock is not news; taking or leaving one is.
		if fmt.Sprint(a.locks.Others("")) != was {
			a.st.Poke()
		}
		reply(w, 200, map[string]bool{"ok": true})
	})
	do("POST /a/helper/pair", func(w http.ResponseWriter, r *http.Request) {
		code, until := a.helperPair.New()
		reply(w, 200, map[string]any{"code": code, "until": until.UnixMilli(), "ips": lanIPs(), "port": a.port})
	})
	do("POST /a/helper/cancel", func(w http.ResponseWriter, r *http.Request) {
		a.helperPair.Cancel()
		reply(w, 200, map[string]bool{"ok": true})
	})
	do("POST /a/helper/remove", func(w http.ResponseWriter, r *http.Request) {
		var q struct{ ID string }
		if !body(w, r, &q) {
			return
		}
		if err := a.RemoveHelper(q.ID); err != nil {
			fail(w, 400, err)
			return
		}
		reply(w, 200, map[string]bool{"ok": true})
	})
}
