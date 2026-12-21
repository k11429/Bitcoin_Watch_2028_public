@echo off
setlocal
echo BTC Watch - Start
call "%~dp0scripts\app-command.cmd" Start
set "btcWatchExit=%errorlevel%"
echo.
pause
exit /b %btcWatchExit%
