; Setup for Attendance Server on Windows, built with NSIS 3 from the server folder:
;   makensis -DVERSION=1.5.0 installer/setup.nsi
; It packs AttendanceServer-VERSION.exe and writes AttendanceServer-Setup-VERSION.exe next to it.
; It installs for the signed-in user, so it needs no administrator. The data in
; %LOCALAPPDATA%\Attendance Server is not part of the installation.

Unicode true
!ifndef VERSION
  !error "Give the version: makensis -DVERSION=1.2.3 installer/setup.nsi"
!endif
!ifdef NSIS_WIN32_MAKENSIS
  !define S "\"
!else
  !define S "/"
!endif

!include "MUI2.nsh"

!define NAME "Attendance Server"
; The same names as in sys_windows.go.
!define UNINSTALL_KEY "Software\Microsoft\Windows\CurrentVersion\Uninstall\AttendanceServer"
!define RUN_KEY "Software\Microsoft\Windows\CurrentVersion\Run"

Name "${NAME}"
OutFile "..${S}AttendanceServer-Setup-${VERSION}.exe"
InstallDir "$LOCALAPPDATA\Programs\${NAME}"
RequestExecutionLevel user
ManifestDPIAware true
SetCompressor /SOLID lzma
BrandingText "Attendance Time ${VERSION}"

VIProductVersion "${VERSION}.0"
VIAddVersionKey "ProductName" "Attendance Time"
VIAddVersionKey "FileDescription" "${NAME} Setup"
VIAddVersionKey "FileVersion" "${VERSION}"
VIAddVersionKey "ProductVersion" "${VERSION}"
VIAddVersionKey "LegalCopyright" "Apache 2.0"

!define MUI_ICON "..${S}build${S}icon.ico"
!define MUI_UNICON "..${S}build${S}icon.ico"
!define MUI_FINISHPAGE_RUN "$INSTDIR\AttendanceServer.exe"
!define MUI_FINISHPAGE_RUN_TEXT "Open ${NAME}"

!define MUI_WELCOMEPAGE_TEXT "This installs ${NAME} ${VERSION} for your Windows account, or updates it.$\r$\n$\r$\nEveryone registered, their attendance and the paired phones are kept.$\r$\n$\r$\nClick Install to continue."
!insertmacro MUI_PAGE_WELCOME
!insertmacro MUI_PAGE_INSTFILES
!insertmacro MUI_PAGE_FINISH
!insertmacro MUI_UNPAGE_CONFIRM
!insertmacro MUI_UNPAGE_INSTFILES
!insertmacro MUI_LANGUAGE "English"

; The program holds this lock while it runs, whatever its file is called.
!macro IsRunning result
  System::Call 'kernel32::OpenMutexW(i 0x100000, i 0, w "Local\AttendanceServer") p .r0'
  StrCpy ${result} $0
  ${If} $0 <> 0
    System::Call 'kernel32::CloseHandle(p r0)'
  ${EndIf}
!macroend

; Waits up to ten seconds for the server to be gone.
!macro WaitForExit
  StrCpy $2 0
  ${Do}
    !insertmacro IsRunning $1
    ${If} $1 = 0
      ${ExitDo}
    ${EndIf}
    Sleep 250
    IntOp $2 $2 + 1
  ${LoopUntil} $2 >= 40
!macroend

; Closes a running server, also a copy that was started from a downloaded file.
!macro StopServer un
Function ${un}StopServer
  check:
  !insertmacro IsRunning $1
  ${If} $1 = 0
    Return
  ${EndIf}
  MessageBox MB_OKCANCEL|MB_ICONINFORMATION "${NAME} is running and will be closed. Phones cannot sync until it is opened again. Counts they make meanwhile are sent later." /SD IDOK IDOK close
  Abort
  close:
  ; Ask it to close. Versions up to 1.3.0 do not listen for this.
  System::Call 'kernel32::OpenEventW(i 2, i 0, w "Local\AttendanceServerQuit") p .r0'
  ${If} $0 <> 0
    System::Call 'kernel32::SetEvent(p r0)'
    System::Call 'kernel32::CloseHandle(p r0)'
    !insertmacro WaitForExit
  ${EndIf}
  !insertmacro IsRunning $1
  ${If} $1 <> 0
    ; End the program that owns the server window. The database is safe against this.
    System::Call 'user32::FindWindowW(w "webview", w "${NAME}") p .r0'
    ${If} $0 <> 0
      System::Call 'user32::GetWindowThreadProcessId(p r0, *i .r3) i'
      System::Call 'kernel32::OpenProcess(i 0x100001, i 0, i r3) p .r0'
      ${If} $0 <> 0
        System::Call 'kernel32::TerminateProcess(p r0, i 0)'
        System::Call 'kernel32::WaitForSingleObject(p r0, i 10000)'
        System::Call 'kernel32::CloseHandle(p r0)'
      ${EndIf}
    ${EndIf}
    !insertmacro WaitForExit
  ${EndIf}
  !insertmacro IsRunning $1
  ${If} $1 <> 0
    MessageBox MB_RETRYCANCEL|MB_ICONEXCLAMATION "${NAME} is still running. Right-click its icon near the clock, choose Quit, then press Retry." /SD IDCANCEL IDRETRY check
    Abort
  ${EndIf}
