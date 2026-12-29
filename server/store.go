package main

import (
	"bytes"
	"crypto/rand"
	"database/sql"
	"encoding/binary"
	"encoding/hex"
	"errors"
	"fmt"
	"image/jpeg"
	"math"
	"os"
	"path/filepath"
	"sort"
	"strconv"
	"strings"
	"sync"
	"time"
)

const (
	vecLen = 128
	// Same-person limits for SFace embeddings (cosine similarity).
	dupLimit = 0.50
	// A face the camera could not name is still the same person above this.
	sameUnknown = 0.42
	maxPhoto    = 400 << 10
)

type Person struct {
	ID        string      `json:"id"`
	Num       int64       `json:"num,omitempty"` // shown as AT-00001
	Was       []int64     `json:"was,omitempty"` // numbers of entries merged into this one
	Name      string      `json:"name"`
	Birthday  string      `json:"birthday"`
	Gender    string      `json:"gender"`
	Status    string      `json:"status"` // regular | new
	CreatedAt int64       `json:"createdAt"`
	CreatedBy string      `json:"createdBy"`
	Deleted   bool        `json:"deleted,omitempty"`
	Rev       int64       `json:"rev"`
	HasPhoto  bool        `json:"hasPhoto"`
	Faces     [][]float32 `json:"faces,omitempty"`
	Photo     []byte      `json:"photo,omitempty"` // JPEG, only sent when registering
}

type Session struct {
	ID      string `json:"id"`
	Date    string `json:"date"`
	Start   int    `json:"start"` // minutes after midnight
	End     int    `json:"end"`
	Room    string `json:"room"`
	By      string `json:"by"`
	Closed  bool   `json:"closed"`
	Deleted bool   `json:"deleted,omitempty"`
	// Reopened is set from Open again until the session is ended once more.
	Reopened bool  `json:"reopened"`
	Count    int   `json:"count"`
	Rev      int64 `json:"rev"`
}

type Mark struct {
	Session string `json:"session"`
	Person  string `json:"person"`
	Present bool   `json:"present"`
	At      int64  `json:"at"`
	Device  string `json:"device"`
	Manual  bool   `json:"manual"`
	Room    string `json:"room,omitempty"` // where the camera saw them
	Late    bool   `json:"late"`           // counted after the session was opened again
	Rev     int64  `json:"rev"`
}

// Review is a face a camera could not settle on. It counts for nobody until a
// person decides on the PC, and stays until then.
type Review struct {
	ID      string      `json:"id"`
	Session string      `json:"session"`
	At      int64       `json:"at"`
	Device  string      `json:"device"`
	Room    string      `json:"room,omitempty"`
	Gender  string      `json:"gender"`
	Maybe   string      `json:"maybe"`   // the registered person it looks most like, if any
	Counted bool        `json:"counted"` // that person is already present in the session
	Date    string      `json:"date"`
	Faces   [][]float32 `json:"faces,omitempty"`
	Photo   []byte      `json:"photo,omitempty"`
}

// Refusal is an answer that stays the same however often a phone asks. Any other
// error means "try again later", so the phone keeps what it has not sent.
type Refusal string

func (r Refusal) Error() string { return string(r) }

type Store struct {
	mu      sync.Mutex // one writer at a time; also guards db swaps
	db      *sql.DB
	path    string
	copying sync.Mutex // one copy to the second backup folder at a time
	rev     int64
	wake    chan struct{}
	now     func() time.Time
}

