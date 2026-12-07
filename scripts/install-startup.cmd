@echo off
rem Makes the dashboard start (hidden) whenever you log in to Windows.
rem Undo: delete aptdash.vbs from the Startup folder (Win+R, shell:startup).
set VBS=%APPDATA%\Microsoft\Windows\Start Menu\Programs\Startup\aptdash.vbs
> "%VBS%" echo CreateObject("WScript.Shell").Run """%~dp0start-app.cmd""", 0, False
echo Added %VBS%
