package main

import (
	"bytes"
	"encoding/json"
	"errors"
	"net/http/httptest"
	"os"
	"path/filepath"
	"strings"
	"testing"
	"time"
)

// A phone that was away while the PC restarted still hears about every change.
func TestRestartKeepsRevision(t *testing.T) {
	p := filepath.Join(t.TempDir(), "a.db")
	s, err := OpenStore(p)
	if err != nil {
		t.Fatal(err)
	}
	a := add(t, s, "Aisha", 1)
	x := todaySession(t, s)
	m := []Mark{{Person: a.ID, At: time.Now().UnixMilli()}}
	for range 4 { // repeats change no row
		s.AddMarks(x.ID, "P", m)
	}
	phone, epoch := s.rev, s.meta("epoch")
	s.Close()
	if s, err = OpenStore(p); err != nil {
		t.Fatal(err)
	}
	if s.rev < phone {
		t.Fatal("revision went back from", phone, "to", s.rev)
	}
	s.RemovePerson(a.ID)
	add(t, s, "Budi", 2)
	if l, _ := s.People(phone, true); len(l) != 2 || s.meta("epoch") != epoch {
		t.Fatal("the phone missed something", l)
	}
	// A database from 1.0.1 has no stored revision, so phones load everything once.
	s.db.Exec(`DELETE FROM meta WHERE key='rev'`)
	s.Close()
	s, _ = OpenStore(p)
	defer s.Close()
	if s.meta("epoch") == epoch {
		t.Fatal("phones were not told to load again after the update")
	}
}

// A PC that cannot save must never sound like "that session is gone".
func TestFailedSaveIsRetried(t *testing.T) {
	s := newStore(t)
	a := add(t, s, "Aisha", 1)
	x := todaySession(t, s)
	sv := &Server{st: s, live: map[string]liveInfo{}}
	now := time.Now().UnixMilli()
	send := func(path string, v any) int {
		b, _ := json.Marshal(v)
		r, w := httptest.NewRequest("POST", path, bytes.NewReader(b)), httptest.NewRecorder()
		map[string]func(){"marks": func() { sv.hMarks(w, r, Device{}) }, "unknown": func() { sv.hUnknown(w, r, Device{}) }, "set": func() { sv.hSet(w, r, Device{}) }, "review": func() { sv.hReview(w, r, Device{}) }}[path[1:]]()
		return w.Code
	}
	marks := func(id string) any { return map[string]any{"session": id, "marks": []Mark{{Person: a.ID, At: now}}} }
	stranger := map[string]any{"id": newID(), "session": x.ID, "at": now, "faces": [][]float32{face(5)}}
	set := Mark{Session: x.ID, Person: a.ID, Present: true}
	look := Review{ID: newID(), Session: x.ID, At: now, Faces: [][]float32{face(6)}, Photo: pic()}
	s.db.Exec(`PRAGMA query_only=ON`)
	for p, v := range map[string]any{"/marks": marks(x.ID), "/unknown": stranger, "/set": set, "/review": look} {
		if c := send(p, v); c != 503 {
			t.Error(p, "while the disk is full: want 503, got", c)
		}
	}
	s.db.Exec(`PRAGMA query_only=OFF`)
	for p, v := range map[string]any{"/marks": marks(x.ID), "/unknown": stranger, "/set": set, "/review": look} {
		if c := send(p, v); c != 200 {
			t.Error(p, "afterwards: want 200, got", c)
		}
	}
	if c := send("/marks", marks("gone")); c != 410 {
		t.Error("deleted session: want 410, got", c)
	}
}

func TestLateCountJoinsEndedSession(t *testing.T) {
	s := newStore(t)
	x := todaySession(t, s)
	s.CloseSession(x.ID, true)
	y := Session{Date: x.Date, Start: 480, End: 600, Room: "Other room"}
	if got, joined, _ := s.JoinSession(y, true); !joined || got.ID != x.ID {
		t.Fatal("an offline count made a second session for the same time")
	}
	if got, joined, _ := s.JoinSession(y, false); joined || got.ID == x.ID {
		t.Fatal("a new count went into an ended session")
	}
}