const schema = `
CREATE TABLE IF NOT EXISTS meta(key TEXT PRIMARY KEY, value TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS people(id TEXT PRIMARY KEY, name TEXT NOT NULL, birthday TEXT NOT NULL DEFAULT '', gender TEXT NOT NULL DEFAULT '',
  status TEXT NOT NULL, created_at INTEGER NOT NULL, created_by TEXT NOT NULL DEFAULT '', deleted INTEGER NOT NULL DEFAULT 0, rev INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS faces(id INTEGER PRIMARY KEY, person_id TEXT NOT NULL, vec BLOB NOT NULL);
CREATE INDEX IF NOT EXISTS faces_person ON faces(person_id);
CREATE TABLE IF NOT EXISTS photos(person_id TEXT PRIMARY KEY, jpg BLOB NOT NULL);
CREATE TABLE IF NOT EXISTS sessions(id TEXT PRIMARY KEY, date TEXT NOT NULL, start_min INTEGER NOT NULL, end_min INTEGER NOT NULL, room TEXT NOT NULL DEFAULT '',
  created_by TEXT NOT NULL DEFAULT '', closed INTEGER NOT NULL DEFAULT 0, deleted INTEGER NOT NULL DEFAULT 0, rev INTEGER NOT NULL);
CREATE INDEX IF NOT EXISTS sessions_date ON sessions(date);
CREATE TABLE IF NOT EXISTS presence(session_id TEXT NOT NULL, person_id TEXT NOT NULL, present INTEGER NOT NULL, seen_at INTEGER NOT NULL,
  device TEXT NOT NULL DEFAULT '', manual INTEGER NOT NULL DEFAULT 0, rev INTEGER NOT NULL, PRIMARY KEY(session_id, person_id));
CREATE TABLE IF NOT EXISTS devices(id TEXT PRIMARY KEY, name TEXT NOT NULL, token_hash TEXT NOT NULL UNIQUE, paired_at INTEGER NOT NULL, last_seen INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS reviews(id TEXT PRIMARY KEY, session_id TEXT NOT NULL, seen_at INTEGER NOT NULL, device TEXT NOT NULL DEFAULT '', gender TEXT NOT NULL DEFAULT '',
  vecs BLOB NOT NULL, jpg BLOB NOT NULL, done INTEGER NOT NULL DEFAULT 0);
CREATE TABLE IF NOT EXISTS log(id INTEGER PRIMARY KEY, at INTEGER NOT NULL, text TEXT NOT NULL);
`

func openDB(path string) (*sql.DB, error) {
	db, err := openFile(path, true)
	if err != nil {
		return nil, err
	}
	db.SetMaxOpenConns(1)
	if _, err = db.Exec(schema + rollSchema + numberSchema + helperSchema + codeSchema + roomSchema + reopenSchema); err != nil {
		db.Close()
		return nil, err
	}
	if err = errors.Join(roomsUpgrade(db), timingUpgrade(db)); err != nil {
		db.Close()
		return nil, err
	}
	return db, nil
}

func OpenStore(path string) (*Store, error) {
	if err := os.MkdirAll(filepath.Dir(path), 0o700); err != nil {
		return nil, err
	}
	db, err := openDB(path)
	if err != nil {
		return nil, err
	}
	s := &Store{db: db, path: path, wake: make(chan struct{}), now: time.Now}
	s.loadRev()
	if s.meta("epoch") == "" {
		s.setMeta("epoch", newID())
		s.setMeta("initial", "1")
	} else if s.meta("rev") == "" {
		// Written by 1.0.1 or older, which could count revisions backwards. Phones load everything once.
		s.setMeta("epoch", newID())
	}
	if added, err := numberEveryone(db); err != nil {
		db.Close()
		return nil, err
	} else if added {
		s.setMeta("epoch", newID())
	}
	return s, nil
}

func (s *Store) Close() { s.db.Close() }

// loadRev must never go backwards: a phone that was away would miss what changed.
func (s *Store) loadRev() {
	s.db.QueryRow(`SELECT MAX(r) FROM (SELECT IFNULL(MAX(CAST(value AS INTEGER)),0) r FROM meta WHERE key='rev' UNION ALL SELECT IFNULL(MAX(rev),0) FROM people UNION ALL SELECT IFNULL(MAX(rev),0) FROM sessions UNION ALL SELECT IFNULL(MAX(rev),0) FROM presence)`).Scan(&s.rev)
}

func newID() string {
	b := make([]byte, 12)
	rand.Read(b)
	return hex.EncodeToString(b)
}

func (s *Store) meta(k string) string {
	var v string
	s.db.QueryRow(`SELECT value FROM meta WHERE key=?`, k).Scan(&v)
	return v
}

func (s *Store) setMeta(k, v string) {
	s.db.Exec(`INSERT INTO meta(key,value) VALUES(?,?) ON CONFLICT(key) DO UPDATE SET value=excluded.value`, k, v)
}

func (s *Store) Log(format string, a ...any) {
	s.db.Exec(`INSERT INTO log(at,text) VALUES(?,?)`, s.now().UnixMilli(), fmt.Sprintf(format, a...))
}

// notify wakes every phone waiting for changes. Caller holds mu.
func (s *Store) notify() {
	close(s.wake)
	s.wake = make(chan struct{})
}

func (s *Store) Wait() <-chan struct{} { s.mu.Lock(); defer s.mu.Unlock(); return s.wake }

