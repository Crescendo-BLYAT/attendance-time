package main

import (
	"sync"
	"time"
)

// Locks keeps two people from changing the same entry at once. Whoever opens a
// person to change them holds the entry; everyone else is refused until they save,
// close, go idle or drop off the network. It lives in memory: a restart frees all.
type Locks struct {
	mu   sync.Mutex
	held map[string]held   // person id -> holder
	by   map[string]string // person id -> who saved the last change, for the "changed first" message
	now  func() time.Time
}

type held struct {
	holder, name string
	until        time.Time
}

// lockLife is how long a lock lasts when its holder stops renewing it.
const lockLife = 25 * time.Second

func (l *Locks) clock() time.Time {
	if l.now != nil {
		return l.now()
	}
	return time.Now()
}

func (l *Locks) busy(who string, ids []string) error {
	for _, id := range ids {
		if h, ok := l.held[id]; ok && h.holder != who && l.clock().Before(h.until) {
			return Refusal(h.name + " is editing this person right now")
		}
	}
	return nil
}

// Hold makes ids the entries that who is changing, and frees the ones held before.
// Either all of them are taken or none. take overrides another holder.
func (l *Locks) Hold(who, name string, ids []string, take bool) error {
	l.mu.Lock()
	defer l.mu.Unlock()
	if !take {
		if err := l.busy(who, ids); err != nil {
			return err
		}
	}
	l.release(who)
	if l.held == nil {
		l.held = map[string]held{}
	}
	for _, id := range ids {
		l.held[id] = held{who, name, l.clock().Add(lockLife)}
	}
	return nil
}

func (l *Locks) release(who string) {
	for id, h := range l.held {
		if h.holder == who || !l.clock().Before(h.until) {
			delete(l.held, id)
		}
	}
}

// Release frees everything who holds.
func (l *Locks) Release(who string) {
	l.mu.Lock()
	defer l.mu.Unlock()
	l.release(who)
}

// Others maps each entry someone else holds to their name.
func (l *Locks) Others(who string) map[string]string {
	l.mu.Lock()
	defer l.mu.Unlock()
	out := map[string]string{}
	for id, h := range l.held {
		if h.holder != who && l.clock().Before(h.until) {
			out[id] = h.name
		}
	}
	return out
}

// Guard runs a change to ids unless someone else holds one of them. Nothing can
// take a lock while the change is being written.
func (l *Locks) Guard(who, name string, ids []string, change func() error) error {
	l.mu.Lock()
	defer l.mu.Unlock()
	if err := l.busy(who, ids); err != nil {
		return err
	}
	if err := change(); err != nil {
		return err
	}
	if l.by == nil {
		l.by = map[string]string{}
	}
	for _, id := range ids {
		l.by[id] = name
	}
	return nil
}
