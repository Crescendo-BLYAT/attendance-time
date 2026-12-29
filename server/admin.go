package main

import (
	"bytes"
	"crypto/subtle"
	"embed"
	"encoding/base64"
	"errors"
	"fmt"
	"net"
	"net/http"
	"net/url"
	"os"
	"path/filepath"
	"sort"
	"strconv"
	"strings"
	"time"

	qrcode "github.com/skip2/go-qrcode"
)

//go:embed web
var web embed.FS

// Admin serves the window on this PC only. Every call needs the token the window
// was opened with, so other programs' web pages cannot reach it.
type Admin struct {
	*Server
	token string
	sys   System
}

// System is what the window needs from Windows.
type System interface {
	Open(path string) error
	Reveal(path string) error
	Autostart() bool
	SetAutostart(on bool) error
	FollowAutostart() error
	AllowFirewall(port int) error
}

// lanIPs lists the addresses phones can use, best first. Android hides them from
// programs, so there the app around the server passes them in.
var lanIPs = func() []string {
	type c struct {
		ip    string
		score int
	}
	l := []c{}
	ifs, _ := net.Interfaces()
	for _, i := range ifs {
		if i.Flags&net.FlagUp == 0 || i.Flags&net.FlagLoopback != 0 {
			continue
		}
		n := strings.ToLower(i.Name)
		score := 0
		for _, v := range []string{"virtual", "vethernet", "vmware", "docker", "wsl", "vpn", "tailscale", "bluetooth"} {
			if strings.Contains(n, v) {
				score = 1
			}
		}
		as, _ := i.Addrs()
		for _, a := range as {
			if p, ok := a.(*net.IPNet); ok && p.IP.To4() != nil && p.IP.IsPrivate() {
				l = append(l, c{p.IP.String(), score})
			}
		}
	}
	sort.SliceStable(l, func(a, b int) bool { return l[a].score < l[b].score })
	out := []string{}
	for _, x := range l {
		out = append(out, x.ip)
	}
	return out
}

// Handler serves the window on this machine.
func (a *Admin) Handler() http.Handler {
	m := a.pokes(a.pages())
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		// Only the loopback name, so a web page cannot point its own domain here.
		if h, _, _ := net.SplitHostPort(r.Host); h != "127.0.0.1" {
			http.Error(w, "forbidden", 403)
			return
		}
		m.ServeHTTP(w, r)
	})
}

