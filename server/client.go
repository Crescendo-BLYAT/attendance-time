package main

// A PC or tablet can also help with a list that another one keeps. It then runs no
// server of its own: the window talks to this small forwarder, which passes every
// call to the server over TLS, pinned to the certificate seen while pairing. Only
// the pairing key is kept here; names and photos are never written to this device.

import (
	"bytes"
	"context"
	"crypto/sha256"
	"crypto/subtle"
	"crypto/tls"
	"crypto/x509"
	"encoding/hex"
	"encoding/json"
	"errors"
	"io"
	"net"
	"net/http"
	"os"
	"path/filepath"
	"strconv"
	"strings"
	"sync"
	"time"
)

type link struct {
	ServerID, ServerName, Fingerprint, Token, Name string
	Hosts                                          []string
	Port                                           int
}

type Client struct {
	path  string // helper.json
	token string // of this window
	sys   System
	// beServer turns this machine into the server instead. Nil once that is no choice.
	beServer func()

	mu   sync.Mutex
	conf *link
	said string // why the server is no longer connected
}

func newClient(dir, token string, sys System) *Client {
	c := &Client{path: filepath.Join(dir, "helper.json"), token: token, sys: sys}
	if b, err := os.ReadFile(c.path); err == nil {
		var l link
		if json.Unmarshal(b, &l) == nil && l.Token != "" {
			c.conf = &l
		}
	}
	return c
}

func (c *Client) link() *link {
	c.mu.Lock()
	defer c.mu.Unlock()
	if c.conf == nil {
		return nil
	}
	l := *c.conf
	l.Hosts = append([]string{}, l.Hosts...)
	return &l
}

func (c *Client) keep(l *link, said string) error {
	c.mu.Lock()
	defer c.mu.Unlock()
	c.conf, c.said = l, said
	if l == nil {
		if err := os.Remove(c.path); !errors.Is(err, os.ErrNotExist) {
			return err
		}
		return nil
	}
	b, _ := json.Marshal(l)
	return writeWhole(c.path, b)
}

// pinned talks only to the server with this certificate. seen receives the
// fingerprint found when none is expected yet, which pairing then proves.
func pinned(fp string, seen *string) *http.Client {
	return &http.Client{Timeout: 60 * time.Second, Transport: &http.Transport{
		DialContext:         (&net.Dialer{Timeout: 3 * time.Second}).DialContext,
		TLSHandshakeTimeout: 5 * time.Second, IdleConnTimeout: 60 * time.Second, Proxy: nil, DisableCompression: true,
		TLSClientConfig: &tls.Config{MinVersion: tls.VersionTLS12, InsecureSkipVerify: true, // the fingerprint is checked instead of a name
			VerifyPeerCertificate: func(raw [][]byte, _ [][]*x509.Certificate) error {
				if len(raw) == 0 {
					return errors.New("no certificate")
				}
				h := sha256.Sum256(raw[0])
				got := hex.EncodeToString(h[:])
				if fp == "" && seen != nil {
					*seen = got
					return nil
				}
				if got != fp {
					return errors.New("this is not the server this device paired with")
				}
				return nil
			}},
	}}
}

type found struct {
	ID   string `json:"id"`
	Name string `json:"name"`
	Host string `json:"host"`
	Port int    `json:"port"`
}

// discover asks the local network for a server: any that is adding someone ("*"),
// or the one with this id, wherever it is now.
func discover(id string, wait time.Duration) []found {
	c, err := net.ListenUDP("udp4", &net.UDPAddr{})
	if err != nil {
		return nil
	}
	defer c.Close()
	to := []net.IP{net.IPv4bcast, net.IPv4(127, 0, 0, 1)}
	ifs, _ := net.Interfaces()
	for _, i := range ifs {
		as, _ := i.Addrs()
		for _, a := range as {
			if p, ok := a.(*net.IPNet); ok && p.IP.To4() != nil && p.IP.IsPrivate() {
				ip := p.IP.To4()
				b := net.IP{0, 0, 0, 0}
				for k := range 4 {
					b[k] = ip[k] | ^p.Mask[len(p.Mask)-4+k]
				}
				to = append(to, b)
			}
		}
	}
	for _, ip := range to {
		c.WriteToUDP([]byte("ATTEND? "+id), &net.UDPAddr{IP: ip, Port: findPort})
	}
	c.SetReadDeadline(time.Now().Add(wait))
	out, buf, had := []found{}, make([]byte, 512), map[string]bool{}
	for {
		n, from, err := c.ReadFromUDP(buf)
		if err != nil {
			return out
		}
		var f found
		if json.Unmarshal(buf[:n], &f) == nil && f.ID != "" && !had[f.ID] {
			had[f.ID], f.Host = true, from.IP.String()
			out = append(out, f)
		}
	}
}

