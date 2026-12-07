@echo off
rem Stops the background dashboard started by start-app.cmd.
powershell -NoProfile -Command "Get-CimInstance Win32_Process -Filter \"Name='javaw.exe'\" | Where-Object { $_.CommandLine -like '*aptdash.jar*' } | ForEach-Object { Stop-Process -Id $_.ProcessId; 'Stopped the dashboard.' }"
