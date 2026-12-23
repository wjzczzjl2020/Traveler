@echo off
setlocal

cd /d "%~dp0"

set "GRADLE_USER_HOME=%~dp0..\gradle-home"
set "JAVA_HOME=%~dp0..\tools\zulu21.54.201-ca-jdk21.0.13.1-win_x64"
rem 360/火绒会拦截 java.exe 写入系统 Temp，导致 NeoForm 报 AccessDeniedException。
set "TEMP=%~dp0.gradle-tmp"
set "TMP=%~dp0.gradle-tmp"
if not exist "%TEMP%" mkdir "%TEMP%"

if not exist "%JAVA_HOME%\bin\javac.exe" (
    echo [ERROR] JDK 21 not found. Check JAVA_HOME in this script.
    pause
    exit /b 1
)

call gradlew.bat runServer %*
set "RC=%ERRORLEVEL%"
if not "%RC%"=="0" (
    echo.
    echo [FAILED] Exit code: %RC%. See the log above.
    pause
)
exit /b %RC%