// write runs fn in one transaction with a fresh revision number.
func (s *Store) write(fn func(tx *sql.Tx, rev int64) error) error {
	s.mu.Lock()
	defer s.mu.Unlock()
	tx, err := s.db.Begin()
	if err != nil {
		return err
	}
	if err = fn(tx, s.rev+1); err != nil {
		tx.Rollback()
		return err
	}
	if _, err = tx.Exec(`INSERT INTO meta(key,value) VALUES('rev',?) ON CONFLICT(key) DO UPDATE SET value=excluded.value`, strconv.FormatInt(s.rev+1, 10)); err != nil {
		tx.Rollback()
		return err
	}
	if err = tx.Commit(); err != nil {
		return err
	}
	s.rev++
	s.notify()
	return nil
}

func packVec(v []float32) []byte {
	b := make([]byte, 4*len(v))
	for i, f := range v {
		binary.LittleEndian.PutUint32(b[4*i:], math.Float32bits(f))
	}
	return b
}

func unpackVec(b []byte) []float32 {
	v := make([]float32, len(b)/4)
	for i := range v {
		v[i] = math.Float32frombits(binary.LittleEndian.Uint32(b[4*i:]))
	}
	return v
}

func normVec(v []float32) ([]float32, error) {
	if len(v) != vecLen {
		return nil, Refusal(fmt.Sprintf("face data must have %d numbers", vecLen))
	}
	var n float64
	for _, f := range v {
		n += float64(f) * float64(f)
	}
	if n = math.Sqrt(n); n < 1e-6 || math.IsNaN(n) || math.IsInf(n, 0) {
		return nil, Refusal("face data is empty")
	}
	o := make([]float32, vecLen)
	for i, f := range v {
		o[i] = float32(float64(f) / n)
	}
	return o, nil
}

func dot(a, b []float32) (d float64) {
	if len(a) != len(b) {
		return -1
	}
	for i := range a {
		d += float64(a[i]) * float64(b[i])
	}
	return
}

func bestDot(a, b [][]float32) float64 {
	best := -1.0
	for _, x := range a {
		for _, y := range b {
			if d := dot(x, y); d > best {
				best = d
			}
		}
	}
	return best
}

func (s *Store) People(since int64, withDeleted bool) ([]Person, error) {
	q := `SELECT id,name,birthday,gender,status,created_at,created_by,deleted,rev,EXISTS(SELECT 1 FROM photos WHERE person_id=people.id) FROM people WHERE rev>?`
	if !withDeleted {
		q += ` AND deleted=0`
	}
	rows, err := s.db.Query(q+` ORDER BY name COLLATE NOCASE`, since)
	if err != nil {
		return nil, err
	}
	out := []Person{}
	at := map[string]int{}
	for rows.Next() {
		var p Person
		if err := rows.Scan(&p.ID, &p.Name, &p.Birthday, &p.Gender, &p.Status, &p.CreatedAt, &p.CreatedBy, &p.Deleted, &p.Rev, &p.HasPhoto); err != nil {
			rows.Close()
			return nil, err
		}
		at[p.ID] = len(out)
		out = append(out, p)
	}
	rows.Close()
	if len(out) == 0 {
		return out, nil
	}
	numbers, err := allNumbers(s.db)
	if err != nil {
		return nil, err
	}
	for _, x := range numbers {
		if i, ok := at[x.person]; !ok {
			continue
		} else if x.old {
			out[i].Was = append(out[i].Was, x.n)
		} else if out[i].Num == 0 {
			out[i].Num = x.n
		}
	}
	rows, err = s.db.Query(`SELECT person_id,vec FROM faces ORDER BY id`)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	for rows.Next() {
		var id string
		var b []byte
		rows.Scan(&id, &b)
		if i, ok := at[id]; ok && !out[i].Deleted {
			out[i].Faces = append(out[i].Faces, unpackVec(b))
		}
	}
	return out, rows.Err()
}

type DuplicateError struct{ ID, Name string }

func (e DuplicateError) Error() string { return e.Name + " is already registered" }

func cleanDetails(p *Person) error {
	p.Name = strings.Join(strings.Fields(p.Name), " ")
	if p.Name == "" || len([]rune(p.Name)) > 80 {
		return Refusal("enter a name of up to 80 characters")
	}
	if p.Birthday != "" {
		if t, err := time.Parse("2006-01-02", p.Birthday); err != nil || t.After(time.Now()) || t.Year() < 1900 {
			return Refusal("the birthday is not a valid date")
		}
	}
	if p.Gender != "" && p.Gender != "male" && p.Gender != "female" {
		return Refusal("gender must be male or female")
	}
	return nil
}