// pages are the window's pages and calls, also used by helpers.
func (a *Admin) pages() *http.ServeMux {
	m := http.NewServeMux()
	page := func(name, typ string) http.HandlerFunc {
		return func(w http.ResponseWriter, r *http.Request) {
			b, _ := web.ReadFile("web/" + name)
			w.Header().Set("Content-Type", typ)
			w.Header().Set("Cache-Control", "no-store")
			w.Header().Set("Content-Security-Policy", "default-src 'self'; script-src 'self' 'wasm-unsafe-eval'; img-src 'self' data: blob:; style-src 'self' 'unsafe-inline'; frame-ancestors 'none'")
			w.Write(b)
		}
	}
	m.HandleFunc("GET /{$}", page("index.html", "text/html; charset=utf-8"))
	m.HandleFunc("GET /tablet", page("tablet.html", "text/html; charset=utf-8"))
	m.HandleFunc("GET /tablet.css", page("tablet.css", "text/css; charset=utf-8"))
	m.HandleFunc("GET /tablet.js", page("tablet.js", "text/javascript; charset=utf-8"))
	m.HandleFunc("GET /pages.css", page("pages.css", "text/css; charset=utf-8"))
	m.HandleFunc("GET /pages.js", page("pages.js", "text/javascript; charset=utf-8"))
	m.HandleFunc("GET /app.css", page("app.css", "text/css; charset=utf-8"))
	m.HandleFunc("GET /app.js", page("app.js", "text/javascript; charset=utf-8"))
	m.HandleFunc("GET /extra.js", page("extra.js", "text/javascript; charset=utf-8"))
	m.HandleFunc("GET /roomart.js", page("roomart.js", "text/javascript; charset=utf-8"))
	m.HandleFunc("GET /clock.png", page("clock.png", "image/png"))
	m.HandleFunc("GET /clock-light.png", page("clock-light.png", "image/png"))
	m.HandleFunc("GET /wall.jpg", page("wall.jpg", "image/jpeg"))
	m.HandleFunc("GET /inter.woff2", page("inter.woff2", "font/woff2"))
	for _, n := range []string{"sticker.png", "logo_kofi.png", "logo_paypal.png", "logo_reddit.png"} {
		m.HandleFunc("GET /"+n, page(n, "image/png"))
	}

	do := func(path string, fn func(w http.ResponseWriter, r *http.Request)) {
		m.HandleFunc(path, func(w http.ResponseWriter, r *http.Request) {
			if !who(r).helper && subtle.ConstantTimeCompare([]byte(r.Header.Get("X-Token")), []byte(a.token)) != 1 {
				fail(w, 403, errors.New("open Attendance Server from its icon"))
				return
			}
			fn(w, r)
		})
	}
	done := func(w http.ResponseWriter, err error) {
		if err != nil {
			fail(w, 400, err)
			return
		}
		reply(w, 200, map[string]bool{"ok": true})
	}
	a.adminExtra(do)
	a.adminRooms(do, done)
	a.adminHelpers(do)
	a.adminGroup(m, page, do)
	do("GET /a/state", a.state)
	do("GET /a/events", a.events)
	do("GET /local/update", func(w http.ResponseWriter, r *http.Request) { replyUpdate(w, r, "Server") })
	do("POST /a/pair", func(w http.ResponseWriter, r *http.Request) {
		ips := lanIPs()
		code, until := a.pair.New()
		q := url.Values{"h": {strings.Join(ips, ",")}, "p": {strconv.Itoa(a.port)}, "f": {a.fp}, "c": {strings.ReplaceAll(code, "-", "")}}
		png, err := qrcode.Encode("attend://pair?"+q.Encode(), qrcode.Medium, 520)
		if err != nil {
			fail(w, 500, err)
			return
		}
		reply(w, 200, map[string]any{"code": code, "until": until.UnixMilli(), "qr": "data:image/png;base64," + base64.StdEncoding.EncodeToString(png), "ips": ips, "port": a.port})
	})
	do("POST /a/pair/cancel", func(w http.ResponseWriter, r *http.Request) { a.pair.Cancel(); done(w, nil) })
	do("POST /a/unpair", func(w http.ResponseWriter, r *http.Request) {
		var q struct{ ID string }
		if body(w, r, &q) {
			done(w, a.Unpair(q.ID))
		}
	})
	// change runs an edit of people unless someone else is editing them, and names
	// helpers in the activity list.
	change := func(w http.ResponseWriter, r *http.Request, ids []string, what string, fn func() error) {
		x := who(r)
		err := a.locks.Guard(x.id, x.name, ids, fn)
		if err != nil && err.Error() == "not found" {
			err = errors.New("this entry was already removed or merged")
		}
		if err == nil && what != "" {
			if x.helper {
				what = x.name + ": " + what
			}
			a.st.Log("%s", what)
		}
		done(w, err)
	}
	do("POST /a/move", func(w http.ResponseWriter, r *http.Request) {
		var q struct {
			IDs    []string
			Status string
		}
		if body(w, r, &q) {
			page := map[string]string{"regular": "Regular", "new": "New"}[q.Status]
			change(w, r, q.IDs, fmt.Sprintf("Moved %d to %s", len(q.IDs), page), func() error { return a.st.SetStatus(q.IDs, q.Status) })
		}
	})
	do("POST /a/person", func(w http.ResponseWriter, r *http.Request) {
		var q struct {
			Person
			Was *Person `json:"was"` // what the sender saw before typing; tagged so it wins over Person.Was
		}
		if !body(w, r, &q) {
			return
		}
		var now *Person
		x := who(r)
		what := ""
		if x.helper {
			what = "Edited " + q.Name
		}
		a.locks.mu.Lock()
		by := a.locks.by[q.ID]
		a.locks.mu.Unlock()
		stale := errors.New("changed")
		err := a.locks.Guard(x.id, x.name, []string{q.ID}, func() error {
			if q.Was != nil {
				var p Person
				a.st.mu.Lock()
				err := a.st.db.QueryRow(`SELECT name,birthday,gender FROM people WHERE id=? AND deleted=0`, q.ID).Scan(&p.Name, &p.Birthday, &p.Gender)
				a.st.mu.Unlock()
				if err == nil && (p.Name != q.Was.Name || p.Birthday != q.Was.Birthday || p.Gender != q.Was.Gender) {
					now = &p
					return stale
				}
			}
			return a.st.EditPerson(q.Person)
		})
		if errors.Is(err, stale) {
			if by == "" {
				by = "Someone"
			}
			reply(w, 409, map[string]any{"error": by + " changed this person first", "code": "stale", "by": by, "now": now})
			return
		}
		if err != nil && err.Error() == "not found" {
			err = errors.New("this entry was already removed or merged")
		}
		if err == nil && what != "" {
			a.st.Log("%s: %s", x.name, what)
		}
		done(w, err)
	})
	do("POST /a/person/remove", func(w http.ResponseWriter, r *http.Request) {
		var q struct{ ID string }
		if body(w, r, &q) {
			change(w, r, []string{q.ID}, "Removed one person and their face data", func() error { return a.st.RemovePerson(q.ID) })
		}
	})
	do("GET /a/photo", a.photo)
	do("GET /a/duplicates", func(w http.ResponseWriter, r *http.Request) {
		l, err := a.st.Duplicates()
		if err != nil {
			fail(w, 500, err)
			return
		}
		reply(w, 200, l)
	})
	do("POST /a/merge", func(w http.ResponseWriter, r *http.Request) {
		var q struct{ Keep, Drop string }
		if body(w, r, &q) {
			change(w, r, []string{q.Keep, q.Drop}, "Merged two entries of the same person", func() error { return a.st.MergePeople(q.Keep, q.Drop) })
		}
	})
	do("GET /a/marks", func(w http.ResponseWriter, r *http.Request) {
		l, err := a.st.Marks(r.URL.Query().Get("session"), 0)
		if err != nil {
			fail(w, 500, err)
			return
		}
		reply(w, 200, l)
	})
	do("POST /a/mark", func(w http.ResponseWriter, r *http.Request) {
		var q Mark
		if body(w, r, &q) {
			done(w, a.st.SetPresent(q.Session, q.Person, by(r), q.Present))
		}
	})
	do("POST /a/session/close", func(w http.ResponseWriter, r *http.Request) {
		var q struct {
			ID     string
			Closed bool
		}
		if body(w, r, &q) {
			err := a.st.CloseSession(q.ID, q.Closed)
			a.st.EndInitialIfDue()
			done(w, err)
		}
	})
	do("POST /a/session/delete", func(w http.ResponseWriter, r *http.Request) {
		var q struct{ ID string }
		if body(w, r, &q) {
			err := a.st.DeleteSession(q.ID)
			if err == nil {
				a.st.Log("%s deleted one session", who(r).name)
			}
			done(w, err)
		}
	})
	do("POST /a/initial/end", func(w http.ResponseWriter, r *http.Request) {
		err := a.st.SetInitial(false)
		if err == nil {
			a.st.Log("Initial scan finished. New people now go to the New page.")
		}
		done(w, err)
	})
	do("POST /a/startover", func(w http.ResponseWriter, r *http.Request) {
		var q struct {
			Keep    bool
			Confirm string
		}
		if !body(w, r, &q) {
			return
		}
		if !q.Keep && q.Confirm != "ERASE" {
			fail(w, 400, errors.New("type ERASE to confirm"))
			return
		}
		err := a.st.StartOver(q.Keep)
		if err == nil {
			a.st.Log("Started over. The initial scan is open.")
		}
		done(w, err)
	})
	do("POST /a/compact", func(w http.ResponseWriter, r *http.Request) {
		b, n, err := a.st.Compact()
		if err != nil {
			fail(w, 500, err)
			return
		}
		a.st.Log("Database compacted")
		reply(w, 200, map[string]int64{"before": b, "after": n})
	})
	do("POST /a/check", func(w http.ResponseWriter, r *http.Request) {
		a.st.mu.Lock()
		err := a.st.check()
		a.st.mu.Unlock()
		done(w, err)
	})
	do("POST /a/clean", func(w http.ResponseWriter, r *http.Request) {
		var q struct {
			CleanPlan
			Run bool
		}
		if !body(w, r, &q) {
			return
		}
		c, err := a.st.Clean(q.CleanPlan, q.Run)
		if err != nil {
			fail(w, 400, err)
			return
		}
		if q.Run {
			a.st.Log("Cleanup finished")
		}
		reply(w, 200, c)
	})
	do("GET /a/reviews", func(w http.ResponseWriter, r *http.Request) {
		l, err := a.st.Reviews()
		if err != nil {
			fail(w, 500, err)
			return
		}
		reply(w, 200, l)
	})
	do("GET /a/alike", func(w http.ResponseWriter, r *http.Request) {
		l, err := a.st.Alike(r.URL.Query().Get("id"))
		if err != nil {
			fail(w, 500, err)
			return
		}
		reply(w, 200, l)
	})
	do("GET /a/review/photo", func(w http.ResponseWriter, r *http.Request) { jpg(w, a.st.ReviewPhoto(r.URL.Query().Get("id"))) })
	do("POST /a/review", func(w http.ResponseWriter, r *http.Request) {
		var q struct {
			ID, Person, Name string
			Drop             bool
		}
		if !body(w, r, &q) {
			return
		}
		if q.Drop {
			done(w, a.st.DropReview(q.ID))
			return
		}
		done(w, a.st.SettleReview(q.ID, q.Person, q.Name))
	})
	do("POST /a/backup/folder", func(w http.ResponseWriter, r *http.Request) {
		var q struct{ Folder string }
		if !body(w, r, &q) {
			return
		}
		err := a.st.SetBackupFolder(q.Folder)
		if err == nil {
			err = a.st.Mirror()
		}
		done(w, err)
	})
	do("GET /a/backup/code", func(w http.ResponseWriter, r *http.Request) {
		c, err := a.st.RecoveryCode()
		if err != nil {
			fail(w, 500, err)
			return
		}
		reply(w, 200, map[string]string{"code": c})
	})
	do("POST /a/backup", func(w http.ResponseWriter, r *http.Request) {
		b, err := a.st.Backup("manual")
		if err != nil {
			fail(w, 500, err)
			return
		}
		a.st.Log("Backup made")
		if err := a.st.Mirror(); err != nil {
			fail(w, 500, errors.New("The backup was made on this "+machine+", but "+err.Error()))
			return
		}
		reply(w, 200, b)
	})
	do("POST /a/restore", func(w http.ResponseWriter, r *http.Request) {
		var q struct{ Name, Code string }
		if body(w, r, &q) {
			err := a.st.Restore(q.Name, q.Code)
			if errors.Is(err, errCode) {
				reply(w, 409, map[string]any{"error": err.Error(), "code": true})
				return
			}
			if err == nil {
				a.st.Log("Restored a backup")
			}
			done(w, err)
		}
	})
	do("POST /a/export", a.saveExport)
	do("GET /a/sheet", a.export)
	do("GET /a/month", a.hMonth)
	do("POST /a/settings", func(w http.ResponseWriter, r *http.Request) {
		var q struct {
			Name       string
			AutoMonths int
			Autostart  bool
			Debug      bool
		}
		if !body(w, r, &q) {
			return
		}
		n := strings.TrimSpace(q.Name)
		if n == "" || len([]rune(n)) > 40 || q.AutoMonths < 0 || (q.AutoMonths > 0 && q.AutoMonths < 3) {
			fail(w, 400, errors.New("enter a name of up to 40 characters"))
			return
		}
		a.st.setMeta("name", n)
		a.st.setMeta("auto_months", strconv.Itoa(q.AutoMonths))
		on := "0"
		if q.Debug {
			on = "1"
		}
		a.st.setMeta("debug", on)
		if err := a.debug.Set(q.Debug); err != nil {
			fail(w, 500, err)
			return
		}
		done(w, a.sys.SetAutostart(q.Autostart))
	})
	do("POST /a/open", func(w http.ResponseWriter, r *http.Request) {
		os.MkdirAll(a.st.backupDir(), 0o700)
		done(w, a.sys.Open(a.st.backupDir()))
	})
	do("POST /a/firewall", func(w http.ResponseWriter, r *http.Request) { done(w, a.sys.AllowFirewall(a.port)) })

	return m
}

