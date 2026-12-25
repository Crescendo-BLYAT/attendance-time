package main

import (
	"testing"
	"time"
)

func TestLocks(t *testing.T) {
	now := time.Now()
	l := Locks{now: func() time.Time { return now }}
	ok := func() error { return nil }
	if err := l.Hold("a", "Dina", []string{"p1", "p2"}, false); err != nil {
		t.Fatal(err)
	}
	if l.Hold("b", "Rani", []string{"p3", "p2"}, false) == nil {
		t.Fatal("a held entry was taken")
	}
	if len(l.Others("a")) != 0 || l.Others("b")["p1"] != "Dina" || l.Others("b")["p3"] != "" {
		t.Fatal("all or nothing", l.Others("b"))
	}
	if l.Guard("b", "Rani", []string{"p1"}, ok) == nil {
		t.Fatal("changed a held entry")
	}
	if err := l.Guard("a", "Dina", []string{"p1"}, ok); err != nil {
		t.Fatal(err)
	}
	now = now.Add(lockLife + time.Second)
	if err := l.Guard("b", "Rani", []string{"p1"}, ok); err != nil {
		t.Fatal("a lock that was not renewed must end:", err)
	}
	l.Hold("a", "Dina", []string{"p1"}, false)
	if l.Hold("server", "The server PC", []string{"p1"}, true) != nil || l.Others("a")["p1"] != "The server PC" {
		t.Fatal("the server takes over")
	}
}
