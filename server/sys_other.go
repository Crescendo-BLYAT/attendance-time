//go:build !windows && !android

package main

import (
	"fmt"
	"os"
	"path/filepath"
)

// Development stand-in, so the server can be run and tested on Linux and macOS.
var title = "Attendance Server"

type system struct{}

const machine = "PC"

func (system) Open(string) error       { return nil }
func (system) Reveal(string) error     { return nil }
func (system) Autostart() bool         { return false }
func (system) SetAutostart(bool) error { return nil }
func (system) FollowAutostart() error  { return nil }
func (system) AllowFirewall(int) error { return nil }
func firstCopy() bool                  { return true }
func fatal(msg string, err error)      { fmt.Fprintln(os.Stderr, msg, err); os.Exit(1) }
func runWindow(page, _ string, _ bool) { fmt.Println(page); select {} }

func desktopDir() string {
	home, _ := os.UserHomeDir()
	return filepath.Join(home, "Desktop")
}
