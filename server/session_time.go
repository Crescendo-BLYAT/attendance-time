package main

// A session takes what a camera saw inside its time frame and before End session was
// pressed. Open again makes a new stretch of time, and whoever is counted in it is
// marked late, which the sheet shows in orange. Every sighting is judged by the time on
// it, so what a phone saved while it was away is judged the same way.

import (
	"database/sql"
	"errors"
	"time"
)

const reopenSchema = `
CREATE TABLE IF NOT EXISTS reopenings(session_id TEXT NOT NULL, opened INTEGER NOT NULL, closed INTEGER NOT NULL DEFAULT 0);
`

// timingUpgrade adds what older databases lack.
func timingUpgrade(db *sql.DB) error {
	for _, c := range [][2]string{{"sessions", "ended_at"}, {"presence", "late"}} {
		var n int
		if err := db.QueryRow(`SELECT COUNT(*) FROM pragma_table_info(?) WHERE name=?`, c[0], c[1]).Scan(&n); err != nil {
			return err
		}
		if n == 0 {
			if _, err := db.Exec(`ALTER TABLE ` + c[0] + ` ADD COLUMN ` + c[1] + ` INTEGER NOT NULL DEFAULT 0`); err != nil {
				return err
			}
		}
	}
	return nil
}

type rower interface {
	QueryRow(string, ...any) *sql.Row
}

// timing says whether a sighting at ms counts in the session, and whether it fell in
// time that was opened again by hand. A session that is gone is answered by the caller,
// so it counts here.
func timing(q rower, session string, ms int64) (counts, late bool, err error) {
	var date string
	var end int
	var closed bool
	var ended int64
	err = q.QueryRow(`SELECT date,end_min,closed,ended_at FROM sessions WHERE id=? AND deleted=0`, session).Scan(&date, &end, &closed, &ended)
	if errors.Is(err, sql.ErrNoRows) {
		return true, false, nil
	} else if err != nil {
		return false, false, err
	}
	t := time.UnixMilli(ms)
	if t.Format("2006-01-02") != date {
		return false, false, nil
	}
	// A session ended by an older version has no time for it: its time frame is all there is.
	if t.Hour()*60+t.Minute() < end && (ended == 0 || ms < ended) {
		return true, false, nil
	}
	err = q.QueryRow(`SELECT COUNT(*)>0 FROM reopenings WHERE session_id=? AND opened<=? AND (closed=0 OR closed>?)`, session, ms, ms).Scan(&late)
	return late, late, err
}

// Counts is timing for a caller outside a transaction.
func (s *Store) Counts(session string, ms int64) (bool, error) {
	s.mu.Lock()
	defer s.mu.Unlock()
	ok, _, err := timing(s.db, session, ms)
	return ok, err
}