func cleanFaces(p *Person) error {
	if len(p.Faces) == 0 || len(p.Faces) > 8 {
		return Refusal("1 to 8 face photos are needed")
	}
	for i, f := range p.Faces {
		v, err := normVec(f)
		if err != nil {
			return err
		}
		p.Faces[i] = v
	}
	if len(p.Photo) > 0 {
		c, err := jpeg.DecodeConfig(bytes.NewReader(p.Photo))
		if err != nil || len(p.Photo) > maxPhoto || c.Width > 2000 || c.Height > 2000 {
			return Refusal("the photo could not be used")
		}
	}
	if len(p.ID) < 8 || len(p.ID) > 64 {
		p.ID = newID()
	}
	return nil
}

// lookalike finds the registered person closest to these faces.
func lookalike(tx *sql.Tx, faces [][]float32) (id, name string, best float64, err error) {
	rows, err := tx.Query(`SELECT p.id,p.name,f.vec FROM faces f JOIN people p ON p.id=f.person_id WHERE p.deleted=0`)
	if err != nil {
		return
	}
	defer rows.Close()
	best = -1
	for rows.Next() {
		var i, n string
		var b []byte
		if err = rows.Scan(&i, &n, &b); err != nil {
			return
		}
		if d := bestDot(faces, [][]float32{unpackVec(b)}); d > best {
			id, name, best = i, n, d
		}
	}
	err = rows.Err()
	return
}

// insertPerson decides the page: people registered during the initial scan are
// regular, everyone after that starts in the New list.
func (s *Store) insertPerson(tx *sql.Tx, p *Person, rev int64) error {
	var initial string
	tx.QueryRow(`SELECT value FROM meta WHERE key='initial'`).Scan(&initial)
	p.Status = "new"
	if initial == "1" {
		p.Status = "regular"
	}
	p.CreatedAt, p.Rev, p.HasPhoto = s.now().UnixMilli(), rev, len(p.Photo) > 0
	if _, err := tx.Exec(`INSERT INTO people(id,name,birthday,gender,status,created_at,created_by,rev) VALUES(?,?,?,?,?,?,?,?)`,
		p.ID, p.Name, p.Birthday, p.Gender, p.Status, p.CreatedAt, p.CreatedBy, rev); err != nil {
		return err
	}
	r, err := tx.Exec(`INSERT INTO numbers(person_id) VALUES(?)`, p.ID)
	if err != nil {
		return err
	}
	if p.Num, err = r.LastInsertId(); err != nil {
		return err
	}
	for _, f := range p.Faces {
		if _, err := tx.Exec(`INSERT INTO faces(person_id,vec) VALUES(?,?)`, p.ID, packVec(f)); err != nil {
			return err
		}
	}
	if p.HasPhoto {
		if _, err := tx.Exec(`INSERT INTO photos(person_id,jpg) VALUES(?,?)`, p.ID, p.Photo); err != nil {
			return err
		}
	}
	return nil
}

// known answers a phone that lost the reply and sends the same id again.
func known(tx *sql.Tx, p *Person) (bool, error) {
	var deleted bool
	if err := tx.QueryRow(`SELECT name,status,deleted,rev FROM people WHERE id=?`, p.ID).Scan(&p.Name, &p.Status, &deleted, &p.Rev); errors.Is(err, sql.ErrNoRows) {
		return false, nil
	} else if err != nil {
		return true, err
	}
	if deleted {
		return true, Refusal("this person was removed on the server")
	}
	p.Num = numberOf(tx, p.ID)
	return true, nil
}

// AddPerson registers someone by hand.
func (s *Store) AddPerson(p Person, force bool) (Person, error) {
	if err := cleanDetails(&p); err != nil {
		return p, err
	}
	if err := cleanFaces(&p); err != nil {
		return p, err
	}
	err := s.write(func(tx *sql.Tx, rev int64) error {
		if ok, err := known(tx, &p); ok {
			return err
		}
		if !force {
			id, name, best, err := lookalike(tx, p.Faces)
			if err != nil {
				return err
			}
			if best >= dupLimit {
				return DuplicateError{id, name}
			}
		}
		return s.insertPerson(tx, &p, rev)
	})
	return p, err
}