FunctionEnd
!macroend
!insertmacro StopServer ""
!insertmacro StopServer "un."

Section "Install"
  Call StopServer
  SetOutPath "$INSTDIR"
  ; The same file name in every version, so the shortcut, "Start with Windows"
  ; and the firewall rule stay valid after an update.
  File "/oname=AttendanceServer.exe" "..${S}AttendanceServer-${VERSION}.exe"
  WriteUninstaller "$INSTDIR\Uninstall.exe"
  CreateShortcut "$SMPROGRAMS\${NAME}.lnk" "$INSTDIR\AttendanceServer.exe"

  WriteRegStr HKCU "${UNINSTALL_KEY}" "DisplayName" "${NAME}"
  WriteRegStr HKCU "${UNINSTALL_KEY}" "DisplayVersion" "${VERSION}"
  WriteRegStr HKCU "${UNINSTALL_KEY}" "DisplayIcon" "$INSTDIR\AttendanceServer.exe"
  WriteRegStr HKCU "${UNINSTALL_KEY}" "Publisher" "Attendance Time"
  WriteRegStr HKCU "${UNINSTALL_KEY}" "InstallLocation" "$INSTDIR"
  WriteRegStr HKCU "${UNINSTALL_KEY}" "UninstallString" '"$INSTDIR\Uninstall.exe"'
  WriteRegStr HKCU "${UNINSTALL_KEY}" "QuietUninstallString" '"$INSTDIR\Uninstall.exe" /S'
  WriteRegDWORD HKCU "${UNINSTALL_KEY}" "NoModify" 1
  WriteRegDWORD HKCU "${UNINSTALL_KEY}" "NoRepair" 1
  SectionGetSize 0 $0
  WriteRegDWORD HKCU "${UNINSTALL_KEY}" "EstimatedSize" $0

  ; If it already starts with Windows from a downloaded file, start this copy instead.
  ClearErrors
  ReadRegStr $0 HKCU "${RUN_KEY}" "${NAME}"
  ${IfNot} ${Errors}
    WriteRegStr HKCU "${RUN_KEY}" "${NAME}" '"$INSTDIR\AttendanceServer.exe" -hidden'
  ${EndIf}
SectionEnd

Section "Uninstall"
  Call un.StopServer
  ; "Start with Windows" is removed only if it starts this copy.
  ReadRegStr $0 HKCU "${RUN_KEY}" "${NAME}"
  ${If} $0 == '"$INSTDIR\AttendanceServer.exe" -hidden'
    DeleteRegValue HKCU "${RUN_KEY}" "${NAME}"
  ${EndIf}
  Delete "$SMPROGRAMS\${NAME}.lnk"
  Delete "$INSTDIR\AttendanceServer.exe"
  Delete "$INSTDIR\Uninstall.exe"
  RMDir "$INSTDIR"
  DeleteRegKey HKCU "${UNINSTALL_KEY}"

  ; Only a person removes data: the answer is No unless they choose Yes, and a
  ; silent uninstall keeps it.
  ${If} ${FileExists} "$LOCALAPPDATA\${NAME}\*.*"
    MessageBox MB_YESNO|MB_ICONEXCLAMATION|MB_DEFBUTTON2 "Also delete the attendance data?$\r$\n$\r$\nThis erases everyone, their attendance, the paired phones, the recovery code and the backups on this PC. It cannot be undone.$\r$\n$\r$\nChoose No to keep it for a later installation." /SD IDNO IDNO keep
    RMDir /r "$LOCALAPPDATA\${NAME}"
    keep:
  ${EndIf}
SectionEnd
