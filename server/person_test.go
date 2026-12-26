package main

import (
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
)

// The window sends what it showed before typing as "was", a name a Person also uses.
func TestWindowSavesDetails(t *testing.T) {
	s := newStore(t)
	p := Person{Name: "Unknown", Faces: [][]float32{make([]float32, vecLen)}}
	p.Faces[0][0] = 1
	p, err := s.AddPerson(p, true)
	if err != nil {
		t.Fatal(err)
	}
	h := (&Admin{Server: &Server{st: s}, token: "t"}).Handler()
	q := httptest.NewRequest(http.MethodPost, "http://127.0.0.1/a/person", strings.NewReader(
		`{"id":"`+p.ID+`","name":"Ana","birthday":"","gender":"","was":{"name":"`+p.Name+`","birthday":"","gender":""}}`))
	q.Host = "127.0.0.1:1"
	q.Header.Set("X-Token", "t")
	w := httptest.NewRecorder()
	h.ServeHTTP(w, q)
	if w.Code != 200 {
		t.Fatal(w.Code, w.Body)
	}
}
