//go:build !android

package main

import (
	"database/sql"
	"path/filepath"

	_ "modernc.org/sqlite"
)

// openFile opens a database file, with the settings of the live one or plain.
func openFile(path string, live bool) (*sql.DB, error) {
	p := "file:" + filepath.ToSlash(path)
	if live {
		p += "?_pragma=journal_mode(WAL)&_pragma=synchronous(FULL)&_pragma=busy_timeout(5000)&_pragma=secure_delete(ON)"
	}
	return sql.Open("sqlite", p)
}