func TestReviews(t *testing.T) {
	s := newStore(t)
	a := add(t, s, "Aisha", 1)
	x := todaySession(t, s)
	now := time.Now().UnixMilli()
	send := func(id string, seed int64) {
		t.Helper()
		if err := s.AddReview(Review{ID: id, Session: x.ID, At: now, Device: "P", Gender: "female", Faces: [][]float32{face(seed)}, Photo: pic()}); err != nil {
			t.Fatal(err)
		}
	}
	send("review-one", 1)
	send("review-one", 1) // the reply was lost
	send("review-two", 1) // seen again by another phone
	send("review-three", 7)
	send("review-four", 8)
	l, err := s.Reviews()
	if err != nil || len(l) != 3 || s.ReviewCount() != 3 {
		t.Fatal("want three faces to look at", len(l), err)
	}
	for _, r := range l {
		if (r.ID == "review-one") != (r.Maybe == a.ID) || r.Counted {
			t.Fatal("wrong suggestion", r.ID, r.Maybe)
		}
	}
	if m, _ := s.Marks(x.ID, 0); len(m) != 0 {
		t.Fatal("an unsure face was counted")
	}
	// Cleanup never takes them.
	if _, err := s.Clean(CleanPlan{OldMonths: 3, Empty: true, Leftovers: true, Phones: true, Log: true}, true); err != nil || s.ReviewCount() != 3 {
		t.Fatal("cleanup removed a face", err)
	}
	if err := s.SettleReview("review-one", a.ID, ""); err != nil {
		t.Fatal(err)
	}
	if err := s.SettleReview("review-three", "", ""); err != nil {
		t.Fatal(err)
	}
	if err := s.DropReview("review-four"); err != nil {
		t.Fatal(err)
	}
	m, _ := s.Marks(x.ID, 0)
	ps, _ := s.People(0, false)
	if len(m) != 2 || len(ps) != 2 || ps[1].Name != "Unknown-PC-01" || !ps[1].HasPhoto {
		t.Fatal("wrong result", len(m), ps)
	}
	send("review-five", 1) // Aisha again, and she is counted by now
	if s.ReviewCount() != 0 {
		t.Fatal("someone already counted was put up for review")
	}
	send("review-four", 8) // a late resend does not bring it back
	if s.ReviewCount() != 0 || s.ReviewPhoto("review-four") != nil {
		t.Fatal("a removed face came back")
	}
	if s.SettleReview("review-one", a.ID, "") == nil {
		t.Fatal("decided twice")
	}
}

func TestBackupsAreEncryptedAndCopied(t *testing.T) {
	s := newStore(t)
	add(t, s, "Aisha Rahman", 1)
	usb := filepath.Join(t.TempDir(), "usb")
	if err := s.SetBackupFolder(usb); err != nil {
		t.Fatal(err)
	}
	b, err := s.Backup("manual")
	if err != nil {
		t.Fatal(err)
	}
	if err := s.Mirror(); err != nil {
		t.Fatal(err)
	}
	raw, err := os.ReadFile(filepath.Join(usb, b.Name))
	if err != nil || bytes.Contains(raw, []byte("Aisha")) || bytes.Contains(raw, []byte("SQLite")) {
		t.Fatal("the copy is missing or readable", err)
	}
	code, _ := s.RecoveryCode()

	// The PC is gone. A new one has only the drive and the code.
	n := newStore(t)
	n.SetBackupFolder(usb)
	if l := n.Backups(usb); len(l) != 1 || !l[0].Away {
		t.Fatal("the new PC does not see the drive", l)
	}
	if err := n.Restore(b.Name, ""); !errors.Is(err, errCode) {
		t.Fatal("want a question for the code, got", err)
	}
	if err := n.Restore(b.Name, "AAAA-BBBB"); !errors.Is(err, errCode) {
		t.Fatal("a wrong code was accepted", err)
	}
	if err := n.Restore(b.Name, strings.ToLower(strings.ReplaceAll(code, "-", " "))); err != nil {
		t.Fatal(err)
	}
	if p, _ := n.People(0, false); len(p) != 1 || p[0].Name != "Aisha Rahman" || n.meta("backup_folder") != usb {
		t.Fatal("not restored", p)
	}

	// Damage is noticed and changes nothing.
	raw[len(raw)-1] ^= 1
	os.WriteFile(filepath.Join(s.backupDir(), b.Name), raw, 0o600)
	if s.Restore(b.Name, "") == nil {
		t.Fatal("a damaged backup was accepted")
	}

	// Drive unplugged: said, and caught up later.
	os.Rename(usb, usb+"x")
	c, _ := s.Backup("manual")
	if s.Mirror() == nil {
		t.Fatal("a missing drive was not reported")
	}
	os.Rename(usb+"x", usb)
	if err := s.Mirror(); err != nil {
		t.Fatal(err)
	}
	if _, err := os.Stat(filepath.Join(usb, c.Name)); err != nil {
		t.Fatal(err)
	}

	// Only 14 daily copies stay, on both sides; the ones made by hand stay too.
	day := time.Now()
	for range 17 {
		day = day.AddDate(0, 0, 1)
		s.now = func() time.Time { return day }
		if _, err := s.Backup("daily"); err != nil {
			t.Fatal(err)
		}
		if err := s.Mirror(); err != nil {
			t.Fatal(err)
		}
	}
	for _, d := range []string{usb, s.backupDir()} {
		k := map[bool]int{}
		for _, b := range listBackups(d) {
			k[strings.Contains(b.Name, "daily")]++
		}
		if k[true] != 14 || k[false] < 2 {
			t.Fatal(d, k)
		}
	}
}

