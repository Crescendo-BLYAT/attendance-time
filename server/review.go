package main

import (
	"bytes"
	"database/sql"
	"errors"
	"image/jpeg"
	"regexp"
	"slices"
	"sort"
	"strconv"
)

func packVecs(l [][]float32) (b []byte) {
	for _, v := range l {
		b = append(b, packVec(v)...)
	}
	return
}

func unpackVecs(b []byte) (l [][]float32) {
	for c := range slices.Chunk(b, 4*vecLen) {
		l = append(l, unpackVec(c))
	}
	return
}

// AddReview stores a face for someone to look at. The same face in the same session
// is kept once, however many phones or walks past the camera it took. A row that was
// decided stays as a mark without face or photo, so a phone that sends it again is not asked twice.
func (s *Store) AddReview(x Review) error {
	p := Person{ID: x.ID, Faces: x.Faces, Photo: x.Photo}
	if len(x.ID) < 8 || len(x.ID) > 64 {
		return Refusal("the review has no id")
	}
	if err := cleanFaces(&p); err != nil {
		return err
	}
	if len(x.Photo) == 0 {
		return Refusal("the photo could not be used")
	}
	if x.Gender != "male" && x.Gender != "female" {
		x.Gender = ""
	}
	return s.write(func(tx *sql.Tx, rev int64) error {
		var n int
		if err := tx.QueryRow(`SELECT COUNT(*) FROM reviews WHERE id=?`, x.ID).Scan(&n); err != nil || n > 0 {
			return err
		}
		if seen, err := allCounted(tx, x.Session, p.Faces); err != nil {
			return err
		} else if seen { // only a worse look at someone this session already has
			_, err = tx.Exec(`INSERT INTO reviews(id,session_id,seen_at,vecs,jpg,done) VALUES(?,?,?,x'',x'',1)`, x.ID, x.Session, x.At)
			return err
		}
		rows, err := tx.Query(`SELECT id,vecs,jpg FROM reviews WHERE session_id=? AND done=0`, x.Session)
		if err != nil {
			return err
		}
		same, best := "", dupLimit
		var old [][]float32
		var oldPic []byte
		for rows.Next() {
			var id string
			var b, pic []byte
			if err := rows.Scan(&id, &b, &pic); err != nil {
				rows.Close()
				return err
			}
			l := unpackVecs(b)
			if d := bestDot(l, p.Faces); d >= best {
				same, best, old, oldPic = id, d, l, pic
			}
		}
		rows.Close()
		if err := rows.Err(); err != nil {
			return err
		}
		if same == "" {
			_, err = tx.Exec(`INSERT INTO reviews(id,session_id,seen_at,device,gender,vecs,jpg) VALUES(?,?,?,?,?,?,?)`, x.ID, x.Session, x.At, x.Device, x.Gender, packVecs(p.Faces), x.Photo)
			return err
		}
		if width(x.Photo) > width(oldPic) { // the closer look is easier to judge
			oldPic = x.Photo
		}
		all := append(old, p.Faces...)
		if len(all) > 8 {
			all = all[:8]
		}
		if _, err := tx.Exec(`UPDATE reviews SET vecs=?,jpg=?,seen_at=MIN(seen_at,?) WHERE id=?`, packVecs(all), oldPic, x.At, same); err != nil {
			return err
		}
		_, err = tx.Exec(`INSERT INTO reviews(id,session_id,seen_at,vecs,jpg,done) VALUES(?,?,?,x'',x'',1)`, x.ID, x.Session, x.At)
		return err
	})
}

// allCounted is true when the face matches someone, and everyone it could be is already present.
func allCounted(tx *sql.Tx, session string, faces [][]float32) (bool, error) {
	rows, err := tx.Query(`SELECT f.vec,EXISTS(SELECT 1 FROM presence x WHERE x.session_id=? AND x.person_id=p.id AND x.present=1) FROM faces f JOIN people p ON p.id=f.person_id WHERE p.deleted=0`, session)
	if err != nil {
		return false, err
	}
	defer rows.Close()
	seen := false
	for rows.Next() {
		var b []byte
		var present bool
		if err := rows.Scan(&b, &present); err != nil {
			return false, err
		}
		if bestDot(faces, [][]float32{unpackVec(b)}) >= sameUnknown {
			if !present {
				return false, nil
			}
			seen = true
		}
	}
	return seen, rows.Err()
}

func width(jpg []byte) int {
	c, _ := jpeg.DecodeConfig(bytes.NewReader(jpg))
	return c.Width
}

var unknownName = regexp.MustCompile(`^Unknown-\d+$`)

// Alike orders registered people by how much they look like an Unknown person or a face to review.
func (s *Store) Alike(id string) ([]string, error) {
	s.mu.Lock()
	defer s.mu.Unlock()
	people, err := s.People(0, false)
	if err != nil {
		return nil, err
	}
	var faces [][]float32
	var b []byte
	if s.db.QueryRow(`SELECT vecs FROM reviews WHERE id=? AND done=0`, id).Scan(&b) == nil {
		faces = unpackVecs(b)
	}
	for _, p := range people {
		if p.ID == id {
			faces = p.Faces
		}
	}
	score, out := map[string]float64{}, []string{}
	for _, p := range people {
		if p.ID != id && !unknownName.MatchString(p.Name) {
			score[p.ID] = bestDot(faces, p.Faces)
			out = append(out, p.ID)
		}
	}
	sort.SliceStable(out, func(i, j int) bool { return score[out[i]] > score[out[j]] })
	return out, nil
}

