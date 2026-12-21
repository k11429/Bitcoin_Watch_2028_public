@echo off
setlocal
echo BTC Watch - Status
call "%~dp0scripts\app-command.cmd" Status
set "btcWatchExit=%errorlevel%"
echo.
pause
exit /b %btcWatchExit%
