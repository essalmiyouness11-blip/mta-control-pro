; MTA Control Center - NSIS Installer Script
; Builds a Windows .exe installer from Linux

!include "MUI2.nsh"
!include "FileFunc.nsh"

; --- Application metadata ---
!define APP_NAME "MTA Control Center"
!define APP_VERSION "1.1.0"
!define APP_PUBLISHER "Agency"
!define APP_EXE "MTA-Control-Center.bat"
!define APP_ICON "app-icon.ico"
!define INSTALL_DIR "$PROGRAMFILES\${APP_NAME}"

; --- Installer settings ---
Name "${APP_NAME} ${APP_VERSION}"
OutFile "..\..\target\installer\MTA-Control-Center-${APP_VERSION}-setup.exe"
InstallDir "${INSTALL_DIR}"
InstallDirRegKey HKLM "Software\${APP_NAME}" "InstallDir"
RequestExecutionLevel admin
SetCompressor /SOLID lzma
SetCompressorDictSize 64

; --- Icon ---
!define MUI_ICON "${APP_ICON}"
!define MUI_UNICON "${APP_ICON}"

; --- UI pages ---
!define MUI_ABORTWARNING
!define MUI_WELCOMEPAGE_TITLE "Welcome to ${APP_NAME} Setup"
!define MUI_WELCOMEPAGE_TEXT "This wizard will install ${APP_NAME} ${APP_VERSION} on your computer.$\r$\n$\r$\nA bundled Java runtime is included - no separate Java installation required.$\r$\n$\r$\nClick Next to continue."

!insertmacro MUI_PAGE_WELCOME
!insertmacro MUI_PAGE_DIRECTORY
!insertmacro MUI_PAGE_INSTFILES
!insertmacro MUI_PAGE_FINISH

; Uninstaller pages
!insertmacro MUI_UNPAGE_CONFIRM
!insertmacro MUI_UNPAGE_INSTFILES

; Language
!insertmacro MUI_LANGUAGE "English"