// send passes one call to the server, trying each address it is known by and then
// looking for it again. A call is only repeated when it never reached the server.
func (c *Client) send(ctx context.Context, l *link, method, path string, data []byte) (*http.Response, error) {
	h := pinned(l.Fingerprint, nil)
	var last error
	try := func(host string, port int) (*http.Response, error) {
		r, err := http.NewRequestWithContext(ctx, method, "https://"+net.JoinHostPort(host, strconv.Itoa(port))+"/h"+path, bytes.NewReader(data))
		if err != nil {
			return nil, err
		}
		r.Header.Set("Authorization", "Bearer "+l.Token)
		return h.Do(r)
	}
	unsent := func(err error) bool {
		var op *net.OpError
		return errors.As(err, &op) && op.Op == "dial"
	}
	for _, host := range l.Hosts {
		res, err := try(host, l.Port)
		if err == nil || !unsent(err) {
			return res, err
		}
		last = err
	}
	for _, f := range discover(l.ServerID, 900*time.Millisecond) {
		if f.ID != l.ServerID {
			continue
		}
		res, err := try(f.Host, f.Port)
		if err == nil {
			l.Hosts, l.Port = []string{f.Host}, f.Port
			c.keep(l, "")
		}
		return res, err
	}
	if last == nil {
		last = errors.New("no address")
	}
	return nil, last
}

// connect pairs with the server at one of hosts, using the code shown there.
func (c *Client) connect(hosts []string, port int, code, name string) error {
	code = strings.ToUpper(strings.NewReplacer("-", "", " ", "").Replace(code))
	if len(code) != 8 {
		return errors.New("type the code of 8 letters and numbers shown on the server")
	}
	last := errors.New("no server answered at that address. Both must be on the same network")
	for _, host := range hosts {
		addr := "https://" + net.JoinHostPort(host, strconv.Itoa(port))
		var fp string
		// The first call only learns the certificate; the code is then proved against it.
		res, err := pinned("", &fp).Get(addr + "/h/hello")
		if err != nil {
			continue
		}
		res.Body.Close()
		nonce := newID()
		kind := machine
		q, _ := json.Marshal(map[string]string{"nonce": nonce, "proof": proof(code, "phone", nonce, fp), "name": name, "kind": kind})
		res, err = pinned(fp, nil).Post(addr+"/h/pair", "application/json", bytes.NewReader(q))
		if err != nil {
			last = errors.New("the connection broke off. Try again")
			continue
		}
		var a struct{ Token, Name, Proof, ServerID, ServerName, Error string }
		err = json.NewDecoder(io.LimitReader(res.Body, 1<<16)).Decode(&a)
		res.Body.Close()
		if err != nil {
			last = errors.New("that is not an Attendance Server of this version")
			continue
		}
		if res.StatusCode != 200 {
			return errors.New(a.Error)
		}
		if a.Proof != proof(code, "server", nonce, fp) {
			return errors.New("the server could not prove that it showed this code")
		}
		return c.keep(&link{ServerID: a.ServerID, ServerName: a.ServerName, Fingerprint: fp, Token: a.Token, Name: a.Name, Hosts: []string{host}, Port: port}, "")
	}
	return last
}

