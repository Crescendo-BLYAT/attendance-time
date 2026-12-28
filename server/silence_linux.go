//go:build linux || android

package main

import "syscall"

// giveUpOnSilence drops a connection when what was sent stays unanswered for a
// minute and a half, as when a phone walks out of range. Left alone, Linux (and
// so a tablet) would go on showing it as connected for a quarter of an hour.
func giveUpOnSilence(_, _ string, c syscall.RawConn) error {
	const tcpUserTimeout = 18
	return c.Control(func(fd uintptr) { syscall.SetsockoptInt(int(fd), syscall.IPPROTO_TCP, tcpUserTimeout, 90_000) })
}
