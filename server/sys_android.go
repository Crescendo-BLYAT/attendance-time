package main

import (
	"bufio"
	"fmt"
	"os"
	"path/filepath"
	"strings"
	"sync/atomic"
	"time"
	_ "time/tzdata" // some tablets have no readable time zone list
)

// On a tablet the server runs as a program inside the Attendance Server app
// (android/tablet). The app shows the pages, keeps the server alive and does everything
// that needs Android: files, notifications, starting with the tablet.
var title = "Attendance Server"

type system struct{}

const machine = "tablet"

func (system) Open(string) error       { return nil }
func (system) Reveal(string) error     { return nil }
func (system) Autostart() bool         { return false }
func (system) SetAutostart(bool) error { return nil }
func (system) FollowAutostart() error  { return nil }
func (system) AllowFirewall(int) error { return nil }
func firstCopy() bool                  { return true }
func fatal(msg string, err error) {
	fmt.Println("error " + msg)
	fmt.Fprintln(os.Stderr, msg, err)
	os.Exit(1)
}
func runWindow(page, _ string, _ bool) { fmt.Println(page); select {} }

func init() {
	// Go does not know the time zone of an Android device and would count days in UTC.
	if l, err := time.LoadLocation(os.Getenv("TZ")); err == nil && os.Getenv("TZ") != "" {
		time.Local = l
	}
	if os.Getenv("ATT_APP") == "" {
		return // started by hand, for a test
	}
	if n := os.Getenv("ATT_NAME"); n != "" {
		hostName = func() string { return n } // the device's own answer is "localhost"
	}
	var ips atomic.Value
	ips.Store([]string{})
	lanIPs = func() []string { return ips.Load().([]string) }
	go func() {
		in := bufio.NewScanner(os.Stdin)
		for in.Scan() {
			if l, ok := strings.CutPrefix(in.Text(), "ips "); ok {
				ips.Store(strings.Fields(l))
			}
		}
		os.Exit(0) // the app is gone; never keep the port from its next start
	}()
}

func desktopDir() string {
	home, _ := os.UserHomeDir()
	return filepath.Join(home, "Desktop")
}