// AddUnknown takes a face the camera could not name. When another phone already
// sent the same person, that entry is used; otherwise the next name with that phone's code is made.
func (s *Store) AddUnknown(p Person, device string) (Person, error) {
	asked := p.Name // the name the phone already shows
	p.Name, p.Birthday = "Unknown", ""
	if err := cleanDetails(&p); err != nil {
		return p, err
	}
	if err := cleanFaces(&p); err != nil {
		return p, err
	}
	err := s.write(func(tx *sql.Tx, rev int64) error {
		if ok, err := known(tx, &p); ok {
			return err
		}
		id, name, best, err := lookalike(tx, p.Faces)
		if err != nil {
			return err
		}
		if best >= sameUnknown {
			p.ID, p.Name, p.Num = id, name, numberOf(tx, id)
			return nil
		}
		if p.Name, err = nextUnknown(tx, device, asked); err != nil {
			return err
		}
		return s.insertPerson(tx, &p, rev)
	})
	return p, err
}

// Photo returns nil when there is none.
func (s *Store) Photo(id string) (b []byte) {
	s.db.QueryRow(`SELECT jpg FROM photos WHERE person_id=?`, id).Scan(&b)
	return
}

func (s *Store) EditPerson(p Person) error {
	if err := cleanDetails(&p); err != nil {
		return err
	}
	return s.write(func(tx *sql.Tx, rev int64) error {
		return one(tx.Exec(`UPDATE people SET name=?,birthday=?,gender=?,rev=? WHERE id=? AND deleted=0`, p.Name, p.Birthday, p.Gender, rev, p.ID))
	})
}

func one(r sql.Result, err error) error {
	if err != nil {
		return err
	}
	if n, _ := r.RowsAffected(); n == 0 {
		return Refusal("not found")
	}
	return nil
}

// SetStatus moves people between the Regular and New pages, history included.
func (s *Store) SetStatus(ids []string, status string) error {
	if status != "regular" && status != "new" {
		return errors.New("unknown page")
	}
	return s.write(func(tx *sql.Tx, rev int64) error {
		for _, id := range ids {
			if err := one(tx.Exec(`UPDATE people SET status=?,rev=? WHERE id=? AND deleted=0`, status, rev, id)); err != nil {
				return err
			}
		}
		return nil
	})
}

// RemovePerson erases the face data, photo and personal details at once. The name stays
// on days already counted so old sheets keep adding up.
func (s *Store) RemovePerson(id string) error {
	return s.write(func(tx *sql.Tx, rev int64) error {
		for _, q := range []string{`DELETE FROM faces WHERE person_id=?`, `DELETE FROM photos WHERE person_id=?`} {
			if _, err := tx.Exec(q, id); err != nil {
				return err
			}
		}
		return one(tx.Exec(`UPDATE people SET deleted=1,birthday='',gender='',rev=? WHERE id=? AND deleted=0`, rev, id))
	})
}

// MergePeople folds drop into keep: attendance and faces move, no day counts twice.
func (s *Store) MergePeople(keep, drop string) error {
	if keep == drop {
		return errors.New("choose two different people")
	}
	return s.write(func(tx *sql.Tx, rev int64) error {
		if err := one(tx.Exec(`UPDATE people SET rev=? WHERE id=? AND deleted=0`, rev, keep)); err != nil {
			return err
		}
		if err := one(tx.Exec(`UPDATE people SET deleted=1,birthday='',gender='',rev=? WHERE id=? AND deleted=0`, rev, drop)); err != nil {
			return err
		}
		for _, q := range []string{
			`INSERT INTO presence(session_id,person_id,present,seen_at,device,manual,room,late,rev) SELECT session_id,?1,present,seen_at,device,manual,room,late,?2 FROM presence WHERE person_id=?3 AND present=1
			 ON CONFLICT(session_id,person_id) DO UPDATE SET present=1,room=CASE WHEN excluded.room<>'' AND (presence.room='' OR presence.present=0 OR excluded.seen_at<presence.seen_at) THEN excluded.room ELSE presence.room END,seen_at=CASE WHEN presence.present=1 THEN MIN(presence.seen_at,excluded.seen_at) ELSE excluded.seen_at END,late=CASE WHEN presence.present=1 THEN MIN(presence.late,excluded.late) ELSE excluded.late END,rev=excluded.rev`,
			`UPDATE presence SET present=0,rev=?2 WHERE person_id=?3 AND ?1<>''`,
			`UPDATE faces SET person_id=?1 WHERE person_id=?3 AND ?2>0`,
			`UPDATE OR IGNORE photos SET person_id=?1 WHERE person_id=?3 AND ?2>0`,
			`DELETE FROM photos WHERE person_id=?3 AND ?1<>'' AND ?2>0`,
		} {
			if _, err := tx.Exec(q, keep, rev, drop); err != nil {
				return err
			}
		}
		if _, err := tx.Exec(`UPDATE numbers SET person_id=?,old=1 WHERE person_id=?`, keep, drop); err != nil {
			return err
		}
		return mergeRolls(tx, keep, drop)
	})
}

