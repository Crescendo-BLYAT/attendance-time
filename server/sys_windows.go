//go:build windows

package main

import (
	_ "embed"
	"fmt"
	"log"
	"os"
	"os/exec"
	"path/filepath"
	"runtime"
	"strings"
	"sync"
	"syscall"
	"unsafe"

	"fyne.io/systray"
	webview2 "github.com/jchv/go-webview2"
	"golang.org/x/sys/windows"
	"golang.org/x/sys/windows/registry"
)

// Drawn from build/icon-big.svg (64 and up) and icon-small.svg. Windows takes the double-size picture and halves
// it for the tray, so the shapes sit on whole pixels at 16.
//
//go:embed build/icon.ico
var icon []byte

// title names the window and tray icon. main changes it on a client.
var title = "Attendance Server"

const (
	// appName is what "Start with Windows" and the firewall rule are filed under,
	// the same as in installer/setup.nsi.
	appName = "Attendance Server"
	runKey  = `Software\Microsoft\Windows\CurrentVersion\Run`
	// Written by installer/setup.nsi, which uses the same names.
	uninstallKey = `Software\Microsoft\Windows\CurrentVersion\Uninstall\AttendanceServer`
	quitName     = `Local\AttendanceServerQuit`
)

var (
	user32       = windows.NewLazySystemDLL("user32.dll")
	findWindow   = user32.NewProc("FindWindowW")
	showWindow   = user32.NewProc("ShowWindow")
	isVisible    = user32.NewProc("IsWindowVisible")
	isIconic     = user32.NewProc("IsIconic")
	metrics      = user32.NewProc("GetSystemMetrics")
	loadImage    = user32.NewProc("LoadImageW")
	sendMessage  = user32.NewProc("SendMessageW")
	foreground   = user32.NewProc("SetForegroundWindow")
	setWndProc   = user32.NewProc("SetWindowLongPtrW")
	setWindowPos = user32.NewProc("SetWindowPos")
	windowDpi    = user32.NewProc("GetDpiForWindow")
	fromWindow   = user32.NewProc("MonitorFromWindow")
	monitorInfo  = user32.NewProc("GetMonitorInfoW")
	callWndProc  = user32.NewProc("CallWindowProcW")
	shell32      = windows.NewLazySystemDLL("shell32.dll")
	shellExecute = shell32.NewProc("ShellExecuteW")
)

type system struct{}

// machine is what the texts call the computer this runs on.
const machine = "PC"

// desktopDir asks Windows, as the Desktop is not always under the user's folder (OneDrive moves it).
func desktopDir() string {
	if p, err := windows.KnownFolderPath(windows.FOLDERID_Desktop, 0); err == nil {
		return p
	}
	home, _ := os.UserHomeDir()
	return filepath.Join(home, "Desktop")
}

func shell(verb, file, args string) error {
	v, _ := windows.UTF16PtrFromString(verb)
	f, _ := windows.UTF16PtrFromString(file)
	a, _ := windows.UTF16PtrFromString(args)
	r, _, _ := shellExecute.Call(0, uintptr(unsafe.Pointer(v)), uintptr(unsafe.Pointer(f)), uintptr(unsafe.Pointer(a)), 0, 1)
	if r <= 32 {
		return fmt.Errorf("Windows did not allow that (code %d)", r)
	}
	return nil
}

func (system) Open(p string) error   { return shell("open", p, "") }
func (system) Reveal(p string) error { return shell("open", "explorer.exe", `/select,"`+p+`"`) }

func (system) Autostart() bool {
	k, err := registry.OpenKey(registry.CURRENT_USER, runKey, registry.QUERY_VALUE)
	if err != nil {
		return false
	}
	defer k.Close()
	_, _, err = k.GetStringValue(appName)
	return err == nil
}

// FollowAutostart points "Start with Windows" at this copy when it is switched
// on, since a downloaded file has a new name in every version. A copy that was
// set up with the installer keeps it: opening an old download must not take over.
func (s system) FollowAutostart() error {
	if !s.Autostart() {
		return nil
	}
	exe, err := os.Executable()
	if err != nil {
		return err
	}
	if in := installed(); in != "" && !strings.EqualFold(in, exe) {
		return nil
	}
	return s.SetAutostart(true)
}

// installed is the program the installer put on this PC, or "".
func installed() string {
	k, err := registry.OpenKey(registry.CURRENT_USER, uninstallKey, registry.QUERY_VALUE)
	if err != nil {
		return ""
	}
	defer k.Close()
	dir, _, err := k.GetStringValue("InstallLocation")
	if err != nil {
		return ""
	}
	exe := filepath.Join(dir, "AttendanceServer.exe")
	if _, err := os.Stat(exe); err != nil {
		return ""
	}
	return exe
}

