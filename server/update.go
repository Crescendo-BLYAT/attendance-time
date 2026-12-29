package main

// Says when a newer release is out, so the window can show a warning with a link to
// it. This is the only thing that goes to the internet: one question to GitHub for the
// latest release, with nothing about this device or the list in it. It is asked when
// the program opens and then once a day, and when the Check for updates button is pressed.
// Without internet the daily question stays quiet.

import (
	"encoding/json"
	"io"
	"net/http"
	"os"
	"strconv"
	"strings"
	"sync"
	"time"
)

const latestRelease = "https://api.github.com/repos/Crescendo-BLYAT/attendance-time/releases/latest"

type updateCheck struct {
	mu          sync.Mutex
	url         string
	asked, next time.Time
	tag         string
	files       []string
	reached     bool // the last question got an answer
}

var updates = &updateCheck{url: latestRelease}

// newer gives the version of the latest release when it is newer than have and its
// file for this kind of device, named prefix…suffix, is already attached. Else "".
func (u *updateCheck) newer(now time.Time, have, prefix, suffix string) string {
	u.mu.Lock()
	defer u.mu.Unlock()
	if !now.Before(u.next) || now.Before(u.asked) {
		u.asked, u.next = now, now.Add(time.Hour) // soon again when this fails
		tag, files, ok := u.ask()
		if u.reached = ok; ok {
			u.tag, u.files, u.next = tag, files, now.Add(24*time.Hour)
		}
	}
	latest, soon := u.offer(have, prefix, suffix)
	if soon {
		// Files are attached by hand after publishing. An answer from before this device's
		// file is there does not count, so the next look asks again (at most once a minute).
		if again := u.asked.Add(time.Minute); u.next.After(again) {
			u.next = again
		}
	}
	return latest
}

// look is newer for the Check for updates button: it asks GitHub right away and also says
// how that went, as "new", "current", "soon" (released, this device's file is not there
// yet) or "unreachable".
func (u *updateCheck) look(now time.Time, have, prefix, suffix string) (latest, state string) {
	u.mu.Lock()
	u.next = time.Time{}
	u.asked = time.Time{}
	u.mu.Unlock()
	latest = u.newer(now, have, prefix, suffix)
	u.mu.Lock()
	defer u.mu.Unlock()
	switch {
	case !u.reached:
		return latest, "unreachable"
	case latest != "":
		return latest, "new"
	case later(u.tag, have):
		return "", "soon"
	}
	return "", "current"
}

// offer gives the known release's version when it is newer than have and has this
// device's file. soon says it is newer but the file is not attached yet.
func (u *updateCheck) offer(have, prefix, suffix string) (latest string, soon bool) {
	if !later(u.tag, have) {
		return "", false
	}
	for _, f := range u.files {
		if strings.HasPrefix(f, prefix) && strings.HasSuffix(f, suffix) {
			return strings.TrimPrefix(u.tag, "v"), false
		}
	}
	return "", true
}

func (u *updateCheck) ask() (string, []string, bool) {
	r, err := http.NewRequest("GET", u.url, nil)
	if err != nil {
		return "", nil, false
	}
	r.Header.Set("Accept", "application/vnd.github+json")
	r.Header.Set("User-Agent", "AttendanceTime")
	res, err := (&http.Client{Timeout: 8 * time.Second}).Do(r)
	if err != nil {
		return "", nil, false
	}
	defer res.Body.Close()
	var a struct {
		Tag    string `json:"tag_name"`
		Assets []struct {
			Name string `json:"name"`
		} `json:"assets"`
	}
	if res.StatusCode != 200 || json.NewDecoder(io.LimitReader(res.Body, 1<<20)).Decode(&a) != nil {
		return "", nil, false
	}
	files := []string{}
	for _, f := range a.Assets {
		files = append(files, f.Name)
	}
	return a.Tag, files, true
}

// later reports whether version a is after b. Both are x.y.z, with or without a
// leading v; anything after a dash is ignored. An unreadable one is never later.
func later(a, b string) bool {
	parts := func(s string) (n [3]int, ok bool) {
		s, _, _ = strings.Cut(strings.TrimPrefix(s, "v"), "-")
		p := strings.Split(s, ".")
		if len(p) != 3 {
			return n, false
		}
		for i := range n {
			v, err := strconv.Atoi(p[i])
			if err != nil {
				return n, false
			}
			n[i] = v
		}
		return n, true
	}
	x, ok := parts(a)
	y, ok2 := parts(b)
	if !ok || !ok2 {
		return false
	}
	for i := range x {
		if x[i] != y[i] {
			return x[i] > y[i]
		}
	}
	return false
}

// replyUpdate answers the window. app is "Server" or "Client".
func replyUpdate(w http.ResponseWriter, r *http.Request, app string) {
	prefix, suffix := "AttendanceTime-Setup-", ".exe"
	if machine == "tablet" {
		prefix, suffix = "AttendanceTablet"+app+"-", ".apk"
	}
	// The Google Play version never asks GitHub: Google Play updates it.
	if os.Getenv("ATT_PLAY") != "" {
		reply(w, 200, map[string]string{"have": version, "latest": ""})
		return
	}
	if r.URL.Query().Get("now") != "" {
		latest, state := updates.look(time.Now(), version, prefix, suffix)
		reply(w, 200, map[string]string{"have": version, "latest": latest, "state": state})
		return
	}
	reply(w, 200, map[string]string{"have": version, "latest": updates.newer(time.Now(), version, prefix, suffix)})
}
