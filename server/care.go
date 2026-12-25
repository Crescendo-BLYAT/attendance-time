package main

import (
	"database/sql"
	"errors"
	"fmt"
	"io"
	"os"
	"path/filepath"
	"sort"
	"strconv"
	"strings"
	"time"
)

const keepBackups = 14

type Backup struct {
	Name string `json:"name"`
	At   int64  `json:"at"`
	Size int64  `json:"size"`
}

func (s *Store) backupDir() string { return filepath.Join(filepath.Dir(s.path), "backups") }

// Backup writes a complete, compacted copy while phones keep working.
func (s *Store) Backup(kind string) (Backup, error) {
	s.mu.Lock()
	defer s.mu.Unlock()
	return s.backupLocked(kind)
}

func (s *Store) backupLocked(kind string) (Backup, error) {
	if err := os.MkdirAll(s.backupDir(), 0o700); err != nil {
		return Backup{}, err
	}
	name := fmt.Sprintf("%s %s.db", s.now().Format("2006-01-02 15.04.05.000"), kind)
	p := filepath.Join(s.backupDir(), name)
	if _, err := s.db.Exec(`VACUUM INTO ?`, p); err != nil {
		return Backup{}, err
	}
	// Only automatic copies rotate. Ones made by hand, or before a reset, stay.
	auto := []Backup{}
	for _, b := range s.Backups() {
		if strings.HasSuffix(b.Name, " daily.db") {
			auto = append(auto, b)
		}
	}
	for i := keepBackups; i < len(auto); i++ {
		os.Remove(filepath.Join(s.backupDir(), auto[i].Name))
	}
	fi, err := os.Stat(p)
	if err != nil {
		return Backup{}, err
	}
	return Backup{name, fi.ModTime().UnixMilli(), fi.Size()}, nil
}

func (s *Store) Backups() []Backup {
	out := []Backup{}
	l, _ := os.ReadDir(s.backupDir())
	for _, e := range l {
		if fi, err := e.Info(); err == nil && strings.HasSuffix(e.Name(), ".db") {
			out = append(out, Backup{e.Name(), fi.ModTime().UnixMilli(), fi.Size()})
		}
	}
	sort.Slice(out, func(i, j int) bool { return out[i].Name > out[j].Name })
	return out
}