func (a *Admin) state(w http.ResponseWriter, r *http.Request) {
	a.st.mu.Lock()
	people, err := a.st.People(0, false)
	if err != nil {
		a.st.mu.Unlock()
		fail(w, 500, err)
		return
	}
	for i := range people {
		people[i].Faces = nil
	}
	sessions, _ := a.st.Sessions(100)
	type entry struct {
		At   int64  `json:"at"`
		Text string `json:"text"`
	}
	logs := []entry{}
	if rows, err := a.st.db.Query(`SELECT at,text FROM log ORDER BY id DESC LIMIT 40`); err == nil {
		for rows.Next() {
			var e entry
			rows.Scan(&e.At, &e.Text)
			logs = append(logs, e)
		}
		rows.Close()
	}
	rooms, others, err := a.st.Rooms()
	if err != nil {
		a.st.mu.Unlock()
		fail(w, 500, err)
		return
	}
	months, _ := strconv.Atoi(a.st.meta("auto_months"))
	res := map[string]any{"name": a.Name(), "initial": a.st.meta("initial") == "1", "people": people, "sessions": sessions, "log": logs,
		"rev": a.st.rev, "size": a.st.size(), "autoMonths": months, "debug": a.st.meta("debug") == "1", "reviews": a.st.ReviewCount(), "rooms": rooms, "otherRooms": others, "when": a.st.When()}
	folder := a.st.meta("backup_folder")
	a.st.mu.Unlock()
	res["devices"], res["backups"], res["ips"], res["port"] = a.Devices(), a.st.Backups(folder), lanIPs(), a.port
	res["backupFolder"] = folder
	if fi, err := os.Stat(folder); folder != "" {
		res["backupFolderOk"] = err == nil && fi.IsDir()
	}
	x := who(r)
	res["locks"] = a.locks.Others(x.id)
	res["pairing"], res["autostart"], res["version"], res["now"] = a.pair.Active(), a.sys.Autostart(), a.version, time.Now().UnixMilli()
	if x.helper {
		// What only the server's own window needs stays there.
		delete(res, "log")
		delete(res, "backupFolderOk")
		res["backups"], res["backupFolder"], res["helper"] = []any{}, "", x.name
	} else {
		res["helpers"], res["helperPairing"] = a.Helpers(), a.helperPair.Active()
	}
	reply(w, 200, res)
}

