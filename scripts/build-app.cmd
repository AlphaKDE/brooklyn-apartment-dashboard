@echo off
rem Builds the React app and the backend into backend\app\aptdash.jar (one file that serves both).
rem Stops the running app first, since Windows locks a jar that is in use.
setlocal
set ROOT=%~dp0..
call "%~dp0stop-app.cmd"
cd /d "%ROOT%\frontend" || exit /b 1
if not exist node_modules call npm install || exit /b 1
call npm run build || exit /b 1
cd /d "%ROOT%\backend" || exit /b 1
call .\mvnw.cmd -q package || exit /b 1
if not exist app mkdir app
for %%f in (target\aptdash-*.jar) do copy /y "%%f" app\aptdash.jar >nul
echo Built backend\app\aptdash.jar. Start it with scripts\start-app.cmd