func TestDebugLogOnlyWhenOn(t *testing.T) {
	d := &debugLog{path: filepath.Join(t.TempDir(), "server.log")}
	os.WriteFile(d.path, []byte("from 1.0.1"), 0o600)
	d.Set(false)
	d.Write([]byte("x"))
	if _, err := os.Stat(d.path); err == nil {
		t.Fatal("a log was written while off")
	}
	d.Set(true)
	d.Write([]byte("hello"))
	if b, _ := os.ReadFile(d.path); string(b) != "hello" {
		t.Fatal("nothing was written while on")
	}
	d.Set(false)
	if _, err := os.Stat(d.path); err == nil {
		t.Fatal("the log stayed after turning it off")
	}
}

func TestOldBackupsGetEncrypted(t *testing.T) {
	s := newStore(t)
	add(t, s, "Aisha", 1)
	os.MkdirAll(s.backupDir(), 0o700)
	p := filepath.Join(s.backupDir(), "2026-12-24 08.00.00.000 daily.db")
	if _, err := s.db.Exec(`VACUUM INTO ?`, p); err != nil {
		t.Fatal(err)
	}
	s.lockOldBackups()
	if _, err := os.Stat(p); err == nil {
		t.Fatal("the readable copy is still there")
	}
	l := s.Backups("")
	if len(l) != 1 {
		t.Fatal(l)
	}
	add(t, s, "Budi", 2)
	if err := s.Restore(l[0].Name, ""); err != nil {
		t.Fatal(err)
	}
	if p, _ := s.People(0, false); len(p) != 1 {
		t.Fatal("not restored", p)
	}
}

func TestAlike(t *testing.T) {
	s := newStore(t)
	a, b := add(t, s, "Aisha", 1), add(t, s, "Bo", 7)
	u := add(t, s, "Unknown-9", 20)
	if err := s.AddReview(Review{ID: "review-one", Session: todaySession(t, s).ID, At: time.Now().UnixMilli(), Device: "P", Faces: [][]float32{face(7)}, Photo: pic()}); err != nil {
		t.Fatal(err)
	}
	if o, err := s.Alike("review-one"); err != nil || len(o) != 2 || o[0] != b.ID || o[1] != a.ID {
		t.Fatal("the most alike registered person should come first", o, err)
	}
	if o, err := s.Alike(u.ID); err != nil || len(o) != 2 {
		t.Fatal("only registered people can be picked", o, err)
	}
}

// Whatever order sightings arrive in, the earliest one is kept: from a phone that was
// away, or from a face someone only settled on the review page afterwards.
func TestFirstSightingWins(t *testing.T) {
	s := newStore(t)
	a := add(t, s, "Reina", 1)
	x := todaySession(t, s)
	now := time.Now().UnixMilli()
	if err := s.AddReview(Review{ID: "review-early", Session: x.ID, At: now - 3000, Device: "Phone-03", Room: "Studio", Faces: [][]float32{face(7)}, Photo: pic()}); err != nil {
		t.Fatal(err)
	}
	s.AddMarks(x.ID, "Phone-02", []Mark{{Person: a.ID, At: now, Room: "Main hall"}})
	r, err := s.AddMarks(x.ID, "Phone-01", []Mark{{Person: a.ID, At: now - 1000, Room: "Balcony"}})
	if err != nil || r[0].At != now-1000 || r[0].Device != "Phone-01" {
		t.Fatal("the answer should name the earlier sighting", r, err)
	}
	seen := func(at int64, device, room string) {
		t.Helper()
		m, err := s.Marks(x.ID, 0)
		if err != nil || len(m) != 1 || m[0].At != at || m[0].Device != device || m[0].Room != room {
			t.Fatal(m, err)
		}
	}
	seen(now-1000, "Phone-01", "Balcony")
	if err := s.SettleReview("review-early", a.ID, ""); err != nil {
		t.Fatal(err)
	}
	seen(now-3000, "Phone-03", "Studio")
}
