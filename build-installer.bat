@echo off
REM ===============================================================================
REM MTA Control Center - Installer Build Script for Windows
REM Creates native installers (MSI/EXE) for Windows
REM ===============================================================================

setlocal enabledelayedexpansion

REM Colors (Windows 10+ supports ANSI)
set "GREEN=[32m"
set "YELLOW=[33m"
set "BLUE=[34m"
set "RED=[31m"
set "NC=[0m"

REM App info
set APP_NAME=MTA Control Center
set APP_VERSION=2.1.2

echo %BLUE%+===============================================================+%NC%
echo %BLUE%^|          MTA Control Center - Installer Builder              ^|%NC%
echo %BLUE%^|                    Version: %APP_VERSION%                        ^|%NC%
echo %BLUE%+===============================================================+%NC%
echo.

REM Check Java
echo %YELLOW%Checking Java installation...%NC%
java -version >nul 2>&1
if errorlevel 1 (
    echo %RED%Error: Java is not installed. Please install JDK 21 or later.%NC%
    exit /b 1
)
echo %GREEN%[OK] Java detected%NC%

REM Check Maven
echo %YELLOW%Checking Maven installation...%NC%
mvn -version >nul 2>&1
if errorlevel 1 (
    echo %RED%Error: Maven is not installed.%NC%
    exit /b 1
)
echo %GREEN%[OK] Maven detected%NC%

REM Check jpackage
echo %YELLOW%Checking jpackage availability...%NC%
jpackage --version >nul 2>&1
if errorlevel 1 (
    echo %RED%Error: jpackage not found. Please ensure JDK 21+ is properly installed.%NC%
    exit /b 1
)
echo %GREEN%[OK] jpackage detected%NC%

REM Create icons directory if not exists
if not exist "src\main\resources\icons" mkdir "src\main\resources\icons"

REM Build JAR
echo.
echo %BLUE%===============================================================%NC%
echo %BLUE%Building application JAR...%NC%
echo %BLUE%===============================================================%NC%

call mvn clean package -DskipTests
if errorlevel 1 (
    echo %RED%Error: Maven build failed!%NC%
    exit /b 1
)

if not exist "target\mta-control-center-%APP_VERSION%-shaded.jar" (
    echo %RED%Error: JAR file not found!%NC%
    exit /b 1
)
echo %GREEN%[OK] JAR built successfully%NC%

REM Create staging directory with just the JAR
if not exist "target\staging" mkdir "target\staging"
copy "target\mta-control-center-%APP_VERSION%-shaded.jar" "target\staging\"
echo %GREEN%[OK] Staged JAR for packaging%NC%

REM Parse arguments
set BUILD_MSI=0
set BUILD_EXE=0
set BUILD_ALL=0
set JAR_ONLY=0

if "%1"=="" set BUILD_ALL=1
if "%1"=="--all" set BUILD_ALL=1
if "%1"=="--msi" set BUILD_MSI=1
if "%1"=="--exe" set BUILD_EXE=1
if "%1"=="--jar-only" set JAR_ONLY=1
if "%1"=="--help" goto :show_help

if %JAR_ONLY%==1 (
    echo.
    echo %GREEN%+===============================================================+%NC%
    echo %GREEN%^|                    Build Complete!                            ^|%NC%
    echo %GREEN%+===============================================================+%NC%
    echo.
    echo JAR file: target\mta-control-center-%APP_VERSION%-shaded.jar
    echo.
    echo Run with: java -jar target\mta-control-center-%APP_VERSION%-shaded.jar
    exit /b 0
)

REM Build MSI
if %BUILD_ALL%==1 set BUILD_MSI=1
if %BUILD_MSI%==1 (
    echo.
    echo %BLUE%===============================================================%NC%
    echo %BLUE%Building Windows MSI package...%NC%
    echo %BLUE%===============================================================%NC%

    jpackage ^
        --name "MTA Control Center" ^
        --app-version "%APP_VERSION%" ^
        --vendor "Agency" ^
        --description "Enterprise Control Panel for Email Infrastructure Management" ^
        --copyright "Copyright 2024 Agency" ^
        --main-class "com.agency.mtacontrol.Launcher" ^
        --main-jar "mta-control-center-%APP_VERSION%-shaded.jar" ^
        --input target\staging ^
        --dest target\installer ^
        --type msi ^
        --win-dir-chooser ^
        --win-menu ^
        --win-shortcut ^
        --win-menu-group "MTA Control Center" ^
        --java-options "-Xms64m" ^
        --java-options "-Xmx512m" ^
        --java-options "-XX:+UseG1GC" ^
        --java-options "-XX:MaxGCPauseMillis=100" ^
        --java-options "-XX:+UseStringDeduplication" ^
        --java-options "-XX:MaxMetaspaceSize=128m" ^
        --java-options "--add-opens=javafx.graphics/javafx.scene=ALL-UNNAMED"

    if errorlevel 1 (
        echo %YELLOW%Warning: MSI build failed. WiX Toolset may not be installed.%NC%
    ) else (
        echo %GREEN%[OK] Windows MSI package created in target\installer\%NC%
    )
)

