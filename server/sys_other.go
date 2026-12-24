//go:build !windows

package main

import (
	"fmt"
	"log"
)

// Development stand-in, so the server can be run and tested on Linux and macOS.
type system struct{}

func (system) Open(string) error       { return nil }
func (system) Reveal(string) error     { return nil }
func (system) Autostart() bool         { return false }
func (system) SetAutostart(bool) error { return nil }
func (system) AllowFirewall(int) error { return nil }
func firstCopy() bool                  { return true }
func fatal(msg string, err error)      { log.Fatal(msg, " ", err) }
func runWindow(page, _ string, _ bool) { fmt.Println(page); select {} }
