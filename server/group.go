package main

import (
	"database/sql"
	"errors"
	"net/http"
	"sort"
)

// People can be registered from one photo of the whole room. The window's own page finds
// the faces (web/group.js), with the same models as the phone. Only the faces someone
// names come here; the photo itself is never sent or kept.

const (
	// The phone's limits for putting a name to a face, see Matcher in Faces.kt.
	sureLimit = 0.48
	sureGap   = 0.06
	// Above this it is the same picture again and teaches nothing.
	samePicture = 0.98
)

// Closest orders registered people by how much they look like a face. sure is the first
// of them when the phone would also have put that name to it.
func (s *Store) Closest(face []float32) (order []string, sure string, err error) {
	v, err := normVec(face)
	if err != nil {
		return nil, "", err
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	people, err := s.People(0, false)
	if err != nil {
		return nil, "", err
	}
	score := map[string]float64{}
	order = []string{}
	for _, p := range people {
		score[p.ID] = bestDot([][]float32{v}, p.Faces)
		order = append(order, p.ID)
	}
	sort.SliceStable(order, func(i, j int) bool { return score[order[i]] > score[order[j]] })
	if len(order) > 0 && score[order[0]] >= sureLimit && (len(order) == 1 || score[order[0]]-score[order[1]] >= sureGap) {
		sure = order[0]
	}
	return order, sure, nil
}

// LearnFace adds one more look to someone registered. face is 0 when that look was already known.
func (s *Store) LearnFace(person string, vec []float32, photo []byte) (face int64, err error) {
	p := Person{Faces: [][]float32{vec}, Photo: photo}
	if err := cleanFaces(&p); err != nil {
		return 0, err
	}
	err = s.write(func(tx *sql.Tx, rev int64) error {
		if err := one(tx.Exec(`UPDATE people SET rev=? WHERE id=? AND deleted=0`, rev, person)); err != nil {
			return err
		}
		if len(p.Photo) > 0 {
			if _, err := tx.Exec(`INSERT OR IGNORE INTO photos(person_id,jpg) VALUES(?,?)`, person, p.Photo); err != nil {
				return err
			}
		}
		rows, err := tx.Query(`SELECT vec FROM faces WHERE person_id=?`, person)
		if err != nil {
			return err
		}
		known := false
		for rows.Next() {
			var b []byte
			if err := rows.Scan(&b); err != nil {
				rows.Close()
				return err
			}
			known = known || dot(unpackVec(b), p.Faces[0]) >= samePicture
		}
		rows.Close()
		if err := rows.Err(); err != nil || known {
			return err
		}
		r, err := tx.Exec(`INSERT INTO faces(person_id,vec) VALUES(?,?)`, person, packVec(p.Faces[0]))
		if err != nil {
			return err
		}
		face, err = r.LastInsertId()
		return err
	})
	return face, err
}

// ForgetFace takes back a look that went to the wrong person. The last one stays, or they could not be recognised.
func (s *Store) ForgetFace(person string, face int64) error {
	return s.write(func(tx *sql.Tx, rev int64) error {
		if err := one(tx.Exec(`DELETE FROM faces WHERE id=?1 AND person_id=?2 AND (SELECT COUNT(*) FROM faces WHERE person_id=?2)>1`, face, person)); err != nil {
			return err
		}
		return one(tx.Exec(`UPDATE people SET rev=? WHERE id=? AND deleted=0`, rev, person))
	})
}

func (a *Admin) adminGroup(m *http.ServeMux, page func(name, typ string) http.HandlerFunc, do func(string, func(http.ResponseWriter, *http.Request))) {
	for name, typ := range map[string]string{"group.js": "text/javascript; charset=utf-8", "faces/worker.js": "text/javascript; charset=utf-8", "faces/ort.mjs": "text/javascript; charset=utf-8",
		"faces/detect.onnx": "application/octet-stream", "faces/recognize.onnx": "application/octet-stream",
		"faces/gender.onnx": "application/octet-stream"} {
		m.HandleFunc("GET /"+name, page(name, typ))
	}
	wasm := page("faces/ort.wasm.gz", "application/wasm")
	m.HandleFunc("GET /faces/ort.wasm", func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Encoding", "gzip")
		wasm(w, r)
	})
	do("POST /a/group/closest", func(w http.ResponseWriter, r *http.Request) {
		var q struct{ Face []float32 }
		if !body(w, r, &q) {
			return
		}
		l, sure, err := a.st.Closest(q.Face)
		if err != nil {
			fail(w, 400, err)
			return
		}
		reply(w, 200, map[string]any{"order": l, "sure": sure})
	})
	// One face at a time, so nothing is lost when the window closes halfway.
	do("POST /a/group/face", func(w http.ResponseWriter, r *http.Request) {
		var q struct {
			Face         []float32
			Photo        []byte
			Person, Name string
			Gender       string
			Force        bool
		}
		if !body(w, r, &q) {
			return
		}
		if q.Person != "" {
			face, err := a.st.LearnFace(q.Person, q.Face, q.Photo)
			if err != nil {
				fail(w, 400, err)
				return
			}
			reply(w, 200, map[string]any{"person": q.Person, "face": face})
			return
		}
		p, err := a.st.AddPerson(Person{Name: q.Name, Gender: q.Gender, Faces: [][]float32{q.Face}, Photo: q.Photo, CreatedBy: "group photo"}, q.Force)
		var dup DuplicateError
		if errors.As(err, &dup) {
			reply(w, 409, map[string]string{"error": err.Error(), "code": dup.ID})
			return
		}
		if err != nil {
			fail(w, 400, err)
			return
		}
		reply(w, 200, map[string]any{"person": p.ID, "added": true})
	})
	do("POST /a/group/undo", func(w http.ResponseWriter, r *http.Request) {
		var q struct {
			Person string
			Face   int64
			Added  bool
		}
		if !body(w, r, &q) {
			return
		}
		var err error
		if q.Added {
			err = a.st.RemovePerson(q.Person)
		} else if q.Face > 0 {
			err = a.st.ForgetFace(q.Person, q.Face)
		}
		if err != nil {
			fail(w, 400, err)
			return
		}
		reply(w, 200, map[string]bool{"ok": true})
	})
}
