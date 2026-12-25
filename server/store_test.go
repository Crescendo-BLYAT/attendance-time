package main

import (
	"bytes"
	"image"
	"image/jpeg"
	"math/rand"
	"path/filepath"
	"sync"
	"testing"
	"time"
)

func face(seed int64) []float32 {
	r := rand.New(rand.NewSource(seed))
	v := make([]float32, vecLen)
	for i := range v {
		v[i] = float32(r.NormFloat64())
	}
	return v
}

func newStore(t *testing.T) *Store {
	s, err := OpenStore(filepath.Join(t.TempDir(), "a.db"))
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(s.Close)
	return s
}

func add(t *testing.T, s *Store, name string, seed int64) Person {
	t.Helper()
	p, err := s.AddPerson(Person{Name: name, Birthday: "1998-05-14", Gender: "male", Faces: [][]float32{face(seed)}}, false)
	if err != nil {
		t.Fatal(name, err)
	}
	return p
}

func todaySession(t *testing.T, s *Store) Session {
	x, _, err := s.JoinSession(Session{Date: time.Now().Format("2006-01-02"), Start: 0, End: 1440, Room: "Main room"}, false)
	if err != nil {
		t.Fatal(err)
	}
	return x
}

func TestManyPhonesCountOnce(t *testing.T) {
	s := newStore(t)
	var ids []string
	for i := range 20 {
		ids = append(ids, add(t, s, "Person "+string(rune('A'+i)), int64(i)).ID)
	}
	var wg sync.WaitGroup
	var mu sync.Mutex
	counted := map[string]int{}
	for phone := range 6 {
		wg.Add(1)
		go func() {
			defer wg.Done()
			x := todaySession(t, s)
			for _, id := range ids {
				r, err := s.AddMarks(x.ID, "Phone "+string(rune('1'+phone)), []Mark{{Person: id, At: time.Now().UnixMilli()}})
				if err != nil {
					t.Error(err)
					return
				}
				if r[0].Status == "counted" {
					mu.Lock()
					counted[id]++
					mu.Unlock()
				} else if r[0].Status != "already" || r[0].Device == "" {
					t.Error("unexpected", r[0])
				}
			}
		}()
	}
	wg.Wait()
	for _, id := range ids {
		if counted[id] != 1 {
			t.Fatalf("%s counted %d times", id, counted[id])
		}
	}
	l, _ := s.Sessions(9)
	if len(l) != 1 || l[0].Count != 20 {
		t.Fatalf("want one shared session with 20, got %+v", l)
	}
}

func TestNewPageStartOverAndMerge(t *testing.T) {
	s := newStore(t)
	a := add(t, s, "Aisha", 1)
	if a.Status != "regular" {
		t.Fatal("initial scan should add to regular")
	}
	x := todaySession(t, s)
	s.AddMarks(x.ID, "P1", []Mark{{Person: a.ID, At: time.Now().UnixMilli()}})
	s.EndInitialIfDue()
	if s.meta("initial") != "1" {
		t.Fatal("ended while the first session is still on")
	}
	s.CloseSession(x.ID, true)
	s.EndInitialIfDue()
	b := add(t, s, "Budi", 2)
	if b.Status != "new" {
		t.Fatal("after the initial scan people should go to new")
	}
	if _, err := s.AddPerson(Person{Name: "Aisha again", Faces: [][]float32{face(1)}}, false); err == nil {
		t.Fatal("same face registered twice")
	}
	f, _ := s.Workbook(time.Now().Format("2006-01"))
	if v, _ := f.GetCellValue("New", "A3"); v != "Budi" {
		t.Fatal("Budi should be on page 2, got", v)
	}
	s.SetStatus([]string{b.ID}, "regular")
	f, _ = s.Workbook(time.Now().Format("2006-01"))
	if v, _ := f.GetCellValue("Regular", "A4"); v != "Budi" {
		t.Fatal("Budi should have moved to page 1, got", v)
	}
	// Merge: Budi was counted, Aisha keeps one mark for the day.
	x2 := todaySession(t, s)
	s.AddMarks(x2.ID, "P1", []Mark{{Person: b.ID, At: time.Now().UnixMilli()}})
	if err := s.MergePeople(a.ID, b.ID); err != nil {
		t.Fatal(err)
	}
	m, _ := s.Marks(x2.ID, 0)
	n := 0
	for _, k := range m {
		if k.Present {
			n++
			if k.Person != a.ID {
				t.Fatal("mark did not move")
			}
		}
	}
	if n != 1 {
		t.Fatal("want 1 mark, got", n)
	}
	// Keep: old finished sessions must not end the new initial scan at once.
	if err := s.StartOver(true); err != nil {
		t.Fatal(err)
	}
	s.CloseSession(x2.ID, true)
	s.EndInitialIfDue()
	if c := add(t, s, "Citra", 3); c.Status != "regular" {
		t.Fatal("start over should reopen the initial scan")
	}
	if err := s.StartOver(false); err != nil {
		t.Fatal(err)
	}
	if p, _ := s.People(0, true); len(p) != 0 {
		t.Fatal("erase left people behind")
	}
	// ... and the backup made just before brings them back.
	if err := s.Restore(s.Backups("")[0].Name, ""); err != nil {
		t.Fatal(err)
	}
	if p, _ := s.People(0, false); len(p) != 2 {
		t.Fatal("restore: want 2 people, got", len(p))
	}
}

