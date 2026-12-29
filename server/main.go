// Attendance Server keeps the shared people and attendance for every paired phone.
package main

import (
	"context"
	"crypto/ecdsa"
	"crypto/elliptic"
	"crypto/rand"
	"crypto/sha256"
	"crypto/tls"
	"crypto/x509"
	"crypto/x509/pkix"
	"encoding/hex"
	"encoding/json"
	"encoding/pem"
	"flag"
	"fmt"
	"log"
	"math/big"
	"net"
	"net/http"
	"os"
	"path/filepath"
	"strings"
	"sync/atomic"
	"time"
)

var version = "1.14.5"

const (
	defaultPort = 8787
	findPort    = 8788
)

var hostName = func() string {
	h, _ := os.Hostname()
	if h == "" {
		h = "Attendance Server"
	}
	return h
}

// loadCert makes this server's own certificate on first run. Phones remember its
// fingerprint when they pair and refuse anything else.
func loadCert(dir string) (tls.Certificate, string, error) {
	cp, kp := filepath.Join(dir, "server.crt"), filepath.Join(dir, "server.key")
	c, err := tls.LoadX509KeyPair(cp, kp)
	if err != nil {
		if _, e := os.Stat(kp); e == nil {
			return c, "", fmt.Errorf("the server key could not be read: %w", err)
		}
		key, err := ecdsa.GenerateKey(elliptic.P256(), rand.Reader)
		if err != nil {
			return c, "", err
		}
		n, _ := rand.Int(rand.Reader, big.NewInt(1<<62))
		t := &x509.Certificate{SerialNumber: n, Subject: pkix.Name{CommonName: "attendance-server"}, NotBefore: time.Now().AddDate(0, 0, -2), NotAfter: time.Now().AddDate(30, 0, 0),
			KeyUsage: x509.KeyUsageDigitalSignature, ExtKeyUsage: []x509.ExtKeyUsage{x509.ExtKeyUsageServerAuth}, DNSNames: []string{"attendance-server"}}
		der, err := x509.CreateCertificate(rand.Reader, t, t, &key.PublicKey, key)
		if err != nil {
			return c, "", err
		}
		kb, _ := x509.MarshalPKCS8PrivateKey(key)
		if err := os.WriteFile(kp, pem.EncodeToMemory(&pem.Block{Type: "PRIVATE KEY", Bytes: kb}), 0o600); err != nil {
			return c, "", err
		}
		if err := os.WriteFile(cp, pem.EncodeToMemory(&pem.Block{Type: "CERTIFICATE", Bytes: der}), 0o600); err != nil {
			return c, "", err
		}
		if c, err = tls.LoadX509KeyPair(cp, kp); err != nil {
			return c, "", err
		}
	}
	h := sha256.Sum256(c.Certificate[0])
	return c, hex.EncodeToString(h[:]), nil
}

// answerFind lets phones locate the PC again after the router gives it a new address.
func (s *Server) answerFind() {
	c, err := net.ListenUDP("udp4", &net.UDPAddr{Port: findPort})
	if err != nil {
		log.Print(err)
		return
	}
	b := make([]byte, 256)
	for {
		n, from, err := c.ReadFromUDP(b)
		if err != nil {
			time.Sleep(time.Second)
			continue
		}
		if q := string(b[:n]); q == "ATTEND? *" && (s.pair.Active() || s.helperPair.Active()) || q == "ATTEND? "+s.ID() {
			r, _ := json.Marshal(map[string]any{"id": s.ID(), "port": s.port, "name": s.Name()})
			c.WriteToUDP(r, from)
		}
	}
}

func dataDir() string {
	d, err := os.UserConfigDir()
	if v := os.Getenv("LOCALAPPDATA"); v != "" {
		d, err = v, nil
	}
	if err != nil {
		d = "."
	}
	return filepath.Join(d, "Attendance Server")
}

