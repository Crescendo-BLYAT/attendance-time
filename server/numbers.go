package main

import (
	"database/sql"
	"fmt"
)

// Everyone has a number that tells people of the same name apart, shown as AT-00001.
// Rows are never deleted, so a number is never given twice. A merge leaves the dropped
// number pointing at the person who stays, marked old.
const numberSchema = `
CREATE TABLE IF NOT EXISTS numbers(n INTEGER PRIMARY KEY AUTOINCREMENT, person_id TEXT NOT NULL, old INTEGER NOT NULL DEFAULT 0);
CREATE INDEX IF NOT EXISTS numbers_person ON numbers(person_id);
`

// showNumber is how a number is written. Past 99999 it only gets longer.
func showNumber(n int64) string {
	if n == 0 {
		return ""
	}
	return fmt.Sprintf("AT-%05d", n)
}

func numberOf(q interface {
	QueryRow(string, ...any) *sql.Row
}, id string) (n int64) {
	q.QueryRow(`SELECT n FROM numbers WHERE person_id=? AND old=0 ORDER BY n LIMIT 1`, id).Scan(&n)
	return
}

// numberEveryone gives a number to anyone without one, in the order they were added.
// It reports whether there was somebody, as phones must then load everyone again.
func numberEveryone(db *sql.DB) (bool, error) {
	r, err := db.Exec(`INSERT INTO numbers(person_id) SELECT id FROM people WHERE id NOT IN (SELECT person_id FROM numbers) ORDER BY created_at, rowid`)
	if err != nil {
		return false, err
	}
	n, err := r.RowsAffected()
	return n > 0, err
}

type numberRow struct {
	n      int64
	person string
	old    bool
}

func allNumbers(db *sql.DB) (out []numberRow, err error) {
	rows, err := db.Query(`SELECT n,person_id,old FROM numbers ORDER BY n`)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	for rows.Next() {
		var x numberRow
		if err := rows.Scan(&x.n, &x.person, &x.old); err != nil {
			return nil, err
		}
		out = append(out, x)
	}
	return out, rows.Err()
}

// keepNumbers puts today's numbers into a restored database, so that one given out
// after the backup was made is never given to somebody else.
func keepNumbers(db *sql.DB, rows []numberRow) error {
	for _, x := range rows {
		if _, err := db.Exec(`INSERT OR IGNORE INTO numbers(n,person_id,old) VALUES(?1,?2,?3 OR EXISTS(SELECT 1 FROM numbers WHERE person_id=?2 AND old=0))`, x.n, x.person, x.old); err != nil {
			return err
		}
	}
	return nil
}