func TestHandCorrectionWinsAndCleanup(t *testing.T) {
	s := newStore(t)
	a := add(t, s, "Aisha", 1)
	x := todaySession(t, s)
	mark := []Mark{{Person: a.ID, At: time.Now().UnixMilli()}}
	s.AddMarks(x.ID, "P1", mark)
	s.SetPresent(x.ID, a.ID, "PC", false)
	if r, _ := s.AddMarks(x.ID, "P2", mark); r[0].Status != "removed" {
		t.Fatal("camera undid a hand correction", r)
	}
	old, _, _ := s.JoinSession(Session{Date: time.Now().AddDate(-2, 0, 0).Format("2006-01-02"), Start: 480, End: 600}, false)
	s.SetPresent(old.ID, a.ID, "PC", true)
	plan := CleanPlan{OldMonths: 12, Empty: true, Leftovers: true, Phones: true, Log: true}
	c, err := s.Clean(plan, false)
	if err != nil || c.OldSessions != 1 {
		t.Fatal(c, err)
	}
	if l, _ := s.Sessions(9); len(l) != 2 {
		t.Fatal("the preview deleted something")
	}
	if _, err = s.Clean(plan, true); err != nil {
		t.Fatal(err)
	}
	if l, _ := s.Sessions(9); len(l) != 1 || l[0].ID != x.ID {
		t.Fatal("wrong sessions left", l)
	}
	if _, _, err := s.Compact(); err != nil {
		t.Fatal(err)
	}
}

func TestPairing(t *testing.T) {
	var p Pairing
	code, _ := p.New()
	code = code[:4] + code[5:]
	n := "0123456789abcdef"
	if _, err := p.Use(n, proof(code, "phone", n, "attacker"), "real"); err == nil {
		t.Fatal("a proof made for another certificate was accepted")
	}
	if _, err := p.Use(n, proof(code, "phone", n, "real"), "real"); err != nil {
		t.Fatal(err)
	}
	if _, err := p.Use(n, proof(code, "phone", n, "real"), "real"); err == nil {
		t.Fatal("the code worked twice")
	}
	p.New()
	for range 5 {
		p.Use(n, "x", "real")
	}
	if p.Active() {
		t.Fatal("guessing was not stopped")
	}
}

func TestUnknownPeople(t *testing.T) {
	s := newStore(t)
	add(t, s, "Aisha", 1)
	s.SetInitial(false)
	var wg sync.WaitGroup
	var mu sync.Mutex
	got := map[string]int{}
	for range 5 { // five phones see the same stranger at the same moment
		wg.Add(1)
		go func() {
			defer wg.Done()
			p, err := s.AddUnknown(Person{Faces: [][]float32{face(9)}, Photo: pic()})
			if err != nil {
				t.Error(err)
			}
			mu.Lock()
			got[p.ID+p.Name]++
			mu.Unlock()
		}()
	}
	wg.Wait()
	if len(got) != 1 {
		t.Fatal("one stranger became several people", got)
	}
	p, _ := s.AddUnknown(Person{Faces: [][]float32{face(10)}, Photo: pic()})
	if p.Name != "Unknown-2" || p.Status != "new" || s.Photo(p.ID) == nil {
		t.Fatal("second stranger", p.Name, p.Status)
	}
	if q, _ := s.AddUnknown(Person{Faces: [][]float32{face(1)}}); q.Name != "Aisha" {
		t.Fatal("a registered person became", q.Name)
	}
	s.EditPerson(Person{ID: p.ID, Name: "Budi", Gender: "male"})
	if q, _ := s.AddUnknown(Person{Faces: [][]float32{face(11)}}); q.Name != "Unknown-3" {
		t.Fatal("numbers must not be used twice, got", q.Name)
	}
	s.RemovePerson(p.ID)
	if s.Photo(p.ID) != nil {
		t.Fatal("the photo outlived the person")
	}
	if _, err := s.AddUnknown(Person{Faces: [][]float32{face(12)}, Photo: []byte("<script>")}); err == nil {
		t.Fatal("something that is not a photo was accepted")
	}
}

func pic() []byte {
	var b bytes.Buffer
	jpeg.Encode(&b, image.NewRGBA(image.Rect(0, 0, 8, 8)), nil)
	return b.Bytes()
}
