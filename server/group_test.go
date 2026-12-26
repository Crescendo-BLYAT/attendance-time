package main

import (
	"bytes"
	"errors"
	"net/http/httptest"
	"os"
	"strings"
	"testing"
)

// axis is a face that looks like nobody else's.
func axis(i int) []float32 { v := make([]float32, vecLen); v[i] = 1; return v }

func TestGroupPhoto(t *testing.T) {
	s := newStore(t)
	ana, err := s.AddPerson(Person{Name: "Ana", Faces: [][]float32{axis(0)}}, false)
	if err != nil {
		t.Fatal(err)
	}
	ben, err := s.AddPerson(Person{Name: "Ben", Faces: [][]float32{axis(1)}}, false)
	if err != nil {
		t.Fatal(err)
	}
	near := axis(1)
	near[2] = 0.8
	order, sure, err := s.Closest(near)
	if err != nil || sure != ben.ID || order[0] != ben.ID || len(order) != 2 {
		t.Fatal(order, sure, err)
	}
	between := axis(0)
	between[1] = 1
	if _, sure, _ = s.Closest(between); sure != "" {
		t.Fatal("a face halfway between two people was given a name")
	}
	if _, sure, _ = s.Closest(axis(5)); sure != "" {
		t.Fatal("a stranger was given a name")
	}

	before := s.rev
	face, err := s.LearnFace(ben.ID, near, nil)
	if err != nil || face == 0 {
		t.Fatal(face, err)
	}
	if l, _ := s.People(before, true); len(l) != 1 || len(l[0].Faces) != 2 {
		t.Fatal("phones do not get the new look", l)
	}
	if again, err := s.LearnFace(ben.ID, near, nil); err != nil || again != 0 {
		t.Fatal("the same picture was learned twice", again, err)
	}
	if err := s.ForgetFace(ana.ID, face); err == nil {
		t.Fatal("took a look off someone who does not have it")
	}
	if err := s.ForgetFace(ben.ID, face); err != nil {
		t.Fatal(err)
	}
	var last int64
	s.db.QueryRow(`SELECT id FROM faces WHERE person_id=?`, ben.ID).Scan(&last)
	if err := s.ForgetFace(ben.ID, last); err == nil {
		t.Fatal("the only look of a person was removed")
	}
	var no Refusal
	if _, err := s.LearnFace("nobody-here", near, nil); !errors.As(err, &no) {
		t.Fatal(err)
	}
}

// People registered from a photo are only recognised by the phones when both use the same models.
func TestGroupModels(t *testing.T) {
	for _, n := range []string{"detect.onnx", "recognize.onnx", "gender.onnx"} {
		here, err := web.ReadFile("web/faces/" + n)
		if err != nil {
			t.Fatal(err)
		}
		phone, err := os.ReadFile("../android/app/src/main/assets/" + n)
		if err != nil {
			t.Fatal(err)
		}
		if !bytes.Equal(here, phone) {
			t.Errorf("%s differs from the phone's", n)
		}
	}
	h := (&Admin{Server: &Server{}, token: "t"}).Handler()
	for path, typ := range map[string]string{"/group.js": "text/javascript", "/faces/worker.js": "text/javascript", "/faces/ort.mjs": "text/javascript", "/faces/ort.wasm": "application/wasm", "/faces/detect.onnx": "application/octet-stream", "/faces/gender.onnx": "application/octet-stream"} {
		r := httptest.NewRequest("GET", path, nil)
		r.Host = "127.0.0.1:1"
		w := httptest.NewRecorder()
		h.ServeHTTP(w, r)
		if w.Code != 200 || w.Body.Len() == 0 || !strings.HasPrefix(w.Header().Get("Content-Type"), typ) || !strings.Contains(w.Header().Get("Content-Security-Policy"), "'wasm-unsafe-eval'") {
			t.Errorf("%s: %d %v", path, w.Code, w.Header())
		}
	}
}
