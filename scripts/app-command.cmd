@echo off
setlocal
rem Prefer an existing PowerShell 7; do not change or bypass execution policy.
where pwsh.exe >nul 2>&1
if not errorlevel 1 (
  set "btcWatchRunner=pwsh.exe"
  goto run
)
if exist "%ProgramFiles%\PowerShell\7\pwsh.exe" (
  set "btcWatchRunner=%ProgramFiles%\PowerShell\7\pwsh.exe"
  goto run
)
if exist "%USERPROFILE%\.cache\codex-runtimes\codex-primary-runtime\dependencies\native\powershell\pwsh.exe" (
  set "btcWatchRunner=%USERPROFILE%\.cache\codex-runtimes\codex-primary-runtime\dependencies\native\powershell\pwsh.exe"
  goto run
)
set "btcWatchRunner=powershell.exe"
:run
"%btcWatchRunner%" -NoProfile -File "%~dp0app.ps1" -Action "%~1"
exit /b %errorlevel%