func (system) SetAutostart(on bool) error {
	k, _, err := registry.CreateKey(registry.CURRENT_USER, runKey, registry.SET_VALUE)
	if err != nil {
		return err
	}
	defer k.Close()
	if !on {
		if err = k.DeleteValue(appName); err == registry.ErrNotExist {
			err = nil
		}
		return err
	}
	exe, err := os.Executable()
	if err != nil {
		return err
	}
	return k.SetStringValue(appName, `"`+exe+`" -hidden`)
}

// AllowFirewall asks Windows for permission, then lets phones on private
// networks reach this program only.
func (system) AllowFirewall(port int) error {
	exe, err := os.Executable()
	if err != nil {
		return err
	}
	rule := func(proto string, p int) string {
		return fmt.Sprintf(`netsh advfirewall firewall add rule name="%s" dir=in action=allow program="%s" protocol=%s localport=%d profile=private`, appName, exe, proto, p)
	}
	return shell("runas", "cmd.exe", fmt.Sprintf(`/c netsh advfirewall firewall delete rule name="%s" & %s & %s`, appName, rule("TCP", port), rule("UDP", findPort)))
}

func hwnd() uintptr {
	c, _ := windows.UTF16PtrFromString("webview") // so a folder window with the same name is not taken for it
	t, _ := windows.UTF16PtrFromString(title)
	h, _, _ := findWindow.Call(uintptr(unsafe.Pointer(c)), uintptr(unsafe.Pointer(t)))
	return h
}

// screenOf gives the scaling of the screen the window is on and its room beside
// the taskbar.
func screenOf(h uintptr) (dpi int, work windows.Rect, ok bool) {
	dpi = 96
	if windowDpi.Find() == nil {
		if d, _, _ := windowDpi.Call(h); d != 0 {
			dpi = int(d)
		}
	}
	info := struct {
		size          uint32
		monitor, work windows.Rect
		flags         uint32
	}{}
	info.size = uint32(unsafe.Sizeof(info))
	m, _, _ := fromWindow.Call(h, 2) // MONITOR_DEFAULTTONEAREST
	r, _, _ := monitorInfo.Call(m, uintptr(unsafe.Pointer(&info)))
	return dpi, info.work, r != 0
}

// minMaxInfo is MINMAXINFO, what Windows asks about a window's sizes.
type minMaxInfo struct{ reserved, maxSize, maxPosition, minTrack, maxTrack struct{ x, y int32 } }

// limitSize answers WM_GETMINMAXINFO, so the window cannot be made too small for
// its pages on whichever screen it is on.
func limitSize(h uintptr, info *minMaxInfo) {
	if dpi, work, ok := screenOf(h); ok {
		w, ht, _, _ := windowSizes(dpi, int(work.Right-work.Left), int(work.Bottom-work.Top))
		info.minTrack.x, info.minTrack.y = int32(w), int32(ht)
	}
}

// restoreSize sets what the window goes back to when it is un-maximised, in the
// middle of the screen. Call it before maximising.
func restoreSize(h uintptr) {
	dpi, work, ok := screenOf(h)
	if !ok {
		return
	}
	workW, workH := int(work.Right-work.Left), int(work.Bottom-work.Top)
	_, _, w, ht := windowSizes(dpi, workW, workH)
	x, y := int(work.Left)+(workW-w)/2, int(work.Top)+(workH-ht)/2
	setWindowPos.Call(h, 0, uintptr(x), uintptr(y), uintptr(w), uintptr(ht), 0x0014) // SWP_NOZORDER | SWP_NOACTIVATE
}

// bringUp opens the window maximised from the tray. A window that is already
// open keeps its size, and a minimised one goes back to the size it had.
func bringUp(h uintptr) {
	how := uintptr(5) // SW_SHOW
	if on, _, _ := isVisible.Call(h); on == 0 {
		how = 3 // SW_MAXIMIZE
	} else if small, _, _ := isIconic.Call(h); small != 0 {
		how = 9 // SW_RESTORE
	}
	showWindow.Call(h, how)
	foreground.Call(h)
}

// firstCopy lets one copy run; a second start just shows the first one's window.
func firstCopy() bool {
	n, _ := windows.UTF16PtrFromString(`Local\AttendanceServer`)
	_, err := windows.CreateMutex(nil, false, n)
	if err == windows.ERROR_ALREADY_EXISTS {
		if h := hwnd(); h != 0 {
			bringUp(h)
		}
		return false
	}
	return true
}

func fatal(msg string, err error) {
	log.Print(msg, " ", err)
	m, _ := windows.UTF16PtrFromString(msg + "\n\n" + err.Error())
	t, _ := windows.UTF16PtrFromString(title)
	windows.MessageBox(0, m, t, windows.MB_ICONERROR)
	os.Exit(1)
}

