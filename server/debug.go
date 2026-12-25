package main

import (
	"os"
	"sync"
)

// debugLog writes server.log only while it is switched on in Settings.
type debugLog struct {
	mu   sync.Mutex
	path string
	f    *os.File
}

func (d *debugLog) Write(b []byte) (int, error) {
	d.mu.Lock()
	defer d.mu.Unlock()
	if d.f != nil {
		if fi, err := d.f.Stat(); err == nil && fi.Size() > 5<<20 {
			d.f.Truncate(0)
		}
		d.f.Write(b)
	}
	return len(b), nil
}

// Set starts a log, or stops it and deletes the file.
func (d *debugLog) Set(on bool) error {
	d.mu.Lock()
	defer d.mu.Unlock()
	if on == (d.f != nil) {
		if !on {
			os.Remove(d.path) // left by 1.0.1 or older, which always wrote one
		}
		return nil
	}
	if !on {
		d.f.Close()
		d.f = nil
		return os.Remove(d.path)
	}
	f, err := os.OpenFile(d.path, os.O_CREATE|os.O_WRONLY|os.O_APPEND, 0o600)
	if err == nil {
		d.f = f
	}
	return err
}
