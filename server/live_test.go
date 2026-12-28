package main

import (
	"bufio"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
	"time"
)

// A line says something at once, again after a change, and now and then when
// nothing happens.
func TestPushedLine(t *testing.T) {
	st, err := OpenStore(t.TempDir() + "/a.db")
	if err != nil {
		t.Fatal(err)
	}
	defer st.Close()
	was := beat
	beat = 700 * time.Millisecond
	defer func() { beat = was }()
	s := &Server{st: st, live: map[string]liveInfo{}}
	a := &Admin{Server: s}
	ts := httptest.NewServer(http.HandlerFunc(a.events))
	defer ts.Close()
	res, err := http.Get(ts.URL)
	if err != nil {
		t.Fatal(err)
	}
	defer res.Body.Close()
	lines := make(chan string, 10)
	go func() {
		for in := bufio.NewScanner(res.Body); in.Scan(); {
			lines <- in.Text()
		}
	}()
	hear := func(want string) {
		t.Helper()
		select {
		case got := <-lines:
			if got != want {
				t.Fatalf("heard %q, want %q", got, want)
			}
		case <-time.After(3 * time.Second):
			t.Fatalf("nothing heard, want %q", want)
		}
	}
	hear("1")
	st.Poke()
	hear("2")
	hear("") // still there
}

// A phone's line stays silent when a change is nothing to that phone, and ends
// when the phone is unpaired.
func TestPhoneLineSaysOnlyNews(t *testing.T) {
	st, err := OpenStore(t.TempDir() + "/a.db")
	if err != nil {
		t.Fatal(err)
	}
	defer st.Close()
	s := &Server{st: st, fp: "0123456789abcdef", live: map[string]liveInfo{}}
	if _, err := st.db.Exec(`INSERT INTO devices(id,name,token_hash,paired_at,last_seen) VALUES('d','Phone',?,0,0)`, sum("tok")); err != nil {
		t.Fatal(err)
	}
	ts := httptest.NewServer(s.PhoneHandler())
	defer ts.Close()
	q, _ := http.NewRequest("GET", ts.URL+"/v1/events?since=0", nil)
	q.Header.Set("Authorization", "Bearer tok")
	res, err := http.DefaultClient.Do(q)
	if err != nil {
		t.Fatal(err)
	}
	defer res.Body.Close()
	lines := make(chan string, 10)
	go func() {
		defer close(lines)
		in := bufio.NewScanner(res.Body)
		in.Buffer(nil, 1<<20)
		for in.Scan() {
			lines <- in.Text()
		}
	}()
	next := func(wait time.Duration) (string, bool) {
		select {
		case l, ok := <-lines:
			return l, ok
		case <-time.After(wait):
			return "quiet", true
		}
	}
	if l, _ := next(3 * time.Second); !strings.Contains(l, `"full":true`) {
		t.Fatalf("first line %q", l)
	}
	next(time.Second) // it may follow once with its own arrival
	st.Poke()
	if l, _ := next(time.Second); l != "quiet" {
		t.Fatalf("said %q about nothing", l)
	}
	if err := st.SetInitial(false); err != nil {
		t.Fatal(err)
	}
	if l, _ := next(3 * time.Second); !strings.Contains(l, `"initial":false`) {
		t.Fatalf("after a change %q", l)
	}
	if err := s.Unpair("d"); err != nil {
		t.Fatal(err)
	}
	st.Poke()
	if l, ok := next(3 * time.Second); ok {
		t.Fatalf("line still open, said %q", l)
	}
}