; --- Install section ---
Section "Install"
    SetOutPath "$INSTDIR"

    ; Copy application JAR
    File "..\..\target\mta-control-center-1.1.0-shaded.jar"

    ; Copy icon
    File "${APP_ICON}"

    ; Copy bundled JRE
    SetOutPath "$INSTDIR\jre"
    File /r "..\..\target\win-jre\jre\*.*"

    ; Create launcher batch file
    SetOutPath "$INSTDIR"
    FileOpen $0 "$INSTDIR\${APP_EXE}" w
    FileWrite $0 '@echo off$\r$\n'
    FileWrite $0 'start "" "$INSTDIR\jre\bin\javaw.exe" --add-opens=javafx.graphics/javafx.scene=ALL-UNNAMED -Xms64m -Xmx512m -XX:+UseG1GC -XX:MaxGCPauseMillis=100 -XX:+UseStringDeduplication -XX:MaxMetaspaceSize=128m -jar "$INSTDIR\mta-control-center-1.1.0-shaded.jar"$\r$\n'
    FileClose $0

    ; Create VBS launcher (hides console window)
    FileOpen $0 "$INSTDIR\MTA-Control-Center.vbs" w
    FileWrite $0 'Set WshShell = CreateObject("WScript.Shell")$\r$\n'
    FileWrite $0 'WshShell.Run """$INSTDIR\jre\bin\javaw.exe"" --add-opens=javafx.graphics/javafx.scene=ALL-UNNAMED -Xms64m -Xmx512m -XX:+UseG1GC -XX:MaxGCPauseMillis=100 -XX:+UseStringDeduplication -XX:MaxMetaspaceSize=128m -jar ""$INSTDIR\mta-control-center-1.1.0-shaded.jar""", 0, False$\r$\n'
    FileClose $0

    ; Create Start Menu shortcuts
    CreateDirectory "$SMPROGRAMS\${APP_NAME}"
    CreateShortcut "$SMPROGRAMS\${APP_NAME}\${APP_NAME}.lnk" "$INSTDIR\jre\bin\javaw.exe" \
        '--add-opens=javafx.graphics/javafx.scene=ALL-UNNAMED -Xms64m -Xmx512m -XX:+UseG1GC -XX:MaxGCPauseMillis=100 -XX:+UseStringDeduplication -XX:MaxMetaspaceSize=128m -jar "$INSTDIR\mta-control-center-1.1.0-shaded.jar"' \
        "$INSTDIR\${APP_ICON}" 0
    CreateShortcut "$SMPROGRAMS\${APP_NAME}\Uninstall.lnk" "$INSTDIR\Uninstall.exe"

    ; Create Desktop shortcut
    CreateShortcut "$DESKTOP\${APP_NAME}.lnk" "$INSTDIR\jre\bin\javaw.exe" \
        '--add-opens=javafx.graphics/javafx.scene=ALL-UNNAMED -Xms64m -Xmx512m -XX:+UseG1GC -XX:MaxGCPauseMillis=100 -XX:+UseStringDeduplication -XX:MaxMetaspaceSize=128m -jar "$INSTDIR\mta-control-center-1.1.0-shaded.jar"' \
        "$INSTDIR\${APP_ICON}" 0

    ; Write uninstaller
    WriteUninstaller "$INSTDIR\Uninstall.exe"

    ; Write registry keys for Add/Remove Programs
    WriteRegStr HKLM "Software\Microsoft\Windows\CurrentVersion\Uninstall\${APP_NAME}" "DisplayName" "${APP_NAME}"
    WriteRegStr HKLM "Software\Microsoft\Windows\CurrentVersion\Uninstall\${APP_NAME}" "DisplayVersion" "${APP_VERSION}"
    WriteRegStr HKLM "Software\Microsoft\Windows\CurrentVersion\Uninstall\${APP_NAME}" "Publisher" "${APP_PUBLISHER}"
    WriteRegStr HKLM "Software\Microsoft\Windows\CurrentVersion\Uninstall\${APP_NAME}" "UninstallString" "$INSTDIR\Uninstall.exe"
    WriteRegStr HKLM "Software\Microsoft\Windows\CurrentVersion\Uninstall\${APP_NAME}" "DisplayIcon" "$INSTDIR\${APP_ICON}"
    WriteRegStr HKLM "Software\Microsoft\Windows\CurrentVersion\Uninstall\${APP_NAME}" "InstallLocation" "$INSTDIR"

    ; Calculate installed size
    ${GetSize} "$INSTDIR" "/S=0K" $0 $1 $2
    IntFmt $0 "0x%08X" $0
    WriteRegDWORD HKLM "Software\Microsoft\Windows\CurrentVersion\Uninstall\${APP_NAME}" "EstimatedSize" $0

    WriteRegStr HKLM "Software\${APP_NAME}" "InstallDir" "$INSTDIR"
SectionEnd

; --- Uninstall section ---
Section "Uninstall"
    ; Remove files
    RMDir /r "$INSTDIR\jre"
    Delete "$INSTDIR\mta-control-center-1.1.0-shaded.jar"
    Delete "$INSTDIR\${APP_EXE}"
    Delete "$INSTDIR\MTA-Control-Center.vbs"
    Delete "$INSTDIR\${APP_ICON}"
    Delete "$INSTDIR\Uninstall.exe"
    RMDir "$INSTDIR"

    ; Remove shortcuts
    Delete "$DESKTOP\${APP_NAME}.lnk"
    RMDir /r "$SMPROGRAMS\${APP_NAME}"

    ; Remove registry keys
    DeleteRegKey HKLM "Software\Microsoft\Windows\CurrentVersion\Uninstall\${APP_NAME}"
    DeleteRegKey HKLM "Software\${APP_NAME}"
SectionEnd
