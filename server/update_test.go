package main

import (
	"net/http"
	"net/http/httptest"
	"testing"
	"time"
)

func TestLater(t *testing.T) {
	for _, c := range []struct {
		a, b string
		want bool
	}{
		{"v1.11.0", "1.10.0", true}, {"v1.10.0", "1.10.0", false}, {"v1.9.3", "1.10.0", false},
		{"v2.0.0", "1.10.0", true}, {"v1.8.0-1", "1.8.0", false}, {"nightly", "1.10.0", false}, {"", "1.10.0", false},
	} {
		if later(c.a, c.b) != c.want {
			t.Errorf("later(%q, %q) = %v", c.a, c.b, !c.want)
		}
	}
}

func TestUpdateCheck(t *testing.T) {
	calls, status, body := 0, 200, `{"tag_name":"v1.11.0","assets":[]}`
	s := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, _ *http.Request) {
		calls++
		w.WriteHeader(status)
		w.Write([]byte(body))
	}))
	defer s.Close()
	u := &updateCheck{url: s.URL}
	at := time.Now()
	ask := func(after time.Duration, want string, wantCalls int) {
		t.Helper()
		got := u.newer(at.Add(after), "1.10.0", "AttendanceTime-Setup-", ".exe")
		if got != want || calls != wantCalls {
			t.Fatalf("after %v: %q with %d calls, want %q with %d", after, got, calls, want, wantCalls)
		}
	}
	ask(0, "", 1) // published, nothing attached yet
	ask(time.Second, "", 1)
	body = `{"tag_name":"v1.11.0","assets":[{"name":"AttendanceTime-Setup-1.11.0.exe"}]}`
	ask(time.Minute, "1.11.0", 2)  // the early answer did not count
	ask(24*time.Hour, "1.11.0", 2) // once a day
	status = 500
	ask(26*time.Hour, "1.11.0", 3) // a failure keeps what was known
	ask(26*time.Hour+time.Minute, "1.11.0", 3)

	// The button asks right away and says how it went.
	press := func(after time.Duration, have, want, wantState string) {
		t.Helper()
		before := calls
		got, state := u.look(at.Add(after), have, "AttendanceTime-Setup-", ".exe")
		if got != want || state != wantState || calls != before+1 {
			t.Fatalf("after %v: %q %q with %d calls, want %q %q with %d", after, got, state, calls, want, wantState, before+1)
		}
	}
	press(27*time.Hour, "1.10.0", "1.11.0", "unreachable") // what was known still shows
	status = 200
	press(27*time.Hour, "1.10.0", "1.11.0", "new")
	press(27*time.Hour, "1.11.0", "", "current")
	body = `{"tag_name":"v1.12.0","assets":[]}`
	press(27*time.Hour, "1.11.0", "", "soon")
}