// by is the name an attendance correction is filed under.
func by(r *http.Request) string {
	if x := who(r); x.helper {
		return x.name
	}
	return "this " + machine
}

func (a *Admin) saveExport(w http.ResponseWriter, r *http.Request) {
	var q struct {
		Month string
		Days  []int // empty for the whole month
	}
	if !body(w, r, &q) {
		return
	}
	f, err := a.st.Workbook(q.Month, q.Days...)
	if err != nil {
		fail(w, 400, err)
		return
	}
	defer f.Close()
	var buf bytes.Buffer
	if err = f.Write(&buf); err != nil {
		fail(w, 500, err)
		return
	}
	saveDownload(w, a.sys, sheetName(q.Month, len(q.Days) > 0), buf.Bytes())
}

// saveDownload puts the month's sheet in Downloads and shows it.
func saveDownload(w http.ResponseWriter, sys System, base string, file []byte) {
	home, _ := os.UserHomeDir()
	dir := filepath.Join(home, "Downloads")
	if fi, err := os.Stat(dir); err != nil || !fi.IsDir() {
		dir = home
	}
	for i := 1; ; i++ {
		name := base + ".xlsx"
		if i > 1 {
			name = fmt.Sprintf("%s (%d).xlsx", base, i)
		}
		p := filepath.Join(dir, name)
		out, err := os.OpenFile(p, os.O_CREATE|os.O_EXCL|os.O_WRONLY, 0o644)
		if errors.Is(err, os.ErrExist) && i < 200 {
			continue
		}
		if err == nil {
			_, err = out.Write(file)
			out.Close()
		}
		if err != nil {
			fail(w, 500, err)
			return
		}
		sys.Reveal(p)
		reply(w, 200, map[string]string{"file": name})
		return
	}
}
