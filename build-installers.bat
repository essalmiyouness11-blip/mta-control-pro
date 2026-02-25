@echo off
REM MTA Control Center - Build Installers Script for Windows
REM Creates native Windows installers (.msi and .exe)
REM
REM Usage:
REM   build-installers.bat [msi|exe|all]
REM

setlocal enabledelayedexpansion

set VERSION=1.1.0
set APP_NAME=MTA Control Center

echo.
echo ================================================
echo   %APP_NAME% v%VERSION% - Windows Installer Builder
echo ================================================
echo.

REM Check Java
echo Checking requirements...
java -version >nul 2>&1
if errorlevel 1 (
    echo ERROR: Java not found. Please install JDK 21 or later.
    exit /b 1
)
echo [OK] Java found

REM Check Maven
mvn -version >nul 2>&1
if errorlevel 1 (
    echo ERROR: Maven not found. Please install Maven 3.6+.
    exit /b 1
)
echo [OK] Maven found

REM Build shaded JAR
echo.
echo ================================================
echo   Building Shaded JAR
echo ================================================
echo.

call mvn clean package -DskipTests -q
if errorlevel 1 (
    echo ERROR: Failed to build JAR
    exit /b 1
)
echo [OK] Shaded JAR created

REM Determine what to build
set TARGET=%1
if "%TARGET%"=="" set TARGET=all

if "%TARGET%"=="msi" goto build_msi
if "%TARGET%"=="exe" goto build_exe
if "%TARGET%"=="all" goto build_all
goto usage

:build_msi
echo.
echo ================================================
echo   Building MSI Installer
echo ================================================
echo.
call mvn jpackage:jpackage -Pwindows-msi
if errorlevel 1 (
    echo ERROR: Failed to build MSI
    exit /b 1
)
echo [OK] MSI installer created
goto summary

:build_exe
echo.
echo ================================================
echo   Building EXE Installer
echo ================================================
echo.
call mvn jpackage:jpackage -Pwindows-exe
if errorlevel 1 (
    echo ERROR: Failed to build EXE
    exit /b 1
)
echo [OK] EXE installer created
goto summary

:build_all
echo.
echo ================================================
echo   Building All Windows Installers
echo ================================================
echo.
call mvn jpackage:jpackage -Pwindows-msi
call mvn jpackage:jpackage -Pwindows-exe
goto summary

:summary
echo.
echo ================================================
echo   Build Summary
echo ================================================
echo.
echo Installers created in: target\installer\
echo.
dir /b target\installer\*.msi 2>nul
dir /b target\installer\*.exe 2>nul
echo.
echo Build completed successfully!
echo.
echo To install: Double-click the .msi or .exe file
goto end

:usage
echo Usage: build-installers.bat [msi^|exe^|all]
exit /b 1

:end
endlocal