// Restore checks the copy, keeps a copy of today's data, then swaps. Paired
// phones stay paired.
func (s *Store) Restore(name string) error {
	if name != filepath.Base(name) || strings.ContainsAny(name, `/\`) || !strings.HasSuffix(name, ".db") {
		return errors.New("not a backup file")
	}
	src := filepath.Join(s.backupDir(), name)
	tmp := s.path + ".restore"
	for _, x := range []string{"", "-wal", "-shm"} {
		os.Remove(tmp + x)
	}
	if err := copyFile(src, tmp); err != nil {
		return errors.New("the backup could not be read")
	}
	defer os.Remove(tmp)
	chk, err := sql.Open("sqlite", "file:"+filepath.ToSlash(tmp))
	if err != nil {
		return err
	}
	var ok string
	var n int
	err = chk.QueryRow(`PRAGMA integrity_check`).Scan(&ok)
	if err == nil {
		err = chk.QueryRow(`SELECT COUNT(*) FROM sqlite_master WHERE name IN('people','faces','sessions','presence','devices','meta')`).Scan(&n)
	}
	chk.Close()
	if err != nil || ok != "ok" || n != 6 {
		return errors.New("the backup is damaged, so nothing was changed")
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	if _, err := s.backupLocked("before restore"); err != nil {
		return err
	}
	type dev struct {
		id, name, hash string
		paired, seen   int64
	}
	var devs []dev
	rows, err := s.db.Query(`SELECT id,name,token_hash,paired_at,last_seen FROM devices`)
	if err != nil {
		return err
	}
	for rows.Next() {
		var d dev
		rows.Scan(&d.id, &d.name, &d.hash, &d.paired, &d.seen)
		devs = append(devs, d)
	}
	rows.Close()
	name0 := s.meta("name")
	s.db.Close()
	old := s.path + ".old"
	os.Remove(old)
	os.Remove(s.path + "-wal")
	os.Remove(s.path + "-shm")
	err = os.Rename(s.path, old)
	if err == nil {
		if err = os.Rename(tmp, s.path); err != nil {
			os.Rename(old, s.path)
		}
	}
	db, err2 := openDB(s.path)
	if err2 != nil {
		os.Rename(old, s.path)
		db, _ = openDB(s.path)
		s.db = db
		return err2
	}
	s.db = db
	if err != nil {
		return err
	}
	s.db.Exec(`DELETE FROM devices`)
	for _, d := range devs {
		s.db.Exec(`INSERT INTO devices(id,name,token_hash,paired_at,last_seen) VALUES(?,?,?,?,?)`, d.id, d.name, d.hash, d.paired, d.seen)
	}
	s.setMeta("name", name0)
	s.setMeta("epoch", newID()) // tells phones to drop what they hold and load again
	s.loadRev()
	os.Remove(old)
	s.notify()
	return nil
}

func copyFile(a, b string) error {
	r, err := os.Open(a)
	if err != nil {
		return err
	}
	defer r.Close()
	w, err := os.OpenFile(b, os.O_CREATE|os.O_TRUNC|os.O_WRONLY, 0o600)
	if err != nil {
		return err
	}
	if _, err = io.Copy(w, r); err != nil {
		w.Close()
		return err
	}
	return w.Close()
}

func (s *Store) size() (n int64) {
	for _, x := range []string{"", "-wal"} {
		if fi, err := os.Stat(s.path + x); err == nil {
			n += fi.Size()
		}
	}
	return
}

// Compact checks the database and gives unused space back to Windows.
func (s *Store) Compact() (before, after int64, err error) {
	s.mu.Lock()
	defer s.mu.Unlock()
	if err = s.check(); err != nil {
		return
	}
	before = s.size()
	for _, q := range []string{`PRAGMA wal_checkpoint(TRUNCATE)`, `VACUUM`, `PRAGMA optimize`, `PRAGMA wal_checkpoint(TRUNCATE)`} {
		if _, err = s.db.Exec(q); err != nil {
			return
		}
	}
	return before, s.size(), nil
}

func (s *Store) check() error {
	var ok string
	if err := s.db.QueryRow(`PRAGMA integrity_check`).Scan(&ok); err != nil || ok != "ok" {
		return errors.New("the database has a problem. Restore the latest backup")
	}
	return nil
}

type CleanPlan struct {
	OldMonths int  `json:"oldMonths"` // 0 = leave attendance alone
	Empty     bool `json:"empty"`     // sessions nobody was counted in
	Leftovers bool `json:"leftovers"` // names of removed people with no attendance left
	Phones    bool `json:"phones"`    // phones not seen for 90 days
	Log       bool `json:"log"`       // activity older than 90 days
}

type CleanCount struct {
	OldSessions int `json:"oldSessions"`
	Empty       int `json:"empty"`
	Leftovers   int `json:"leftovers"`
	Phones      int `json:"phones"`
	Log         int `json:"log"`
}

var errDryRun = errors.New("dry run")

// Clean counts what the plan would delete; with run it backs up first, then deletes.
func (s *Store) Clean(p CleanPlan, run bool) (c CleanCount, err error) {
	if p.OldMonths < 0 || p.OldMonths == 1 || p.OldMonths == 2 {
		return c, errors.New("attendance can only be cleaned when it is at least 3 months old")
	}
	if run {
		if _, err = s.Backup("before cleanup"); err != nil {
			return
		}
	}
	now := s.now()
	today := now.Format("2006-01-02")
	quarter := now.AddDate(0, 0, -90).UnixMilli()
	err = s.write(func(tx *sql.Tx, rev int64) error {
		drop := func(n *int, where string, a ...any) error {
			if _, err := tx.Exec(`DELETE FROM presence WHERE session_id IN (SELECT id FROM sessions WHERE `+where+`)`, a...); err != nil {
				return err
			}
			r, err := tx.Exec(`DELETE FROM sessions WHERE `+where, a...)
			if err == nil {
				k, _ := r.RowsAffected()
				*n = int(k)
			}
			return err
		}
		del := func(n *int, q string, a ...any) error {
			r, err := tx.Exec(q, a...)
			if err == nil {
				k, _ := r.RowsAffected()
				*n = int(k)
			}
			return err
		}
		if p.OldMonths > 0 {
			// Whole months only, so a sheet is never left half empty.
			first := time.Date(now.Year(), now.Month(), 1, 0, 0, 0, 0, time.UTC).AddDate(0, -p.OldMonths, 0).Format("2006-01-02")
			if err := drop(&c.OldSessions, `date<?`, first); err != nil {
				return err
			}
			old := time.Date(now.Year(), now.Month(), 1, 0, 0, 0, 0, time.Local).AddDate(0, -p.OldMonths, 0).UnixMilli()
			if _, err := tx.Exec(`DELETE FROM roll_people WHERE roll_id IN (SELECT id FROM rolls WHERE started_at<?)`, old); err != nil {
				return err
			}
			if _, err := tx.Exec(`DELETE FROM rolls WHERE started_at<?`, old); err != nil {
				return err
			}
		}
		if p.Empty {
			if err := drop(&c.Empty, `date<? AND id NOT IN (SELECT session_id FROM presence WHERE present=1)`, today); err != nil {
				return err
			}
		}
		if p.Leftovers {
			if err := del(&c.Leftovers, `DELETE FROM people WHERE deleted=1 AND id NOT IN (SELECT person_id FROM presence WHERE present=1)`); err != nil {
				return err
			}
			tx.Exec(`DELETE FROM presence WHERE person_id NOT IN (SELECT id FROM people)`)
			tx.Exec(`DELETE FROM faces WHERE person_id NOT IN (SELECT id FROM people WHERE deleted=0)`)
			tx.Exec(`DELETE FROM photos WHERE person_id NOT IN (SELECT id FROM people WHERE deleted=0)`)
		}
		if p.Phones {
			if err := del(&c.Phones, `DELETE FROM devices WHERE last_seen<?`, quarter); err != nil {
				return err
			}
		}
		if p.Log {
			if err := del(&c.Log, `DELETE FROM log WHERE at<?`, quarter); err != nil {
				return err
			}
		}
		if !run {
			return errDryRun
		}
		// Deleted rows leave no trace to sync, so phones load everything again.
		_, err := tx.Exec(`UPDATE meta SET value=? WHERE key='epoch'`, newID())
		return err
	})
	if err == errDryRun {
		err = nil
	}
	return
}

// StartOver goes back to the initial scan. keep=true leaves everyone and their
// attendance; keep=false erases people, faces and attendance. Phones stay paired.
func (s *Store) StartOver(keep bool) error {
	if _, err := s.Backup("before start over"); err != nil {
		return err
	}
	if !keep {
		if err := s.write(func(tx *sql.Tx, rev int64) error {
			for _, q := range []string{`DELETE FROM presence`, `DELETE FROM sessions`, `DELETE FROM roll_people`, `DELETE FROM rolls`, `DELETE FROM faces`, `DELETE FROM photos`, `DELETE FROM people`, `DELETE FROM meta WHERE key='unknowns'`} {
				if _, err := tx.Exec(q); err != nil {
					return err
				}
			}
			_, err := tx.Exec(`UPDATE meta SET value=? WHERE key='epoch'`, newID())
			return err
		}); err != nil {
			return err
		}
	}
	return s.SetInitial(true)
}

// Daily runs the automatic jobs: a backup a day, and old attendance if asked for.
func (s *Store) Daily() {
	day := s.now().Format("2006-01-02")
	if s.meta("daily") == day {
		return
	}
	if _, err := s.Backup("daily"); err != nil {
		s.Log("The daily backup failed: %v", err)
		return
	}
	s.setMeta("daily", day)
	if m, _ := strconv.Atoi(s.meta("auto_months")); m >= 3 {
		if c, err := s.Clean(CleanPlan{OldMonths: m}, false); err == nil && c.OldSessions > 0 {
			if _, err := s.Clean(CleanPlan{OldMonths: m}, true); err == nil {
				s.Log("Deleted %d sessions older than %d months", c.OldSessions, m)
			}
		}
	}
}