func (c *Client) Handler() http.Handler {
	m := http.NewServeMux()
	mine := func(r *http.Request) bool {
		return subtle.ConstantTimeCompare([]byte(r.Header.Get("X-Token")), []byte(c.token)) == 1
	}
	local := func(path string, fn func(w http.ResponseWriter, r *http.Request)) {
		m.HandleFunc(path, func(w http.ResponseWriter, r *http.Request) {
			if !mine(r) {
				fail(w, 403, errors.New("open Attendance Server from its icon"))
				return
			}
			fn(w, r)
		})
	}
	local("GET /local/state", func(w http.ResponseWriter, r *http.Request) {
		c.mu.Lock()
		said, on := c.said, c.conf != nil
		c.mu.Unlock()
		res := map[string]any{"connected": on, "said": said, "canServe": c.beServer != nil, "name": hostName(), "found": []found{}}
		if !on {
			res["found"] = discover("*", 700*time.Millisecond)
		}
		reply(w, 200, res)
	})
	local("POST /local/connect", func(w http.ResponseWriter, r *http.Request) {
		var q struct {
			Host, Code, Name string
			Port             int
		}
		if !body(w, r, &q) {
			return
		}
		host, port := strings.TrimSpace(q.Host), q.Port
		if h, p, err := net.SplitHostPort(host); err == nil {
			host = h
			port, _ = strconv.Atoi(p)
		}
		if port == 0 {
			port = defaultPort
		}
		hosts := []string{host}
		if host == "" {
			// No address typed: whoever is showing a code right now.
			hosts = nil
			for _, f := range discover("*", 900*time.Millisecond) {
				hosts, port = append(hosts, f.Host), f.Port
			}
			if len(hosts) == 0 {
				fail(w, 400, errors.New("no server was found. Show the code on the server, or type its address"))
				return
			}
		}
		if err := c.connect(hosts, port, q.Code, q.Name); err != nil {
			fail(w, 400, err)
			return
		}
		reply(w, 200, map[string]bool{"ok": true})
	})
	local("POST /local/server", func(w http.ResponseWriter, r *http.Request) {
		if c.beServer == nil || c.link() != nil {
			fail(w, 400, errors.New("disconnect first"))
			return
		}
		reply(w, 200, map[string]bool{"ok": true})
		go c.beServer()
	})
	local("POST /local/disconnect", func(w http.ResponseWriter, r *http.Request) {
		if l := c.link(); l != nil {
			ctx, cancel := context.WithTimeout(r.Context(), 4*time.Second)
			defer cancel()
			if res, err := c.send(ctx, l, "POST", "/leave", nil); err == nil {
				res.Body.Close()
			}
		}
		if err := c.keep(nil, ""); err != nil {
			fail(w, 500, err)
			return
		}
		reply(w, 200, map[string]bool{"ok": true})
	})
	m.HandleFunc("/", func(w http.ResponseWriter, r *http.Request) {
		l := c.link()
		call := strings.HasPrefix(r.URL.Path, "/a/")
		if call && !mine(r) {
			fail(w, 403, errors.New("open Attendance Server from its icon"))
			return
		}
		if l == nil {
			c.ownPage(w, r)
			return
		}
		data, err := io.ReadAll(http.MaxBytesReader(w, r.Body, 1<<20))
		if err != nil {
			fail(w, 400, errors.New("the request could not be read"))
			return
		}
		// The sheet is saved here, on the helper's own machine.
		if r.Method == "POST" && r.URL.Path == "/a/export" {
			c.export(w, r, l, data)
			return
		}
		path := r.URL.Path
		if r.URL.RawQuery != "" {
			path += "?" + r.URL.RawQuery
		}
		res, err := c.send(r.Context(), l, r.Method, path, data)
		if err != nil {
			if call {
				fail(w, 502, errors.New("cannot reach "+l.ServerName+". Is it running, on the same network?"))
			} else {
				c.ownPage(w, r)
			}
			return
		}
		defer res.Body.Close()
		if res.StatusCode == 401 {
			c.keep(nil, l.ServerName+" removed this device")
			if call {
				fail(w, 401, errors.New(l.ServerName+" removed this device"))
			} else {
				c.ownPage(w, r)
			}
			return
		}
		for _, h := range []string{"Content-Type", "Content-Encoding", "Content-Length", "Cache-Control", "Content-Security-Policy"} {
			if v := res.Header.Get(h); v != "" {
				w.Header().Set(h, v)
			}
		}
		w.WriteHeader(res.StatusCode)
		io.Copy(w, res.Body)
	})
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if h, _, _ := net.SplitHostPort(r.Host); h != "127.0.0.1" {
			http.Error(w, "forbidden", 403)
			return
		}
		m.ServeHTTP(w, r)
	})
}

func (c *Client) export(w http.ResponseWriter, r *http.Request, l *link, data []byte) {
	var q struct{ Month string }
	if json.Unmarshal(data, &q) != nil {
		fail(w, 400, errors.New("the request could not be read"))
		return
	}
	if _, err := time.Parse("2006-01", q.Month); err != nil {
		fail(w, 400, errors.New("choose a month"))
		return
	}
	res, err := c.send(r.Context(), l, "GET", "/a/sheet?month="+q.Month, nil)
	if err != nil {
		fail(w, 502, errors.New("cannot reach "+l.ServerName))
		return
	}
	defer res.Body.Close()
	file, err := io.ReadAll(io.LimitReader(res.Body, 64<<20))
	if err != nil || res.StatusCode != 200 {
		fail(w, 502, errors.New("the sheet could not be fetched"))
		return
	}
	saveDownload(w, c.sys, q.Month, file)
}

// ownPage is what shows without a server: the page to connect from.
func (c *Client) ownPage(w http.ResponseWriter, r *http.Request) {
	name, typ := "", ""
	switch r.URL.Path {
	case "/", "/tablet":
		name, typ = "connect.html", "text/html; charset=utf-8"
	case "/connect.js":
		name, typ = "connect.js", "text/javascript; charset=utf-8"
	case "/app.css":
		name, typ = "app.css", "text/css; charset=utf-8"
	case "/pages.css":
		name, typ = "pages.css", "text/css; charset=utf-8"
	case "/logo.jpg":
		name, typ = "logo.jpg", "image/jpeg"
	case "/inter.woff2":
		name, typ = "inter.woff2", "font/woff2"
	default:
		http.NotFound(w, r)
		return
	}
	b, _ := web.ReadFile("web/" + name)
	if name == "connect.html" {
		b = bytes.Replace(b, []byte(`data-machine="pc"`), []byte(`data-machine="`+strings.ToLower(machine)+`"`), 1)
	}
	w.Header().Set("Content-Type", typ)
	w.Header().Set("Cache-Control", "no-store")
	w.Header().Set("Content-Security-Policy", "default-src 'self'; img-src 'self' data:; style-src 'self' 'unsafe-inline'; frame-ancestors 'none'")
	w.Write(b)
}
