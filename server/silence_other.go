//go:build !linux && !android

package main

import "syscall"

// Windows gives up on an unanswered connection soon enough by itself.
func giveUpOnSilence(string, string, syscall.RawConn) error { return nil }
