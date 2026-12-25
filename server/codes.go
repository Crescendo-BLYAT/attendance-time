package main

// Every phone has a short code of its own that goes into the names of the
// strangers it adds, such as Unknown-K7-01, and counts them by itself. So phones
// that are away from the server never give two people the same name.

import (
	"database/sql"
	"fmt"
	"math/rand/v2"
	"regexp"
	"strconv"
)

// Rows are never deleted: that keeps the code of an unpaired phone from being given out again.
const codeSchema = `CREATE TABLE IF NOT EXISTS codes(device_id TEXT PRIMARY KEY, code TEXT NOT NULL UNIQUE, last INTEGER NOT NULL DEFAULT 0);`

// Nothing that reads like something else: no B and 8, I L and 1, O and 0, S and 5, Z and 2, G and 6.
const codeLetters, codeDigits = "ACDEFHJKMNPQRTUVWXY", "34679"

// serverCode is for strangers no phone can be named for.
const serverCode = "PC"

// Plain Unknown-N names are from before phones had codes.
var unknownName = regexp.MustCompile(`^Unknown(-[A-Z][A-Z0-9]{1,2})?-\d+$`)

type dbOrTx interface {
	Exec(string, ...any) (sql.Result, error)
	QueryRow(string, ...any) *sql.Row
}

// codeFor gives a device its code, making one the first time. last is the
// highest number used with it. An empty device is the server itself.
func codeFor(q dbOrTx, device string) (code string, last int, err error) {
	for try := 0; ; try++ {
		err = q.QueryRow(`SELECT code,last FROM codes WHERE device_id=?`, device).Scan(&code, &last)
		if err != sql.ErrNoRows || try > 2000 {
			return
		}
		made := serverCode
		if device != "" {
			made = string(codeLetters[rand.IntN(len(codeLetters))]) + string(codeDigits[rand.IntN(len(codeDigits))])
			if try > 500 { // nearly every two-character code is taken
				made += string(codeDigits[rand.IntN(len(codeDigits))])
			}
		}
		if _, err = q.Exec(`INSERT OR IGNORE INTO codes(device_id,code) VALUES(?,?)`, device, made); err != nil {
			return
		}
	}
}

// nextUnknown gives a device's next Unknown-CODE-NN. Numbers are never used
// twice. A phone that counted without the server has named its strangers
// already: asked is kept when it is that phone's and still free.
func nextUnknown(tx *sql.Tx, device, asked string) (string, error) {
	code, last, err := codeFor(tx, device)
	if err != nil {
		return "", err
	}
	n, prefix := last+1, "Unknown-"+code+"-"
	if len(asked) > len(prefix) && asked[:len(prefix)] == prefix {
		if a, err := strconv.Atoi(asked[len(prefix):]); err == nil && a > n && a < n+1000 {
			n = a
		}
	}
	_, err = tx.Exec(`UPDATE codes SET last=? WHERE device_id=?`, n, device)
	return fmt.Sprintf("%s%02d", prefix, n), err
}
