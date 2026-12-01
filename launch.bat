@echo off
rem Launch RuneLite with Doom Utilities loaded, using a RuneLite profile.
rem
rem   launch.bat              uses %RUNELITE_PROFILE%, or RuneLite's last profile if unset
rem   launch.bat Doom         uses the profile named Doom
rem
rem To get a desktop shortcut: right-click this file, Send to, Desktop (create shortcut).
rem To pin a profile to that shortcut, add the name after launch.bat in its Target box.
setlocal
cd /d "%~dp0"

set "PROFILE=%~1"
if "%PROFILE%"=="" set "PROFILE=%RUNELITE_PROFILE%"

if not exist gradle.properties if "%JAVA_HOME%"=="" (
  echo No gradle.properties and no JAVA_HOME. Copy gradle.properties.example to
  echo gradle.properties and point it at a JDK 11-17 ^(see README^).
  pause
  exit /b 1
)

if "%PROFILE%"=="" (
  echo Launching RuneLite with its last used profile
  call gradlew.bat runClient
) else (
  echo Launching RuneLite with profile: %PROFILE%
  call gradlew.bat runClient --args="--profile='%PROFILE%'"
)
if errorlevel 1 pause
