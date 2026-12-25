; Setup for Attendance Server on Windows, built with NSIS 3 from the server folder:
;   makensis -DVERSION=1.7.0 installer/setup.nsi
; It packs AttendanceServer-VERSION.exe and writes AttendanceTime-Setup-VERSION.exe next to it.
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
!include "nsDialogs.nsh"
!include "FileFunc.nsh"

!define NAME "Attendance Server"
; A PC set up as a client has this name in the Start menu and on its window.
!define CLIENT "Attendance Client"
; The same names as in sys_windows.go.
!define UNINSTALL_KEY "Software\Microsoft\Windows\CurrentVersion\Uninstall\AttendanceServer"
!define RUN_KEY "Software\Microsoft\Windows\CurrentVersion\Run"

Name "Attendance Time"
OutFile "..${S}AttendanceTime-Setup-${VERSION}.exe"
InstallDir "$LOCALAPPDATA\Programs\${NAME}"
RequestExecutionLevel user
ManifestDPIAware true
SetCompressor /SOLID lzma
BrandingText "Attendance Time ${VERSION}"

Var Role    ; "server", "client", or nothing in a silent first install
Var Fixed   ; 1 when this PC already is one of them and must stay so
Var AppName
Var ServerButton
Var ClientButton

VIProductVersion "${VERSION}.0"
VIAddVersionKey "ProductName" "Attendance Time"
VIAddVersionKey "FileDescription" "Attendance Time Setup"
VIAddVersionKey "FileVersion" "${VERSION}"
VIAddVersionKey "ProductVersion" "${VERSION}"
VIAddVersionKey "CompanyName" "Crescendo_BLYAT"
VIAddVersionKey "LegalCopyright" "Copyright ${U+00A9} 2026 Crescendo_BLYAT, GPL-3.0-or-later"

!define MUI_ICON "..${S}build${S}icon.ico"
!define MUI_UNICON "..${S}build${S}icon.ico"
!define MUI_FINISHPAGE_RUN "$INSTDIR\AttendanceServer.exe"
!define MUI_FINISHPAGE_RUN_TEXT "Open it now"
; The finish page's second tick box, on every setup, also an update.
!define MUI_FINISHPAGE_SHOWREADME ""
!define MUI_FINISHPAGE_SHOWREADME_TEXT "Add a desktop shortcut"
!define MUI_FINISHPAGE_SHOWREADME_FUNCTION DesktopShortcut

!define MUI_WELCOMEPAGE_TEXT "This installs Attendance Time ${VERSION} on this PC for your Windows account, or updates it.$\r$\n$\r$\nWhat this PC already keeps stays: everyone registered, their attendance and the paired phones."
!insertmacro MUI_PAGE_WELCOME
Page custom RolePage RoleLeave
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
    ${If} $0 = 0
      System::Call 'user32::FindWindowW(w "webview", w "${CLIENT}") p .r0'
    ${EndIf}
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

; The program itself looks at what this PC holds. It is unpacked once, here.
Function .onInit
  InitPluginsDir
  File "/oname=$PLUGINSDIR\app.exe" "..${S}AttendanceServer-${VERSION}.exe"
  StrCpy $Role ""
  StrCpy $Fixed 0
  ClearErrors
  FileOpen $0 "$LOCALAPPDATA\${NAME}\role.txt" r
  ${IfNot} ${Errors}
    FileRead $0 $Role
    FileClose $0
  ${EndIf}
  ${If} ${FileExists} "$LOCALAPPDATA\${NAME}\*.*"
    ClearErrors
    ExecWait '"$PLUGINSDIR\app.exe" -kept' $0
    ${If} ${Errors}
    ${OrIf} $0 = 10
      ; Also when it could not be asked: never turn a PC with a list into a client.
      ${If} ${FileExists} "$LOCALAPPDATA\${NAME}\attendance.db"
        StrCpy $Role "server"
        StrCpy $Fixed 1
      ${EndIf}
    ${ElseIf} $0 = 11
      StrCpy $Role "client"
      StrCpy $Fixed 1
    ${EndIf}
  ${EndIf}
FunctionEnd

Function DesktopShortcut
  CreateShortcut "$DESKTOP\$AppName.lnk" "$INSTDIR\AttendanceServer.exe"
FunctionEnd

