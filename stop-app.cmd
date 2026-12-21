@echo off
setlocal
echo BTC Watch - Stop this project's frontend and backend (PostgreSQL stays running)
call "%~dp0scripts\app-command.cmd" Stop
set "btcWatchExit=%errorlevel%"
echo.
pause
exit /b %btcWatchExit%