func (s *Store) ReviewCount() (n int) {
	s.db.QueryRow(`SELECT COUNT(*) FROM reviews WHERE done=0`).Scan(&n)
	return
}

func (s *Store) ReviewPhoto(id string) (b []byte) {
	s.db.QueryRow(`SELECT jpg FROM reviews WHERE id=? AND done=0`, id).Scan(&b)
	return
}

// Reviews lists the open ones, newest first, each with the person it looks most like now.
func (s *Store) Reviews() ([]Review, error) {
	s.mu.Lock()
	defer s.mu.Unlock()
	people, err := s.People(0, false)
	if err != nil {
		return nil, err
	}
	rows, err := s.db.Query(`SELECT r.id,r.session_id,r.seen_at,r.device,r.gender,r.vecs,IFNULL(s.date,'') FROM reviews r LEFT JOIN sessions s ON s.id=r.session_id AND s.deleted=0 WHERE r.done=0 ORDER BY r.seen_at DESC`)
	if err != nil {
		return nil, err
	}
	out := []Review{}
	for rows.Next() {
		var x Review
		var b []byte
		if err := rows.Scan(&x.ID, &x.Session, &x.At, &x.Device, &x.Gender, &b, &x.Date); err != nil {
			rows.Close()
			return nil, err
		}
		best, faces := 0.30, unpackVecs(b)
		for _, p := range people {
			if d := bestDot(faces, p.Faces); d >= best {
				best, x.Maybe = d, p.ID
			}
		}
		out = append(out, x)
	}
	rows.Close()
	if err := rows.Err(); err != nil {
		return nil, err
	}
	for i := range out {
		s.db.QueryRow(`SELECT EXISTS(SELECT 1 FROM presence WHERE session_id=? AND person_id=? AND present=1)`, out[i].Session, out[i].Maybe).Scan(&out[i].Counted)
	}
	return out, nil
}

// closeReview forgets the face and photo. Only the id is left.
func closeReview(tx *sql.Tx, id string) error {
	return one(tx.Exec(`UPDATE reviews SET done=1,vecs=x'',jpg=x'',device='',gender='' WHERE id=? AND done=0`, id))
}

func (s *Store) DropReview(id string) error {
	return s.write(func(tx *sql.Tx, _ int64) error { return closeReview(tx, id) })
}

// SettleReview counts the face as a registered person, or as a new one when person is empty.
func (s *Store) SettleReview(id, person, name string) error {
	return s.write(func(tx *sql.Tx, rev int64) error {
		var x Review
		var vecs []byte
		err := tx.QueryRow(`SELECT session_id,seen_at,gender,vecs,jpg FROM reviews WHERE id=? AND done=0`, id).Scan(&x.Session, &x.At, &x.Gender, &vecs, &x.Photo)
		if errors.Is(err, sql.ErrNoRows) {
			return Refusal("not found")
		} else if err != nil {
			return err
		}
		if person == "" {
			p := Person{ID: newID(), Name: name, Gender: x.Gender, CreatedBy: "review", Faces: unpackVecs(vecs), Photo: x.Photo}
			if name == "" {
				if p.Name, err = nextUnknown(tx, ""); err != nil {
					return err
				}
			}
			if err := cleanDetails(&p); err != nil {
				return err
			}
			if err := s.insertPerson(tx, &p, rev); err != nil {
				return err
			}
			person = p.ID
		} else {
			var n int
			if err := tx.QueryRow(`SELECT COUNT(*) FROM people WHERE id=? AND deleted=0`, person).Scan(&n); err != nil {
				return err
			}
			if n == 0 {
				return Refusal("not found")
			}
		}
		// A session deleted meanwhile has nothing to count in; the person still counts as decided.
		if _, err := tx.Exec(`INSERT INTO presence(session_id,person_id,present,seen_at,device,manual,rev) SELECT id,?,1,?,?,1,? FROM sessions WHERE id=? AND deleted=0
		 ON CONFLICT(session_id,person_id) DO UPDATE SET present=1,manual=1,rev=excluded.rev WHERE presence.present=0`, person, x.At, "this "+machine, rev, x.Session); err != nil {
			return err
		}
		return closeReview(tx, id)
	})
}

// unknowns is the highest Unknown-N given out so far.
func (s *Store) unknowns() int {
	n, _ := strconv.Atoi(s.meta("unknowns"))
	return n
}

// nextUnknown gives the next Unknown-N. Numbers are never used twice. A phone
// that counted without the server has numbered its strangers already: asked is
// kept when nobody has had a number that high.
func nextUnknown(tx *sql.Tx, asked string) (string, error) {
	var n int
	if err := tx.QueryRow(`SELECT IFNULL(MAX(CAST(value AS INTEGER)),0)+1 FROM meta WHERE key='unknowns'`).Scan(&n); err != nil {
		return "", err
	}
	if unknownName.MatchString(asked) {
		if a, err := strconv.Atoi(asked[len("Unknown-"):]); err == nil && a > n && a < n+1000 {
			n = a
		}
	}
	_, err := tx.Exec(`INSERT INTO meta(key,value) VALUES('unknowns',?) ON CONFLICT(key) DO UPDATE SET value=excluded.value`, strconv.Itoa(n))
	return "Unknown-" + strconv.Itoa(n), err
}