type Pair struct {
	A     Person  `json:"a"`
	B     Person  `json:"b"`
	Score float64 `json:"score"`
}

func (s *Store) Duplicates() ([]Pair, error) {
	ps, err := s.People(0, false)
	if err != nil {
		return nil, err
	}
	out := []Pair{}
	for i := range ps {
		for j := i + 1; j < len(ps); j++ {
			if d := bestDot(ps[i].Faces, ps[j].Faces); d >= sameUnknown {
				a, b := ps[i], ps[j]
				a.Faces, b.Faces = nil, nil
				out = append(out, Pair{a, b, d})
			}
		}
	}
	sort.Slice(out, func(i, j int) bool { return out[i].Score > out[j].Score })
	return out, nil
}

const sessionCols = `SELECT s.id,s.date,s.start_min,s.end_min,
 IFNULL((SELECT group_concat(room,', ') FROM (SELECT DISTINCT room FROM presence WHERE session_id=s.id AND present=1 AND room<>'' ORDER BY room COLLATE NOCASE)),s.room),s.created_by,s.closed,s.deleted,s.rev,
 (SELECT COUNT(*) FROM presence p JOIN people q ON q.id=p.person_id WHERE p.session_id=s.id AND p.present=1),
 EXISTS(SELECT 1 FROM reopenings WHERE session_id=s.id AND closed=0) FROM sessions s `

type querier interface {
	Query(string, ...any) (*sql.Rows, error)
}

func scanSessions(q querier, where string, a ...any) ([]Session, error) {
	rows, err := q.Query(sessionCols+where, a...)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	out := []Session{}
	for rows.Next() {
		var x Session
		if err := rows.Scan(&x.ID, &x.Date, &x.Start, &x.End, &x.Room, &x.By, &x.Closed, &x.Deleted, &x.Rev, &x.Count, &x.Reopened); err != nil {
			return nil, err
		}
		out = append(out, x)
	}
	return out, rows.Err()
}

func (s *Store) Sessions(limit int) ([]Session, error) {
	return scanSessions(s.db, `WHERE s.deleted=0 ORDER BY s.date DESC,s.start_min DESC LIMIT ?`, limit)
}

// JoinSession returns the session already running in that time frame, or starts one,
// so every phone in the building counts into the same list. A session ended by hand
// answers for its own time frame, closed, so that nothing starts over beside it. late
// is for a count made while the PC was away: it also belongs to a session that has
// ended since, unless it asks for hours the PC has set anew.
func (s *Store) JoinSession(x Session, late bool) (Session, bool, error) {
	if _, err := time.Parse("2006-01-02", x.Date); err != nil {
		return x, false, errors.New("the date is not valid")
	}
	if x.Start < 0 || x.End > 1440 || x.End <= x.Start {
		return x, false, errors.New("the end time must be after the start time")
	}
	set := s.When()
	anew := x.Start == set.From && x.End == set.Till
	// A live count does not go into a session whose time has run out.
	over := -1
	if n := s.now(); !late && x.Date == n.Format("2006-01-02") {
		over = n.Hour()*60 + n.Minute()
	}
	joined := false
	err := s.write(func(tx *sql.Tx, rev int64) error {
		// An open one wins, then the one that overlaps most.
		l, err := scanSessions(tx, `WHERE s.deleted=0 AND s.date=?
		 AND (s.closed=0 AND s.start_min<? AND s.end_min>? AND (s.end_min>? OR EXISTS(SELECT 1 FROM reopenings WHERE session_id=s.id AND closed=0))
		  OR s.closed=1 AND (s.start_min=? AND s.end_min=? OR ? AND s.start_min<? AND s.end_min>?))
		 ORDER BY s.closed,MIN(s.end_min,?)-MAX(s.start_min,?) DESC LIMIT 1`,
			x.Date, x.End, x.Start, over, x.Start, x.End, late && !anew, x.End, x.Start, x.End, x.Start)
		if err != nil {
			return err
		}
		if len(l) > 0 {
			x, joined = l[0], true
			return nil
		}
		x.ID, x.Rev, x.Closed, x.Reopened = newID(), rev, false, false
		_, err = tx.Exec(`INSERT INTO sessions(id,date,start_min,end_min,room,created_by,rev) VALUES(?,?,?,?,?,?,?)`, x.ID, x.Date, x.Start, x.End, x.Room, x.By, rev)
		return err
	})
	return x, joined, err
}