func main() {
	dir := flag.String("data", dataDir(), "where the database lives")
	port := flag.Int("port", defaultPort, "port the phones use")
	admin := flag.String("admin", "127.0.0.1:0", "address of the window's own page")
	headless := flag.Bool("headless", false, "run without a window and print the page address")
	hidden := flag.Bool("hidden", false, "start in the tray")
	choose := flag.Bool("choose", false, "with -headless: ask a new device whether to be a server or a helper")
	kept := flag.Bool("kept", false, "for the installer: exit 10 if this PC keeps a list, 11 if it helps another, else 0")
	flag.Parse()

	if *kept {
		os.Exit(keeps(*dir))
	}
	// The Windows installer and each tablet app say which this is. Without that,
	// as with the single file run by itself, a new device is asked.
	role := os.Getenv("ATT_ROLE")
	if role == "" {
		role = strings.TrimSpace(readRole(*dir))
	}
	if _, err := os.Stat(filepath.Join(*dir, "helper.json")); role == "client" || role == "" && err == nil {
		title = "Attendance Client"
	}
	if !*headless && !firstCopy() {
		return
	}
	if err := os.MkdirAll(*dir, 0o700); err != nil {
		fatal("The data folder could not be made.", err)
	}
	debug := &debugLog{path: filepath.Join(*dir, "server.log")}
	log.SetOutput(debug)
	al, err := net.Listen("tcp4", *admin)
	if err != nil {
		fatal("The window could not be opened.", err)
	}
	// The window keeps its address while what is behind it changes.
	var front atomic.Pointer[http.Handler]
	serve := func(h http.Handler) { front.Store(&h) }
	token := newID() + newID()
	var st *Store
	server := func() {
		cert, fp, err := loadCert(*dir)
		if err != nil {
			fatal("The server certificate could not be loaded.", err)
		}
		st, err = OpenStore(filepath.Join(*dir, "attendance.db"))
		if err != nil {
			fatal("The database could not be opened.", err)
		}
		st.setMeta("mode", "server")
		debug.Set(st.meta("debug") == "1")
		s := &Server{debug: debug, st: st, fp: fp, port: *port, version: version, live: map[string]liveInfo{}}
		a := &Admin{Server: s, token: token, sys: system{}}
		l, err := listener(fmt.Sprintf(":%d", *port))
		if err != nil {
			fatal(fmt.Sprintf("Port %d is already used by another program.", *port), err)
		}
		phones := &http.Server{Handler: a.Network(), ReadHeaderTimeout: 10 * time.Second, IdleTimeout: 90 * time.Second, ErrorLog: log.New(quiet{}, "", 0)}
		go phones.Serve(tls.NewListener(l, &tls.Config{Certificates: []tls.Certificate{cert}, MinVersion: tls.VersionTLS12}))
		go s.answerFind()
		go keepUp(st)
		go s.watch(5 * time.Second)
		serve(a.Handler())
		stays.Store(true)
		if *headless {
			fmt.Println("mode server")
		}
	}

	// A device with nothing on it yet is asked: keep the list here, or help with one
	// kept elsewhere. Tests that run without a window stay servers unless asked.
	client := newClient(*dir, token, system{})
	asks := !*headless || os.Getenv("ATT_APP") != "" || *choose
	switch {
	case role == "client" || role != "server" && (client.link() != nil || asks && blank(filepath.Join(*dir, "attendance.db"))):
		if role != "client" {
			client.beServer = func() {
				if !stays.Load() {
					server()
				}
			}
		}
		serve(client.Handler())
		if *headless {
			fmt.Println("mode helper")
		}
	default:
		server()
	}
	go http.Serve(al, http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) { (*front.Load()).ServeHTTP(w, r) }))
	if !*headless {
		if err := (system{}).FollowAutostart(); err != nil {
			log.Print("start with Windows: ", err)
		}
	}
	page := "http://" + al.Addr().String() + "/#" + token
	if *headless {
		fmt.Println(page)
		select {}
	}
	runWindow(page, filepath.Join(*dir, "window"), *hidden)
	if st != nil {
		st.Close()
	}
}

// stays is set on a server, which goes on in the tray when its window is closed.
var stays atomic.Bool

// blank reports whether nothing has been kept on this device yet.
func blank(path string) bool {
	if _, err := os.Stat(path); err != nil {
		return true
	}
	st, err := OpenStore(path)
	if err != nil {
		return false
	}
	defer st.Close()
	var n int
	err = st.db.QueryRow(`SELECT (SELECT COUNT(*) FROM people)+(SELECT COUNT(*) FROM devices)+(SELECT COUNT(*) FROM sessions)`).Scan(&n)
	return err == nil && n == 0 && st.meta("mode") != "server"
}

// keeps tells the installer what must not change on this PC. A list that cannot be
// read counts as kept, so that a server is never turned into a client by mistake.
func keeps(dir string) int {
	if newClient(dir, "", system{}).link() != nil && strings.TrimSpace(readRole(dir)) != "server" {
		return 11
	}
	path := filepath.Join(dir, "attendance.db")
	if _, err := os.Stat(path); err != nil {
		return 0
	}
	db, err := openFile(path, false)
	if err != nil {
		return 10
	}
	defer db.Close()
	var n int
	if err := db.QueryRow(`SELECT (SELECT COUNT(*) FROM people)+(SELECT COUNT(*) FROM devices)+(SELECT COUNT(*) FROM sessions)`).Scan(&n); err != nil || n > 0 {
		return 10
	}
	return 0
}

func readRole(dir string) string {
	b, _ := os.ReadFile(filepath.Join(dir, "role.txt"))
	return string(b)
}

// listener takes the phones' and helpers' calls. The system checks on a silent
// connection only after two minutes, not every 15 seconds as Go would, which
// would keep waking a phone's radio; the server's own line a minute does the job.
func listener(address string) (net.Listener, error) {
	c := net.ListenConfig{KeepAliveConfig: net.KeepAliveConfig{Enable: true, Idle: 2 * time.Minute, Interval: 30 * time.Second, Count: 4}, Control: giveUpOnSilence}
	return c.Listen(context.Background(), "tcp4", address)
}

// keepUp does the server's background work.
func keepUp(st *Store) {
	st.lockOldBackups()
	missing := ""
	for {
		st.EndInitialIfDue()
		st.Daily()
		// Say it once when the drive goes missing, not every half minute.
		now := ""
		if err := st.Mirror(); err != nil {
			now = err.Error()
		}
		if now != "" && now != missing {
			st.Log("%s", now)
		}
		missing = now
		time.Sleep(30 * time.Second)
	}
}

// quiet drops TLS noise from port scanners.
type quiet struct{}

func (quiet) Write(b []byte) (int, error) {
	if !strings.Contains(string(b), "TLS handshake") {
		log.Print(string(b))
	}
	return len(b), nil
}
