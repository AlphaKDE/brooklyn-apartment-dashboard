@echo off
rem Starts the dashboard in the background (no window) at http://localhost:8080.
rem Does nothing if something is already listening on 8080. Logs: backend\logs\aptdash.log
cd /d "%~dp0..\backend" || exit /b 1
netstat -ano | findstr /r /c:":8080 .*LISTENING" >nul && exit /b 0
if not exist app\aptdash.jar (
  echo No build yet: run scripts\build-app.cmd first.
  exit /b 1
)
start "" javaw -jar app\aptdash.jar --logging.file.name=logs/aptdash.log