// CloseSession is End session, or with closed false, Open again.
func (s *Store) CloseSession(id string, closed bool) error {
	return s.write(func(tx *sql.Tx, rev int64) error {
		now := s.now().UnixMilli()
		if closed {
			// The first end is kept: what was seen before it counts as on time.
			if err := one(tx.Exec(`UPDATE sessions SET closed=1,ended_at=CASE ended_at WHEN 0 THEN ? ELSE ended_at END,rev=? WHERE id=? AND deleted=0`, now, rev, id)); err != nil {
				return err
			}
			_, err := tx.Exec(`UPDATE reopenings SET closed=? WHERE session_id=? AND closed=0`, now, id)
			return err
		}
		if err := one(tx.Exec(`UPDATE sessions SET closed=0,rev=? WHERE id=? AND deleted=0`, rev, id)); err != nil {
			return err
		}
		_, err := tx.Exec(`INSERT INTO reopenings(session_id,opened) SELECT ?1,?2 WHERE NOT EXISTS(SELECT 1 FROM reopenings WHERE session_id=?1 AND closed=0)`, id, now)
		return err
	})
}

func (s *Store) DeleteSession(id string) error {
	return s.write(func(tx *sql.Tx, rev int64) error {
		if _, err := tx.Exec(`DELETE FROM presence WHERE session_id=?`, id); err != nil {
			return err
		}
		return one(tx.Exec(`UPDATE sessions SET deleted=1,rev=? WHERE id=? AND deleted=0`, rev, id))
	})
}

type MarkResult struct {
	Person string `json:"person"`
	Status string `json:"status"` // counted | already | removed | unknown
	Device string `json:"device"`
	At     int64  `json:"at"`
}

// AddMarks counts people seen by a camera. The primary key (session, person)
// guarantees one count however many phones report the same face.
func (s *Store) AddMarks(session, device string, marks []Mark) ([]MarkResult, error) {
	out := []MarkResult{}
	err := s.write(func(tx *sql.Tx, rev int64) error {
		var first string
		if err := tx.QueryRow(`SELECT room FROM sessions WHERE id=? AND deleted=0`, session).Scan(&first); errors.Is(err, sql.ErrNoRows) {
			return Refusal("this session was removed on the server")
		} else if err != nil {
			return err
		}
		for _, m := range marks {
			r := MarkResult{Person: m.Person, Status: "unknown"}
			var alive int
			if err := tx.QueryRow(`SELECT COUNT(*) FROM people WHERE id=? AND deleted=0`, m.Person).Scan(&alive); err != nil {
				return err
			}
			// Seen outside the session's time: thrown away.
			counts, late, err := timing(tx, session, m.At)
			if err != nil {
				return err
			}
			if alive == 1 && counts {
				room := cleanRoom(m.Room)
				if room == "" { // a phone from before rooms were kept on each mark
					room = cleanRoom(first)
				}
				res, err := tx.Exec(`INSERT INTO presence(session_id,person_id,present,seen_at,device,manual,room,late,rev) VALUES(?,?,1,?,?,0,?,?,?) ON CONFLICT DO NOTHING`, session, m.Person, m.At, device, room, late, rev)
				if err != nil {
					return err
				}
				if n, _ := res.RowsAffected(); n == 1 {
					r.Status, r.Device, r.At = "counted", device, m.At
				} else {
					var present bool
					var had string
					if err := tx.QueryRow(`SELECT present,device,seen_at,room FROM presence WHERE session_id=? AND person_id=?`, session, m.Person).Scan(&present, &r.Device, &r.At, &had); err != nil {
						return err
					}
					r.Status = "already"
					if !present { // someone took this person off by hand; the camera does not undo that
						r.Status = "removed"
					} else if m.At < r.At { // a phone that was offline saw them earlier
						res, err := tx.Exec(`UPDATE presence SET seen_at=?,device=?,room=?,late=?,rev=? WHERE session_id=? AND person_id=? AND manual=0`, m.At, device, room, late, rev, session, m.Person)
						if err != nil {
							return err
						}
						if n, _ := res.RowsAffected(); n == 1 {
							r.At, r.Device, had = m.At, device, room
						}
					}
					if present && had == "" && room != "" { // marked by hand, then seen by a camera
						if _, err := tx.Exec(`UPDATE presence SET room=?,rev=? WHERE session_id=? AND person_id=?`, room, rev, session, m.Person); err != nil {
							return err
						}
					}
				}
			}
			out = append(out, r)
		}
		return nil
	})
	return out, err
}