Function RolePage
  ${If} $Fixed = 1
    Abort
  ${EndIf}
  !insertmacro MUI_HEADER_TEXT "What is this PC for?" "Choose one. It cannot be changed once this PC keeps people."
  nsDialogs::Create 1018
  Pop $0
  ${NSD_CreateRadioButton} 0 0 100% 14u "Server: this PC keeps the list"
  Pop $ServerButton
  ${NSD_CreateLabel} 12u 16u 95% 30u "Choose this for your first or only PC. Phones connect to it, and the list, photos and backups are kept here."
  Pop $0
  ${NSD_CreateRadioButton} 0 56u 100% 14u "Client: this PC helps with a server you already have"
  Pop $ClientButton
  ${NSD_CreateLabel} 12u 72u 95% 30u "Choose this only if another PC or a tablet is already the server. You type a code from it. Phones do not connect to this PC."
  Pop $0
  ${NSD_OnClick} $ServerButton RoleChosen
  ${NSD_OnClick} $ClientButton RoleChosen
  GetDlgItem $0 $HWNDPARENT 1
  SendMessage $0 ${WM_SETTEXT} 0 "STR:Install"
  ; Nothing is chosen ahead, so it is never passed by without reading.
  ${If} $Role == "server"
    ${NSD_Check} $ServerButton
  ${ElseIf} $Role == "client"
    ${NSD_Check} $ClientButton
  ${Else}
    EnableWindow $0 0
  ${EndIf}
  nsDialogs::Show
FunctionEnd

Function RoleChosen
  Pop $0
  GetDlgItem $0 $HWNDPARENT 1
  EnableWindow $0 1
FunctionEnd

Function RoleLeave
  ${NSD_GetState} $ClientButton $0
  ${If} $0 = ${BST_CHECKED}
    StrCpy $Role "client"
  ${Else}
    StrCpy $Role "server"
  ${EndIf}
FunctionEnd

Section "Install"
  Call StopServer
  SetOutPath "$INSTDIR"
  ; The same file name in every version, so the shortcut, "Start with Windows"
  ; and the firewall rule stay valid after an update.
  ClearErrors
  CopyFiles /SILENT "$PLUGINSDIR\app.exe" "$INSTDIR\AttendanceServer.exe"
  ${If} ${Errors}
    Abort "The program could not be copied."
  ${EndIf}
  WriteUninstaller "$INSTDIR\Uninstall.exe"
  StrCpy $AppName "${NAME}"
  ${If} $Role == "client"
    StrCpy $AppName "${CLIENT}"
  ${EndIf}
  ${If} $Role != ""
    CreateDirectory "$LOCALAPPDATA\${NAME}"
    FileOpen $0 "$LOCALAPPDATA\${NAME}\role.txt" w
    FileWrite $0 $Role
    FileClose $0
  ${EndIf}
  Delete "$SMPROGRAMS\${NAME}.lnk"
  Delete "$SMPROGRAMS\${CLIENT}.lnk"
  CreateShortcut "$SMPROGRAMS\$AppName.lnk" "$INSTDIR\AttendanceServer.exe"
  ; A desktop shortcut from before follows a changed name.
  ${If} ${FileExists} "$DESKTOP\${NAME}.lnk"
  ${OrIf} ${FileExists} "$DESKTOP\${CLIENT}.lnk"
    Delete "$DESKTOP\${NAME}.lnk"
    Delete "$DESKTOP\${CLIENT}.lnk"
    CreateShortcut "$DESKTOP\$AppName.lnk" "$INSTDIR\AttendanceServer.exe"
  ${EndIf}

  WriteRegStr HKCU "${UNINSTALL_KEY}" "DisplayName" "$AppName"
  WriteRegStr HKCU "${UNINSTALL_KEY}" "DisplayVersion" "${VERSION}"
  WriteRegStr HKCU "${UNINSTALL_KEY}" "DisplayIcon" "$INSTDIR\AttendanceServer.exe"
  WriteRegStr HKCU "${UNINSTALL_KEY}" "Publisher" "Crescendo_BLYAT"
  WriteRegStr HKCU "${UNINSTALL_KEY}" "InstallLocation" "$INSTDIR"
  WriteRegStr HKCU "${UNINSTALL_KEY}" "UninstallString" '"$INSTDIR\Uninstall.exe"'
  WriteRegStr HKCU "${UNINSTALL_KEY}" "QuietUninstallString" '"$INSTDIR\Uninstall.exe" /S'
  WriteRegDWORD HKCU "${UNINSTALL_KEY}" "NoModify" 1
  WriteRegDWORD HKCU "${UNINSTALL_KEY}" "NoRepair" 1
  ; In KB. The program is copied, not packed in this section, so it is measured.
  ${GetSize} "$INSTDIR" "/S=0K" $0 $1 $2
  WriteRegDWORD HKCU "${UNINSTALL_KEY}" "EstimatedSize" $0

  ; If it already starts with Windows from a downloaded file, start this copy instead.
  ClearErrors
  ReadRegStr $0 HKCU "${RUN_KEY}" "${NAME}"
  ${IfNot} ${Errors}
    ${If} $Role == "client"
      DeleteRegValue HKCU "${RUN_KEY}" "${NAME}" ; a client has nothing to run in the background
    ${Else}
      WriteRegStr HKCU "${RUN_KEY}" "${NAME}" '"$INSTDIR\AttendanceServer.exe" -hidden'
    ${EndIf}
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
  Delete "$SMPROGRAMS\${CLIENT}.lnk"
  Delete "$DESKTOP\${NAME}.lnk"
  Delete "$DESKTOP\${CLIENT}.lnk"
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
