package main

import (
	"database/sql"

	_ "github.com/mattn/go-sqlite3"
)

// openFile opens a database file, with the settings of the live one or plain. Android ends
// programs that make system calls its own C library does not use, as the SQLite in db.go does.
// This one is built on that library.
func openFile(path string, live bool) (*sql.DB, error) {
	p := "file:" + path
	if live {
		p += "?_journal_mode=WAL&_synchronous=FULL&_busy_timeout=5000&_secure_delete=on"
	}
	return sql.Open("sqlite3", p)
}
