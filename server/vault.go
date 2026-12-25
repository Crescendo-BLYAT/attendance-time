package main

import (
	"crypto/aes"
	"crypto/cipher"
	"crypto/rand"
	"crypto/sha256"
	"encoding/base32"
	"errors"
	"os"
	"path/filepath"
	"strings"
)

// Backups are locked with a key made from the recovery code. The code is kept beside
// the database, so this PC opens its own backups by itself; another PC asks for it.

const backupExt = ".attbak"

var backupMagic = []byte("ATTBAK1\n")

var errCode = errors.New("this backup needs the recovery code of the server that made it")

func (s *Store) codeFile() string { return filepath.Join(filepath.Dir(s.path), "recovery-code.txt") }

// RecoveryCode returns this PC's code and makes one on first use.
func (s *Store) RecoveryCode() (string, error) {
	b, err := os.ReadFile(s.codeFile())
	if err == nil {
		if c := cleanCode(string(b)); len(c) == 24 {
			return showCode(c), nil
		}
		// Never replace it silently: existing backups would become unreadable.
		return "", errors.New("the recovery code file is damaged")
	}
	if !errors.Is(err, os.ErrNotExist) {
		return "", err
	}
	r := make([]byte, 15)
	if _, err := rand.Read(r); err != nil {
		return "", err
	}
	c := showCode(cleanCode(base32.StdEncoding.EncodeToString(r)))
	return c, writeWhole(s.codeFile(), []byte(c+"\n"))
}

// cleanCode drops spaces and dashes and settles look-alike characters.
func cleanCode(c string) string {
	c = strings.NewReplacer("O", "8", "0", "8", "I", "9", "1", "9").Replace(strings.ToUpper(c))
	return strings.Map(func(r rune) rune {
		if r >= 'A' && r <= 'Z' || r >= '0' && r <= '9' {
			return r
		}
		return -1
	}, c)
}

func showCode(c string) string {
	l := []string{}
	for ; len(c) > 4; c = c[4:] {
		l = append(l, c[:4])
	}
	return strings.Join(append(l, c), "-")
}

func sealer(code string) (cipher.AEAD, error) {
	k := sha256.Sum256([]byte("attendance backup|" + cleanCode(code)))
	b, err := aes.NewCipher(k[:])
	if err != nil {
		return nil, err
	}
	return cipher.NewGCM(b)
}

func lock(code string, plain []byte) ([]byte, error) {
	g, err := sealer(code)
	if err != nil {
		return nil, err
	}
	out := append([]byte{}, backupMagic...)
	nonce := make([]byte, g.NonceSize())
	if _, err := rand.Read(nonce); err != nil {
		return nil, err
	}
	return g.Seal(append(out, nonce...), nonce, plain, backupMagic), nil
}

func unlock(code string, b []byte) ([]byte, error) {
	g, err := sealer(code)
	if err != nil {
		return nil, err
	}
	n := len(backupMagic)
	if len(b) < n+g.NonceSize() || string(b[:n]) != string(backupMagic) {
		return nil, errors.New("the backup is damaged, so nothing was changed")
	}
	p, err := g.Open(nil, b[n:n+g.NonceSize()], b[n+g.NonceSize():], backupMagic)
	if err != nil {
		return nil, errCode
	}
	return p, nil
}

// writeWhole leaves either the old file or the complete new one, never half of it.
func writeWhole(path string, b []byte) error {
	tmp := path + ".part"
	f, err := os.OpenFile(tmp, os.O_CREATE|os.O_TRUNC|os.O_WRONLY, 0o600)
	if err != nil {
		return err
	}
	_, err = f.Write(b)
	if err == nil {
		err = f.Sync()
	}
	if e := f.Close(); err == nil {
		err = e
	}
	if err == nil {
		err = os.Rename(tmp, path)
	}
	if err != nil {
		os.Remove(tmp)
	}
	return err
}

// lockOldBackups encrypts the readable copies that 1.0.1 and older made.
func (s *Store) lockOldBackups() {
	l, _ := filepath.Glob(filepath.Join(s.backupDir(), "*.db"))
	if len(l) == 0 {
		return
	}
	code, err := s.RecoveryCode()
	if err != nil {
		s.Log("Old backups could not be encrypted: %v", err)
		return
	}
	done := 0
	for _, p := range l {
		plain, err := os.ReadFile(p)
		if err != nil {
			continue
		}
		b, err := lock(code, plain)
		to := strings.TrimSuffix(p, ".db") + backupExt
		if err != nil || writeWhole(to, b) != nil {
			continue
		}
		// The readable copy goes only after the encrypted one has been read back.
		if b, err = os.ReadFile(to); err != nil {
			continue
		}
		if back, err := unlock(code, b); err != nil || string(back) != string(plain) {
			continue
		}
		if fi, err := os.Stat(p); err == nil {
			os.Chtimes(to, fi.ModTime(), fi.ModTime())
		}
		if os.Remove(p) == nil {
			done++
		}
	}
	if done > 0 {
		s.Log("Encrypted %d older backups", done)
	}
}

// SetBackupFolder turns the second copy on, or off with an empty folder.
func (s *Store) SetBackupFolder(dir string) error {
	dir = strings.Trim(strings.TrimSpace(dir), `"`)
	if dir != "" {
		if !filepath.IsAbs(dir) {
			return errors.New(`type the whole path, such as D:\Attendance backups`)
		}
		if err := os.MkdirAll(dir, 0o700); err != nil {
			return errors.New("that folder could not be opened. Is the drive plugged in?")
		}
		if a, err := os.Stat(dir); err == nil {
			if b, err := os.Stat(s.backupDir()); err == nil && os.SameFile(a, b) {
				return errors.New("choose a folder other than the first one")
			}
		}
		t := filepath.Join(dir, "test")
		if err := writeWhole(t, []byte("ok")); err != nil {
			return errors.New("that folder cannot be written to")
		}
		os.Remove(t)
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	s.setMeta("backup_folder", dir)
	return nil
}

// Mirror copies missing backups to the second folder whenever its drive is there.
func (s *Store) Mirror() error {
	s.copying.Lock()
	defer s.copying.Unlock()
	s.mu.Lock()
	dir := s.meta("backup_folder")
	s.mu.Unlock()
	if dir == "" {
		return nil
	}
	if fi, err := os.Stat(dir); err != nil || !fi.IsDir() {
		return errors.New("the second backup folder is not there. Is the drive plugged in?")
	}
	there := map[string]bool{}
	all := listBackups(dir)
	for _, b := range all {
		there[b.Name] = true
	}
	for _, b := range listBackups(s.backupDir()) {
		if !there[b.Name] {
			all = append(all, b)
		}
	}
	for _, b := range oldDaily(all) {
		if there[b.Name] {
			os.Remove(filepath.Join(dir, b.Name))
		}
		there[b.Name] = true // too old to copy
	}
	for _, b := range listBackups(s.backupDir()) {
		if there[b.Name] || !strings.HasSuffix(b.Name, backupExt) {
			continue
		}
		data, err := os.ReadFile(filepath.Join(s.backupDir(), b.Name))
		if err == nil {
			err = writeWhole(filepath.Join(dir, b.Name), data)
		}
		if err != nil {
			return errors.New("a backup could not be copied to the second folder: " + err.Error())
		}
	}
	return nil
}