// darkTitle gives the window a dark title bar when Windows apps are set to dark,
// so it matches the page. Windows versions that cannot do it keep the normal bar.
func darkTitle(h uintptr) {
	k, err := registry.OpenKey(registry.CURRENT_USER, `Software\Microsoft\Windows\CurrentVersion\Themes\Personalize`, registry.QUERY_VALUE)
	if err != nil {
		return
	}
	defer k.Close()
	if light, _, err := k.GetIntegerValue("AppsUseLightTheme"); err != nil || light != 0 {
		return
	}
	set := windows.NewLazySystemDLL("dwmapi.dll").NewProc("DwmSetWindowAttribute")
	if set.Find() == nil {
		on := int32(1)
		set.Call(h, 20, uintptr(unsafe.Pointer(&on)), 4) // DWMWA_USE_IMMERSIVE_DARK_MODE
	}
}

// smallIcon gives the title bar the picture drawn for its size. The window
// library only loads the large one, which Windows would shrink.
func smallIcon(h uintptr) {
	var self windows.Handle
	if windows.GetModuleHandleEx(0, nil, &self) != nil {
		return
	}
	cx, _, _ := metrics.Call(49) // SM_CXSMICON
	if i, _, _ := loadImage.Call(uintptr(self), 1, 1, cx, cx, 0); i != 0 {
		sendMessage.Call(h, 0x0080, 0, i) // WM_SETICON, ICON_SMALL
	}
}

// onQuitRequest calls stop when the installer or uninstaller asks the server to
// close, so the database is closed properly before the program is replaced.
func onQuitRequest(stop func()) {
	n, _ := windows.UTF16PtrFromString(quitName)
	e, err := windows.CreateEvent(nil, 0, 0, n)
	if e == 0 {
		log.Print("quit event: ", err)
		return
	}
	go func() {
		if r, _ := windows.WaitForSingleObject(e, windows.INFINITE); r == windows.WAIT_OBJECT_0 {
			stop()
		}
	}()
}

// runWindow shows the page in a maximised window. Closing it leaves the server in
// the tray, so phones keep counting; Quit in the tray menu stops it.
func runWindow(page, profile string, hidden bool) {
	runtime.LockOSThread()
	w := webview2.NewWithOptions(webview2.WebViewOptions{DataPath: profile, AutoFocus: true,
		WindowOptions: webview2.WindowOptions{Title: title, Width: 1180, Height: 780, Center: true, IconId: 1}})
	show := func() {}
	quit := make(chan struct{})
	var once sync.Once
	stopServer := func() { once.Do(func() { close(quit); systray.Quit() }) }
	if w == nil {
		// Old PCs without the WebView2 part of Edge use the default browser.
		show = func() { exec.Command("rundll32", "url.dll,FileProtocolHandler", page).Start() }
	} else {
		h := uintptr(w.Window())
		var old uintptr
		closing := false
		cb := syscall.NewCallback(func(hw, msg, wp, lp uintptr) uintptr {
			if msg == 0x0024 { // WM_GETMINMAXINFO
				r, _, _ := callWndProc.Call(old, hw, msg, wp, lp)
				limitSize(hw, *(**minMaxInfo)(unsafe.Pointer(&lp)))
				return r
			}
			if msg == 0x0010 && !closing { // WM_CLOSE
				showWindow.Call(hw, 0)
				if !stays.Load() {
					go stopServer() // a helper has nothing to keep running
				}
				return 0
			}
			r, _, _ := callWndProc.Call(old, hw, msg, wp, lp)
			return r
		})
		old, _, _ = setWndProc.Call(h, ^uintptr(3), cb) // GWLP_WNDPROC = -4
		show = func() { bringUp(h) }
		darkTitle(h)
		smallIcon(h)
		go func() {
			<-quit
			w.Dispatch(func() { closing = true; w.Terminate() })
		}()
		// The support and update links open in the person's own browser. The page names one of these, never an address.
		links := map[string]string{
			"kofi":     "https://ko-fi.com/coffeetime_with_crescendo",
			"paypal":   "https://paypal.me/CrescendoCoffeeTime",
			"reddit":   "https://www.reddit.com/r/CrescendoTime/",
			"releases": "https://github.com/Crescendo-BLYAT/attendance-time/releases/latest",
		}
		w.Bind("openLink", func(name string) error {
			if u := links[name]; u != "" {
				return shell("open", u, "")
			}
			return nil
		})
		w.Navigate(page)
		restoreSize(h)
		if hidden {
			showWindow.Call(h, 0)
		} else {
			showWindow.Call(h, 3) // SW_MAXIMIZE
		}
	}
	go func() {
		runtime.LockOSThread()
		systray.Run(func() {
			systray.SetIcon(icon)
			systray.SetTooltip(title)
			systray.SetOnTapped(func() { show() })
			open := systray.AddMenuItem("Open", "")
			systray.AddSeparator()
			stop := systray.AddMenuItem("Quit", "A server stops syncing with its phones")
			go func() {
				for {
					select {
					case <-open.ClickedCh:
						show()
					case <-stop.ClickedCh:
						stopServer()
						return
					}
				}
			}()
		}, nil)
	}()
	onQuitRequest(stopServer)
	if w == nil {
		if !hidden {
			show()
		}
		<-quit
		return
	}
	w.Run()
}