REM Build EXE
if %BUILD_ALL%==1 set BUILD_EXE=1
if %BUILD_EXE%==1 (
    echo.
    echo %BLUE%===============================================================%NC%
    echo %BLUE%Building Windows EXE package...%NC%
    echo %BLUE%===============================================================%NC%

    jpackage ^
        --name "MTA Control Center" ^
        --app-version "%APP_VERSION%" ^
        --vendor "Agency" ^
        --description "Enterprise Control Panel for Email Infrastructure Management" ^
        --copyright "Copyright 2024 Agency" ^
        --main-class "com.agency.mtacontrol.Launcher" ^
        --main-jar "mta-control-center-%APP_VERSION%-shaded.jar" ^
        --input target\staging ^
        --dest target\installer ^
        --type exe ^
        --win-dir-chooser ^
        --win-menu ^
        --win-shortcut ^
        --win-menu-group "MTA Control Center" ^
        --java-options "-Xms64m" ^
        --java-options "-Xmx512m" ^
        --java-options "-XX:+UseG1GC" ^
        --java-options "-XX:MaxGCPauseMillis=100" ^
        --java-options "-XX:+UseStringDeduplication" ^
        --java-options "-XX:MaxMetaspaceSize=128m" ^
        --java-options "--add-opens=javafx.graphics/javafx.scene=ALL-UNNAMED"

    if errorlevel 1 (
        echo %YELLOW%Warning: EXE build failed. Inno Setup may not be installed.%NC%
    ) else (
        echo %GREEN%[OK] Windows EXE package created in target\installer\%NC%
    )
)

REM Optional self-signing step. Skipped silently if the team PFX is absent
REM (the build still produces an unsigned installer). To enable signing on
REM this machine, run installer\windows\sign\1-create-cert.ps1 once.
if exist "installer\windows\sign\mta-codesign.pfx" (
    echo.
    echo %BLUE%===============================================================%NC%
    echo %BLUE%Signing installer artifacts with team certificate...%NC%
    echo %BLUE%===============================================================%NC%
    for %%F in (target\installer\*.msi target\installer\*.exe) do (
        echo Signing %%F
        powershell -NoProfile -ExecutionPolicy Bypass -File ^
            "installer\windows\sign\2-sign-installer.ps1" ^
            -InstallerPath "%%F"
        if errorlevel 1 (
            echo %YELLOW%Warning: signing failed for %%F%NC%
        ) else (
            echo %GREEN%[OK] Signed %%F%NC%
        )
    )
) else (
    echo.
    echo %YELLOW%Skipping signing step ^(installer\windows\sign\mta-codesign.pfx not found^).%NC%
    echo %YELLOW%See installer\windows\sign\README.md to enable team signing.%NC%
)

REM Summary
echo.
echo %GREEN%+===============================================================+%NC%
echo %GREEN%^|                    Build Complete!                            ^|%NC%
echo %GREEN%+===============================================================+%NC%
echo.
echo Built artifacts are in: target\installer\
echo.
if exist "target\installer" dir /b target\installer
echo.
goto :eof

:show_help
echo Usage: %0 [options]
echo.
echo Options:
echo   --all           Build all available packages (MSI + EXE)
echo   --msi           Build Windows MSI package
echo   --exe           Build Windows EXE package
echo   --jar-only      Build only the shaded JAR
echo   --help          Show this help message
echo.
echo Examples:
echo   %0 --all        Build all packages
echo   %0 --msi        Build only MSI package
echo.
echo Note: Building MSI requires WiX Toolset
echo       Building EXE requires Inno Setup
goto :eof
