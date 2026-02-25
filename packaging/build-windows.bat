@echo off
REM MTA Control Center - Windows Build Script
REM Creates MSI and EXE installers

setlocal enabledelayedexpansion

set SCRIPT_DIR=%~dp0
set PROJECT_DIR=%SCRIPT_DIR%..
set BUILD_DIR=%PROJECT_DIR%\target
set DIST_DIR=%PROJECT_DIR%\dist
set APP_NAME=MTA Control Center
set APP_VERSION=1.0.0
set MAIN_JAR=mta-control-center-%APP_VERSION%-shaded.jar
set ICON_PATH=%SCRIPT_DIR%icons\mta-control-center.ico

echo.
echo ======================================================
echo       MTA Control Center - Windows Build Script
echo ======================================================
echo.

REM Check Java
echo Checking Java installation...
java -version >nul 2>&1
if errorlevel 1 (
    echo ERROR: Java is not installed or not in PATH
    echo Please install JDK 21 or later
    exit /b 1
)

for /f "tokens=3" %%g in ('java -version 2^>^&1 ^| findstr /i "version"') do (
    set JAVA_VER=%%g
)
set JAVA_VER=%JAVA_VER:"=%
for /f "tokens=1 delims=." %%a in ("%JAVA_VER%") do set JAVA_MAJOR=%%a
echo Java %JAVA_MAJOR% found

REM Check jpackage
jpackage --version >nul 2>&1
if errorlevel 1 (
    echo ERROR: jpackage not found. Make sure JDK 21+ is properly installed.
    exit /b 1
)
echo jpackage found

REM Build application
echo.
echo Building application...
cd /d "%PROJECT_DIR%"
call mvn clean package -DskipTests -q
if errorlevel 1 (
    echo ERROR: Maven build failed
    exit /b 1
)

if not exist "%BUILD_DIR%\%MAIN_JAR%" (
    echo ERROR: Build artifact not found: %MAIN_JAR%
    exit /b 1
)
echo Application built successfully

REM Prepare dist directory
echo.
echo Preparing distribution directory...
if exist "%DIST_DIR%" rmdir /s /q "%DIST_DIR%"
mkdir "%DIST_DIR%"

REM Build MSI installer
echo.
echo ======================================================
echo Building MSI Installer...
echo ======================================================

set JPACKAGE_ARGS=--type msi
set JPACKAGE_ARGS=%JPACKAGE_ARGS% --input "%BUILD_DIR%"
set JPACKAGE_ARGS=%JPACKAGE_ARGS% --dest "%DIST_DIR%"
set JPACKAGE_ARGS=%JPACKAGE_ARGS% --name "MTA Control Center"
set JPACKAGE_ARGS=%JPACKAGE_ARGS% --app-version %APP_VERSION%
set JPACKAGE_ARGS=%JPACKAGE_ARGS% --vendor "Agency"
set JPACKAGE_ARGS=%JPACKAGE_ARGS% --description "Enterprise Control Panel for Email Infrastructure Management"
set JPACKAGE_ARGS=%JPACKAGE_ARGS% --copyright "Copyright 2024 Agency"
set JPACKAGE_ARGS=%JPACKAGE_ARGS% --main-jar %MAIN_JAR%
set JPACKAGE_ARGS=%JPACKAGE_ARGS% --main-class com.agency.mtacontrol.Launcher
set JPACKAGE_ARGS=%JPACKAGE_ARGS% --java-options "--add-opens=javafx.graphics/javafx.scene=ALL-UNNAMED"
set JPACKAGE_ARGS=%JPACKAGE_ARGS% --java-options "-Xms64m"
set JPACKAGE_ARGS=%JPACKAGE_ARGS% --java-options "-Xmx512m"
set JPACKAGE_ARGS=%JPACKAGE_ARGS% --java-options "-XX:+UseG1GC"
set JPACKAGE_ARGS=%JPACKAGE_ARGS% --java-options "-XX:MaxGCPauseMillis=100"
set JPACKAGE_ARGS=%JPACKAGE_ARGS% --java-options "-XX:+UseStringDeduplication"
set JPACKAGE_ARGS=%JPACKAGE_ARGS% --java-options "-XX:MaxMetaspaceSize=128m"
set JPACKAGE_ARGS=%JPACKAGE_ARGS% --win-dir-chooser
set JPACKAGE_ARGS=%JPACKAGE_ARGS% --win-menu
set JPACKAGE_ARGS=%JPACKAGE_ARGS% --win-menu-group "MTA Control Center"
set JPACKAGE_ARGS=%JPACKAGE_ARGS% --win-shortcut
set JPACKAGE_ARGS=%JPACKAGE_ARGS% --win-shortcut-prompt

if exist "%ICON_PATH%" (
    set JPACKAGE_ARGS=%JPACKAGE_ARGS% --icon "%ICON_PATH%"
)

jpackage %JPACKAGE_ARGS%
if errorlevel 1 (
    echo WARNING: MSI build failed
) else (
    echo MSI installer created successfully
)