// SetPresent is a correction by hand. at is when it was made, for one a phone sends
// later; without it, it was made now.
func (s *Store) SetPresent(session, person, by string, present bool, at ...int64) error {
	return s.write(func(tx *sql.Tx, rev int64) error {
		var n int
		if err := tx.QueryRow(`SELECT (SELECT COUNT(*) FROM sessions WHERE id=? AND deleted=0)+(SELECT COUNT(*) FROM people WHERE id=? AND deleted=0)`, session, person).Scan(&n); err != nil {
			return err
		}
		if n != 2 {
			return Refusal("not found")
		}
		when := s.now().UnixMilli()
		if len(at) > 0 && at[0] > 0 {
			when = at[0]
		}
		// First marked in time that was opened again: orange, like a count by the camera.
		// Someone already listed keeps their colour, so unticking and ticking changes nothing.
		_, late, err := timing(tx, session, when)
		if err != nil {
			return err
		}
		_, err = tx.Exec(`INSERT INTO presence(session_id,person_id,present,seen_at,device,manual,late,rev) VALUES(?,?,?,?,?,1,?,?)
		 ON CONFLICT(session_id,person_id) DO UPDATE SET present=excluded.present,seen_at=excluded.seen_at,device=excluded.device,manual=1,rev=excluded.rev`,
			session, person, present, s.now().UnixMilli(), by, late, rev)
		return err
	})
}

func (s *Store) Marks(session string, since int64) ([]Mark, error) {
	rows, err := s.db.Query(`SELECT session_id,person_id,present,seen_at,device,manual,room,late,rev FROM presence WHERE session_id=? AND rev>? ORDER BY seen_at`, session, since)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	out := []Mark{}
	for rows.Next() {
		var m Mark
		if err := rows.Scan(&m.Session, &m.Person, &m.Present, &m.At, &m.Device, &m.Manual, &m.Room, &m.Late, &m.Rev); err != nil {
			return nil, err
		}
		out = append(out, m)
	}
	return out, rows.Err()
}

// EndInitialIfDue ends the initial scan once its first session is over.
func (s *Store) EndInitialIfDue() {
	if s.meta("initial") != "1" {
		return
	}
	from := s.meta("initial_from")
	l, _ := scanSessions(s.db, `WHERE s.deleted=0 AND s.id NOT IN (SELECT value FROM json_each(?)) ORDER BY s.date,s.end_min`, orEmpty(from))
	n := s.now()
	for _, x := range l {
		d, err := time.ParseInLocation("2006-01-02", x.Date, time.Local)
		if err != nil || x.Count == 0 {
			continue
		}
		if x.Closed || n.After(d.Add(time.Duration(x.End)*time.Minute)) {
			s.SetInitial(false)
			s.Log("Initial scan finished. New people now go to the New page.")
			return
		}
	}
}

func orEmpty(j string) string {
	if j == "" {
		return "[]"
	}
	return j
}

func (s *Store) SetInitial(on bool) error {
	return s.write(func(tx *sql.Tx, rev int64) error {
		v := "0"
		if on {
			v = "1"
			// Sessions before this point must not end the new initial scan.
			if _, err := tx.Exec(`INSERT INTO meta(key,value) SELECT 'initial_from',IFNULL(json_group_array(id),'[]') FROM sessions WHERE true ON CONFLICT(key) DO UPDATE SET value=excluded.value`); err != nil {
				return err
			}
		}
		_, err := tx.Exec(`INSERT INTO meta(key,value) VALUES('initial',?) ON CONFLICT(key) DO UPDATE SET value=excluded.value`, v)
		return err
	})
}
