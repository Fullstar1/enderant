@echo off
setlocal EnableExtensions EnableDelayedExpansion
title Langton's Enderman - automatic builder
cd /d "%~dp0"

rem =====================================================================
rem  LANGTON'S ENDERMAN  -  zero-setup Windows builder
rem
rem  What it does:
rem    1. finds Java 21 EXACTLY (or downloads Eclipse Temurin 21 into .build\jdk)
rem       NOTE: Gradle 8.10.2 cannot run on Java 24/25 ("Unsupported class file
rem       major version 69") and NeoForge 1.21.1 targets Java 21 - so a newer
rem       system JDK is deliberately IGNORED in favour of a bundled 21.
rem    2. bootstraps Gradle 8.10.2 and generates the Gradle wrapper once
rem    3. lets Gradle download NeoForge 21.1.113 and every needed library
rem    4. copies the finished mod jar into .\dist
rem
rem  Requirements: Windows 10/11, internet, ~2 GB free disk space.
rem  Just double-click this file. Nothing has to be installed globally.
rem =====================================================================

set "GRADLE_VERSION=8.10.2"
set "GRADLE_URL=https://services.gradle.org/distributions/gradle-%GRADLE_VERSION%-bin.zip"
set "JDK_URL=https://api.adoptium.net/v3/binary/latest/21/ga/windows/x64/jdk/hotspot/normal/eclipse"
set "BUILD_DIR=.build"
set "DIST_DIR=dist"
set "PS=powershell -NoProfile -ExecutionPolicy Bypass -Command"

echo.
echo  ================================================================
echo    LANGTON'S ENDERMAN  -  NeoForge 1.21.1 auto builder
echo  ================================================================
echo.

where powershell >nul 2>nul
if errorlevel 1 goto :no_powershell

if not exist "%BUILD_DIR%" mkdir "%BUILD_DIR%"
if not exist "%DIST_DIR%" mkdir "%DIST_DIR%"

rem ---------------------------------------------------------------------
rem  1 / 3   Java 21 (exact version required - see note at the top)
rem ---------------------------------------------------------------------
echo [1/3] Java 21 .............................................
set "JAVA_EXE="
set "CANDIDATE="
set "TRIED_PATH=0"

rem Candidate order: bundled JDK (previous run) -^> JAVA_HOME -^> PATH.
rem Only a Java whose major version is EXACTLY 21 is accepted. Java 22+
rem (e.g. 25) crashes Gradle 8.10.2 with "Unsupported class file major
rem version 69", so it is ignored and the bundled Temurin 21 is used.
if exist "%BUILD_DIR%\jdk" for /f "delims=" %%F in ('dir /b /s "%BUILD_DIR%\jdk\java.exe" 2^>nul') do if not defined CANDIDATE set "CANDIDATE=%%F"
if defined CANDIDATE goto :check_candidate
if defined JAVA_HOME if exist "%JAVA_HOME%\bin\java.exe" set "CANDIDATE=%JAVA_HOME%\bin\java.exe"
if defined CANDIDATE goto :check_candidate
for %%J in (java.exe) do if not "%%~$PATH:J"=="" set "CANDIDATE=%%~$PATH:J"
if defined CANDIDATE goto :check_candidate
goto :download_jdk

:check_candidate
echo openjdk version "0" > "%BUILD_DIR%\java-version.txt"
if defined CANDIDATE "%CANDIDATE%" -version > "%BUILD_DIR%\java-version.txt" 2>&1
if exist "%BUILD_DIR%\java-major.txt" del /q "%BUILD_DIR%\java-major.txt"
%PS% "$t = Get-Content '%BUILD_DIR%\java-version.txt' -Raw; $m = [regex]::Match($t, '(\d+)'); $v = if ($m.Success) { $m.Groups[1].Value } else { '0' }; Set-Content -LiteralPath '%BUILD_DIR%\java-major.txt' -Value $v -Encoding ascii" 2>nul
set "JAVA_MAJOR=0"
if not exist "%BUILD_DIR%\java-major.txt" echo 0 > "%BUILD_DIR%\java-major.txt"
set /p JAVA_MAJOR=<"%BUILD_DIR%\java-major.txt"
if not defined JAVA_MAJOR set "JAVA_MAJOR=0"
if not defined CANDIDATE set "JAVA_MAJOR=0"
if "!JAVA_MAJOR!"=="21" goto :candidate_ok
echo       Found Java !JAVA_MAJOR! at "!CANDIDATE!" - Gradle 8.10.2 / NeoForge 1.21.1 need Java 21 exactly, ignoring it.
set "CANDIDATE="
rem The rejected candidate may have come from JAVA_HOME - give the java on PATH one chance before downloading.
if "!TRIED_PATH!"=="1" goto :download_jdk
set "TRIED_PATH=1"
for %%J in (java.exe) do if not "%%~$PATH:J"=="" set "CANDIDATE=%%~$PATH:J"
if defined CANDIDATE goto :check_candidate
goto :download_jdk

:candidate_ok
set "JAVA_EXE=!CANDIDATE!"
goto :java_found

:download_jdk
echo       No usable Java 21 found - downloading Eclipse Temurin 21 (~190 MB, one time)...
%PS% "$ProgressPreference='SilentlyContinue'; Invoke-WebRequest -Uri '%JDK_URL%' -OutFile '%BUILD_DIR%\jdk.zip' -ErrorAction Stop"
if errorlevel 1 goto :java_failed
echo       Extracting bundled JDK...
%PS% "Expand-Archive -LiteralPath '%BUILD_DIR%\jdk.zip' -DestinationPath '%BUILD_DIR%\jdk' -Force -ErrorAction Stop"
if errorlevel 1 goto :java_failed
set "JAVA_EXE="
for /f "delims=" %%F in ('dir /b /s "%BUILD_DIR%\jdk\java.exe" 2^>nul') do if not defined JAVA_EXE set "JAVA_EXE=%%F"
if not defined JAVA_EXE goto :java_failed

:java_found
for %%I in ("%JAVA_EXE%") do set "JAVA_HOME=%%~dpI.."
set "PATH=%JAVA_HOME%\bin;%PATH%"
echo       Using: !JAVA_EXE!
"%JAVA_EXE%" -version 2>&1 | findstr /i "version"

rem ---------------------------------------------------------------------
rem  2 / 3   Gradle (wrapper bootstrapped once, cached in .build)
rem ---------------------------------------------------------------------
echo.
echo [2/3] Gradle %GRADLE_VERSION% ....................................
if exist "gradlew.bat" if exist "gradle\wrapper\gradle-wrapper.jar" goto :gradle_found

rem Reuse a Gradle distribution that a previous (interrupted?) run downloaded.
set "GRADLE_BIN="
if exist "%BUILD_DIR%\gradle" for /f "delims=" %%G in ('dir /b /s "%BUILD_DIR%\gradle\gradle-*\bin\gradle.bat" 2^>nul') do if not defined GRADLE_BIN set "GRADLE_BIN=%%G"
if defined GRADLE_BIN goto :make_wrapper

echo       Wrapper not found - downloading Gradle (~130 MB, one time)...
%PS% "$ProgressPreference='SilentlyContinue'; Invoke-WebRequest -Uri '%GRADLE_URL%' -OutFile '%BUILD_DIR%\gradle.zip' -ErrorAction Stop"
if errorlevel 1 goto :gradle_failed
%PS% "Expand-Archive -LiteralPath '%BUILD_DIR%\gradle.zip' -DestinationPath '%BUILD_DIR%\gradle' -Force -ErrorAction Stop"
if errorlevel 1 goto :gradle_failed

for /f "delims=" %%G in ('dir /b /s "%BUILD_DIR%\gradle\gradle-%GRADLE_VERSION%\bin\gradle.bat" 2^>nul') do set "GRADLE_BIN=%%G"
if not defined GRADLE_BIN for /f "delims=" %%G in ('dir /b /s "%BUILD_DIR%\gradle\gradle-*\bin\gradle.bat" 2^>nul') do if not defined GRADLE_BIN set "GRADLE_BIN=%%G"

:make_wrapper
if not defined GRADLE_BIN goto :gradle_failed
rem A failed run under a wrong JDK can leave a stale configuration-cache behind.
if exist ".gradle\configuration-cache" rmdir /s /q ".gradle\configuration-cache" 2>nul
echo       Generating the Gradle wrapper for this project...
call "%GRADLE_BIN%" wrapper --gradle-version %GRADLE_VERSION% --distribution-type bin --no-configuration-cache
if errorlevel 1 goto :gradle_failed

:gradle_found
echo       Gradle ready.

rem ---------------------------------------------------------------------
rem  3 / 3   Build
rem ---------------------------------------------------------------------
echo.
echo [3/3] Building the mod ......................................
echo       Gradle will download NeoForge and all libraries on the first run.
echo       This can take several minutes - please leave this window open.
echo       Slow or flaky connection? It will retry automatically up to 3 times
echo       and everything already downloaded is kept in .gradle\ and .build\.
echo.
set "ATTEMPT=0"
:build_attempt
set /a ATTEMPT+=1
echo.
echo   ---- build attempt !ATTEMPT! of 3 ----
call gradlew.bat --no-daemon -Dorg.gradle.internal.http.socketTimeout=180000 -Dorg.gradle.internal.http.connectionTimeout=180000 -Dorg.gradle.internal.repository.max.retries=10 -Dorg.gradle.internal.repository.initial.backoff=1000 build
if not errorlevel 1 goto :build_ok
if !ATTEMPT! GEQ 3 goto :build_failed
echo.
echo   [!] Attempt !ATTEMPT! failed - usually a flaky download (Read timed out).
echo       Waiting 15 s, then retrying. Already-downloaded files are reused.
timeout /t 15 /nobreak >nul 2>nul
goto :build_attempt

:build_ok

rem ---------------------------------------------------------------------
rem  Collect the finished jar
rem ---------------------------------------------------------------------
if exist "%DIST_DIR%\*.jar" del /q "%DIST_DIR%\*.jar"
set "FOUND=0"
for %%F in ("build\libs\*.jar") do (
    echo %%~nxF | findstr /i /v "sources javadoc" >nul
    if not errorlevel 1 (
        copy /y "%%~fF" "%DIST_DIR%\" >nul
        echo   + dist\%%~nxF
        set "FOUND=1"
    )
)
if "!FOUND!"=="0" goto :no_jar

echo.
echo  ================================================================
echo    BUILD SUCCESSFUL
echo  ================================================================
echo.
echo    Your mod jar is in:  %CD%\%DIST_DIR%
echo.
echo    Install it:
echo      1. copy that .jar into your NeoForge 21.1.x  mods  folder
echo      2. launch the game, then run:  /langton setspawn
echo      3. run:  /langton start
echo.
if /i not "%NO_PAUSE%"=="1" pause
exit /b 0

rem ---------------------------------------------------------------------
rem  Errors
rem ---------------------------------------------------------------------
:no_powershell
echo.
echo  [X] Windows PowerShell was not found.
echo      It ships with Windows 10/11 - check your system PATH.
goto :failed

:java_failed
echo.
echo  [X] Automatic Java 21 download failed.
echo      Install Eclipse Temurin 21 manually:
echo        https://adoptium.net/temurin/releases/?version=21
echo      Then run build.bat again.
goto :failed

:gradle_failed
echo.
echo  [X] Could not bootstrap Gradle.
echo      Most common cause: "Unsupported class file major version 69" means
echo      Gradle ran on Java 25 - it needs Java 21 exactly (build.bat pins a
echo      bundled Temurin 21 automatically; make sure you use the latest build.bat).
echo      If an earlier failed run left junk behind, delete the  .gradle  folder
echo      in this project and run build.bat again.
echo      Manual alternative: download Gradle from
echo        https://services.gradle.org/distributions/gradle-%GRADLE_VERSION%-bin.zip
echo      unpack it, then run:  gradle wrapper --gradle-version %GRADLE_VERSION%
goto :failed

:build_failed
echo.
echo  [X] The Gradle build failed after 3 attempts. Scroll up for the real error.
echo      If the log said "Read timed out" / "Could not download ... jar", it is a
echo      network problem with maven.neoforged.net or libraries.minecraft.net.
echo      Just run build.bat again - every artifact already downloaded is kept,
echo      so the next run resumes where this one stopped.
echo      Other things to try:
echo        - use a wired connection / a VPN or proxy (some ISPs throttle Maven CDNs)
echo        - temporarily disable any firewall or download scanner
echo        - make sure no other process is locking build\ or .gradle\
echo        - delete the  build  and  .gradle  folders for a completely fresh run
goto :failed

:no_jar
echo.
echo  [X] Gradle reported success but no jar was found in build\libs.
echo      Check the build.gradle archivesName / version settings.
goto :failed

:failed
echo.
pause
exit /b 1