REM Build EXE installer
echo.
echo ======================================================
echo Building EXE Installer...
echo ======================================================

set JPACKAGE_ARGS=--type exe
set JPACKAGE_ARGS=%JPACKAGE_ARGS% --input "%BUILD_DIR%"
set JPACKAGE_ARGS=%JPACKAGE_ARGS% --dest "%DIST_DIR%"
set JPACKAGE_ARGS=%JPACKAGE_ARGS% --name "MTA Control Center"
set JPACKAGE_ARGS=%JPACKAGE_ARGS% --app-version %APP_VERSION%
set JPACKAGE_ARGS=%JPACKAGE_ARGS% --vendor "Agency"
set JPACKAGE_ARGS=%JPACKAGE_ARGS% --description "Enterprise Control Panel for Email Infrastructure Management"
set JPACKAGE_ARGS=%JPACKAGE_ARGS% --copyright "Copyright 2024 Agency"
set JPACKAGE_ARGS=%JPACKAGE_ARGS% --main-jar %MAIN_JAR%
set JPACKAGE_ARGS=%JPACKAGE_ARGS% --main-class com.agency.mtacontrol.Launcher
set JPACKAGE_ARGS=%JPACKAGE_ARGS% --java-options "--add-opens=javafx.graphics/javafx.scene=ALL-UNNAMED"
set JPACKAGE_ARGS=%JPACKAGE_ARGS% --java-options "-Xms64m"
set JPACKAGE_ARGS=%JPACKAGE_ARGS% --java-options "-Xmx512m"
set JPACKAGE_ARGS=%JPACKAGE_ARGS% --java-options "-XX:+UseG1GC"
set JPACKAGE_ARGS=%JPACKAGE_ARGS% --java-options "-XX:MaxGCPauseMillis=100"
set JPACKAGE_ARGS=%JPACKAGE_ARGS% --java-options "-XX:+UseStringDeduplication"
set JPACKAGE_ARGS=%JPACKAGE_ARGS% --java-options "-XX:MaxMetaspaceSize=128m"
set JPACKAGE_ARGS=%JPACKAGE_ARGS% --win-dir-chooser
set JPACKAGE_ARGS=%JPACKAGE_ARGS% --win-menu
set JPACKAGE_ARGS=%JPACKAGE_ARGS% --win-menu-group "MTA Control Center"
set JPACKAGE_ARGS=%JPACKAGE_ARGS% --win-shortcut
set JPACKAGE_ARGS=%JPACKAGE_ARGS% --win-shortcut-prompt

if exist "%ICON_PATH%" (
    set JPACKAGE_ARGS=%JPACKAGE_ARGS% --icon "%ICON_PATH%"
)

jpackage %JPACKAGE_ARGS%
if errorlevel 1 (
    echo WARNING: EXE build failed
) else (
    echo EXE installer created successfully
)

REM Build portable app
echo.
echo ======================================================
echo Building Portable App...
echo ======================================================

set JPACKAGE_ARGS=--type app-image
set JPACKAGE_ARGS=%JPACKAGE_ARGS% --input "%BUILD_DIR%"
set JPACKAGE_ARGS=%JPACKAGE_ARGS% --dest "%DIST_DIR%"
set JPACKAGE_ARGS=%JPACKAGE_ARGS% --name "MTA-Control-Center"
set JPACKAGE_ARGS=%JPACKAGE_ARGS% --app-version %APP_VERSION%
set JPACKAGE_ARGS=%JPACKAGE_ARGS% --vendor "Agency"
set JPACKAGE_ARGS=%JPACKAGE_ARGS% --main-jar %MAIN_JAR%
set JPACKAGE_ARGS=%JPACKAGE_ARGS% --main-class com.agency.mtacontrol.Launcher
set JPACKAGE_ARGS=%JPACKAGE_ARGS% --java-options "--add-opens=javafx.graphics/javafx.scene=ALL-UNNAMED"
set JPACKAGE_ARGS=%JPACKAGE_ARGS% --java-options "-Xms64m"
set JPACKAGE_ARGS=%JPACKAGE_ARGS% --java-options "-Xmx512m"
set JPACKAGE_ARGS=%JPACKAGE_ARGS% --java-options "-XX:+UseG1GC"
set JPACKAGE_ARGS=%JPACKAGE_ARGS% --java-options "-XX:MaxGCPauseMillis=100"
set JPACKAGE_ARGS=%JPACKAGE_ARGS% --java-options "-XX:+UseStringDeduplication"
set JPACKAGE_ARGS=%JPACKAGE_ARGS% --java-options "-XX:MaxMetaspaceSize=128m"

if exist "%ICON_PATH%" (
    set JPACKAGE_ARGS=%JPACKAGE_ARGS% --icon "%ICON_PATH%"
)

jpackage %JPACKAGE_ARGS%
if errorlevel 1 (
    echo WARNING: Portable app build failed
) else (
    echo Portable app created successfully
)

echo.
echo ======================================================
echo Build Complete!
echo ======================================================
echo.
echo Packages created in: %DIST_DIR%
echo.
dir "%DIST_DIR%"
echo.

pause
