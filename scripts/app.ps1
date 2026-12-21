[CmdletBinding(SupportsShouldProcess = $true)]
param(
    [ValidateSet('Start', 'Stop', 'Status')]
    [string]$Action = 'Status',
    [ValidateSet('All', 'Backend', 'Frontend')]
    [string]$Component = 'All',
    [string]$BackendJar,
    [string]$LanAddress,
    [ValidateRange(5, 120)]
    [int]$StartupTimeoutSeconds = 60,
    [switch]$Json
)

# Local developer launcher. No installation, build, DB mutation, or service registration.
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$projectDirectory = [IO.Path]::GetFullPath((Split-Path -Parent $PSScriptRoot))
$backendDirectory = Join-Path $projectDirectory 'backend/target'
$viteEntry = Join-Path $projectDirectory 'frontend/node_modules/vite/bin/vite.js'
$runtimeDirectory = Join-Path $projectDirectory 'data/app-runtime'
$logDirectory = Join-Path $projectDirectory 'data/app-logs'
$components = @('Backend', 'Frontend')
if ($Component -ne 'All') { $components = @($Component) }
$frontendHost = '127.0.0.1'
$lanOrigin = $null
if ($LanAddress) {
    if ($Component -ne 'All') { throw 'LAN mode starts Backend and Frontend together so the exact WebSocket Origin can be allowed.' }
    if ($LanAddress -notmatch '^(?:\d{1,3}\.){3}\d{1,3}$') { throw 'LanAddress must be this PC''s private IPv4 address.' }
    [Net.IPAddress]$parsedLanAddress = $null
    if (-not [Net.IPAddress]::TryParse($LanAddress, [ref]$parsedLanAddress) -or
        $parsedLanAddress.AddressFamily -ne [Net.Sockets.AddressFamily]::InterNetwork) {
        throw 'LanAddress must be this PC''s private IPv4 address.'
    }
    $octets = $parsedLanAddress.GetAddressBytes()
    $privateAddress = $octets[0] -eq 10 -or
        ($octets[0] -eq 172 -and $octets[1] -ge 16 -and $octets[1] -le 31) -or
        ($octets[0] -eq 192 -and $octets[1] -eq 168)
    if (-not $privateAddress) { throw 'LanAddress must be an RFC1918 private IPv4 address.' }
    $assignedAddresses = @([Net.NetworkInformation.NetworkInterface]::GetAllNetworkInterfaces() |
        ForEach-Object { $_.GetIPProperties().UnicastAddresses } |
        Where-Object { $_.Address.AddressFamily -eq [Net.Sockets.AddressFamily]::InterNetwork } |
        ForEach-Object { $_.Address.ToString() })
    $LanAddress = $parsedLanAddress.ToString()
    if ($LanAddress -notin $assignedAddresses) { throw 'LanAddress is not currently assigned to this PC.' }
    $frontendHost = '0.0.0.0'
    $lanOrigin = 'http://' + $LanAddress + ':5173'
}

function Test-SamePath([string]$Left, [string]$Right) {
    if (-not $Left -or -not $Right -or -not [IO.Path]::IsPathRooted($Left) -or -not [IO.Path]::IsPathRooted($Right)) { return $false }
    try { return [IO.Path]::GetFullPath($Left).Equals([IO.Path]::GetFullPath($Right), [StringComparison]::OrdinalIgnoreCase) }
    catch { return $false }
}

function Get-ProjectProcesses {
    # Only exact, absolute project entry points qualify. Never kill by process name or port alone.
    $candidates = Get-CimInstance Win32_Process -Filter "Name='java.exe' OR Name='javaw.exe' OR Name='node.exe'"
    foreach ($candidate in $candidates) {
        if (-not $candidate.CommandLine -or -not $candidate.ExecutablePath) { continue }
        $tokens = @([regex]::Matches($candidate.CommandLine, '"([^"]*)"|(\S+)') | ForEach-Object {
            if ($_.Groups[1].Success) { $_.Groups[1].Value } else { $_.Groups[2].Value }
        })
        $kind = $null
        $entry = $null
        if ($candidate.Name -in @('java.exe', 'javaw.exe')) {
            $jarIndex = [Array]::IndexOf($tokens, '-jar')
            if ($jarIndex -ge 0 -and $jarIndex + 1 -lt $tokens.Count) {
                $entry = $tokens[$jarIndex + 1]
                if ([IO.Path]::IsPathRooted($entry) -and
                    (Test-SamePath (Split-Path -Parent $entry) $backendDirectory) -and
                    [IO.Path]::GetFileName($entry) -like 'bitcoin-watch-api*.jar' -and
                    $tokens -contains '--spring.profiles.active=postgres') { $kind = 'Backend' }
            }
        } elseif ($tokens.Count -ge 2 -and (Test-SamePath $tokens[1] $viteEntry)) {
            $kind = 'Frontend'
            $entry = $tokens[1]
        }
        if ($kind) {
            [pscustomobject]@{
                Component = $kind; ProcessId = [int]$candidate.ProcessId
                CreatedAt = $candidate.CreationDate.ToUniversalTime().ToString('o')
                Executable = $candidate.ExecutablePath; Entry = [IO.Path]::GetFullPath($entry)
                CommandLine = $candidate.CommandLine
            }
        }
    }
}

function Get-LaunchLogs($Process) {
    $path = Join-Path $runtimeDirectory ($Process.Component.ToLowerInvariant() + '.json')
    if (-not (Test-Path -LiteralPath $path -PathType Leaf)) { return $null }
    try {
        $saved = Get-Content -LiteralPath $path -Raw -Encoding UTF8 | ConvertFrom-Json
        if ($saved.ProcessId -eq $Process.ProcessId -and $saved.CreatedAt -eq $Process.CreatedAt -and
            (Test-SamePath $saved.Entry $Process.Entry)) {
            return [pscustomobject]@{ Output = $saved.Output; Error = $saved.Error }
        }
    } catch { }
    return $null
}

function Get-ResponseText($Response) {
    # PowerShell 7 may return actuator's JSON body as bytes when its media type is vendor-specific.
    if ($Response.Content -is [byte[]]) { return [Text.Encoding]::UTF8.GetString($Response.Content) }
    return [string]$Response.Content
}

function Get-ProjectStatus {
    $processes = @(Get-ProjectProcesses)
    $listeners = @(Get-NetTCPConnection -State Listen)
    foreach ($kind in $components) {
        $port = if ($kind -eq 'Backend') { 8080 } else { 5173 }
        $url = if ($kind -eq 'Backend') { 'http://127.0.0.1:8080/actuator/health' } else { 'http://127.0.0.1:5173/' }
        $running = @($processes | Where-Object Component -eq $kind)
        $owners = @($listeners | Where-Object LocalPort -eq $port | Select-Object -ExpandProperty OwningProcess -Unique)
        $state = 'STOPPED'
        $health = 'NOT_CHECKED'
        if ($running.Count -gt 1 -or ($owners.Count -gt 0 -and ($running.Count -ne 1 -or $owners -contains 0 -or @($owners | Where-Object { $_ -ne $running[0].ProcessId }).Count -gt 0))) {
            $state = 'CONFLICT'
        } elseif ($running.Count -eq 1) {
            $state = 'STARTING_OR_UNHEALTHY'
            if ($owners -contains $running[0].ProcessId) {
                try {
                    $response = Invoke-WebRequest -Uri $url -UseBasicParsing -TimeoutSec 3
                    if ($kind -eq 'Backend') {
                        $health = [string](((Get-ResponseText $response) | ConvertFrom-Json).status)
                    } elseif ($response.StatusCode -eq 200 -and (Get-ResponseText $response) -match '/@vite/client') {
                        $proxy = Invoke-WebRequest -Uri 'http://127.0.0.1:5173/actuator/health' -UseBasicParsing -TimeoutSec 3
                        $health = if (((Get-ResponseText $proxy) | ConvertFrom-Json).status -eq 'UP') { 'UP' } else { 'API_UNAVAILABLE' }
                    } else { $health = 'UNEXPECTED_RESPONSE' }
                    if ($health -eq 'UP') { $state = 'READY' }
                } catch { $health = 'UNREACHABLE_OR_NOT_READY' }
            }
        }
        [pscustomobject]@{
            Component = $kind; State = $state; Health = $health; Port = $port; Url = $url
            ProcessIds = @($running | ForEach-Object { $_.ProcessId })
            PortOwners = $owners
            Entry = if ($running.Count -eq 1) { $running[0].Entry } else { $null }
            Logs = if ($running.Count -eq 1) { Get-LaunchLogs $running[0] } else { $null }
        }
    }
}

function Show-ProjectStatus {
    $state = @(Get-ProjectStatus)
    if ($Json) { ConvertTo-Json -InputObject $state -Depth 5; return }
    $state | Select-Object Component, State, Health, @{Name='PID'; Expression={ $_.ProcessIds -join ',' }}, Port | Format-Table -AutoSize | Out-Host
    foreach ($item in $state) {
        Write-Host ($item.Component + ': ' + $item.Url)
        if ($item.Entry) { Write-Host ('  Entry: ' + $item.Entry) }
        if ($item.Logs) {
            Write-Host ('  Output log: ' + $item.Logs.Output)
            Write-Host ('  Error log:  ' + $item.Logs.Error)
        } elseif ($item.ProcessIds.Count -eq 1) {
            Write-Host '  Logs: this existing process has no matching launcher log record.'
        }
        if ($item.State -eq 'CONFLICT') { Write-Host ('  Conflicting listener/process. Port owners: ' + ($item.PortOwners -join ',')) }
    }
    Write-Host 'READY means local HTTP readiness, not complete market data or investment-signal quality.'
    Write-Host 'PostgreSQL is not started or stopped by this tool.'
}

function Resolve-BackendArtifact {
    if ($BackendJar) {
        $path = if ([IO.Path]::IsPathRooted($BackendJar)) { $BackendJar } else { Join-Path $projectDirectory $BackendJar }
        $file = Get-Item -LiteralPath $path -ErrorAction Stop
    } else {
        $files = @(Get-ChildItem -LiteralPath $backendDirectory -Filter 'bitcoin-watch-api*.jar' -File | Sort-Object LastWriteTimeUtc -Descending)
        if ($files.Count -eq 0) { throw 'No packaged backend JAR. Build backend first; this launcher never builds or installs dependencies.' }
        if ($files.Count -gt 1 -and $files[0].LastWriteTimeUtc -eq $files[1].LastWriteTimeUtc) { throw 'Ambiguous latest JAR. Specify -BackendJar explicitly.' }
        $file = $files[0]
    }
    if ($file.PSIsContainer -or -not (Test-SamePath $file.DirectoryName $backendDirectory) -or $file.Name -notlike 'bitcoin-watch-api*.jar') {
        throw 'BackendJar must be a bitcoin-watch-api*.jar directly inside this project backend/target.'
    }
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $archive = $null
    $reader = $null
    try {
        $archive = [IO.Compression.ZipFile]::OpenRead($file.FullName)
        $manifest = $archive.GetEntry('META-INF/MANIFEST.MF')
        if (-not $manifest) { throw 'Missing JAR manifest.' }
        $reader = New-Object IO.StreamReader($manifest.Open())
        if ($reader.ReadToEnd() -notmatch '(?m)^Start-Class: com\.bitcoinwatch\.BitcoinWatchApiApplication\r?$') { throw 'Not a packaged BTC Watch Spring Boot JAR.' }
    } finally { if ($reader) { $reader.Dispose() }; if ($archive) { $archive.Dispose() } }
    return $file.FullName
}

function Read-BackendSettings {
    $path = Join-Path $projectDirectory '.env'
    if (-not (Test-Path -LiteralPath $path -PathType Leaf)) { throw 'Project .env is missing. Prepare DB credentials before starting.' }
    $settings = @{}
    foreach ($line in (Get-Content -LiteralPath $path -Encoding UTF8)) {
        if ($line -match '^([A-Z][A-Z0-9_]*)=(.*)$') {
            $key = $matches[1]; $value = $matches[2]
            # Only application settings; never evaluate shell text or load arbitrary executable options.
            if ($key -match '^(DB_|BOOTSTRAP_|MARKET_|CANDLE_|UPBIT_CANDLE_|HISTORY_|DERIVATIVES_|ENVIRONMENT_|COINGECKO_|BCRYPT_|MAX_FAILED_|LOCK_|SESSION_)' -or $key -in @('AI_ASSISTANT_ENABLED', 'OPENAI_API_KEY', 'OPENAI_MODEL')) { $settings[$key] = $value }
        } elseif ($line.Trim() -and -not $line.TrimStart().StartsWith('#')) { throw 'Unsupported .env syntax. Use KEY=value lines, with no shell commands.' }
    }
    if ([string]::IsNullOrWhiteSpace($settings['DB_USERNAME']) -or [string]::IsNullOrEmpty($settings['DB_PASSWORD'])) {
        $settings.Clear(); throw 'DB_USERNAME and DB_PASSWORD must be configured in .env.'
    }
    if ($settings.ContainsKey('DB_URL') -and $settings['DB_URL'] -notmatch '^jdbc:postgresql://(?:localhost|127\.0\.0\.1)(?::5432)?/bitcoin_watch(?:\?.*)?$') {
        $settings.Clear(); throw 'This local launcher only supports localhost:5432/bitcoin_watch. Use a separate deployment workflow for other databases.'
    }
    # Pin the local profile and database; no fallback to the disposable H2 profile.
    if (-not $settings.ContainsKey('DB_URL')) { $settings['DB_URL'] = 'jdbc:postgresql://localhost:5432/bitcoin_watch' }
    if ($lanOrigin) {
        $origins = @([string]$settings['MARKET_WEBSOCKET_ALLOWED_ORIGINS'] -split ',' |
            ForEach-Object { $_.Trim() } | Where-Object { $_ })
        if ($lanOrigin -notin $origins) { $origins += $lanOrigin }
        $settings['MARKET_WEBSOCKET_ALLOWED_ORIGINS'] = $origins -join ','
    }
    return $settings
}

function Start-ProjectProcess([string]$Kind, [string]$Executable, [string[]]$Arguments, [hashtable]$Settings) {
    New-Item -ItemType Directory -Path $runtimeDirectory, $logDirectory -Force | Out-Null
    $stamp = Get-Date -Format 'yyyyMMdd-HHmmss-fff'
    $stem = $Kind.ToLowerInvariant() + '-' + $stamp + '-' + [Guid]::NewGuid().ToString('N').Substring(0,8)
    $output = Join-Path $logDirectory ($stem + '.out.log')
    $errorLog = Join-Path $logDirectory ($stem + '.err.log')
    $savedEnvironment = @{}
    try {
        foreach ($key in $Settings.Keys) {
            $savedEnvironment[$key] = [Environment]::GetEnvironmentVariable($key, 'Process')
            [Environment]::SetEnvironmentVariable($key, $Settings[$key], 'Process')
        }
        $working = if ($Kind -eq 'Backend') { $projectDirectory } else { Join-Path $projectDirectory 'frontend' }
        $child = Start-Process -FilePath $Executable -ArgumentList $Arguments -WorkingDirectory $working -WindowStyle Hidden -RedirectStandardOutput $output -RedirectStandardError $errorLog -PassThru
    } finally {
        foreach ($key in $savedEnvironment.Keys) { [Environment]::SetEnvironmentVariable($key, $savedEnvironment[$key], 'Process') }
        $savedEnvironment.Clear()
    }
    $identity = @(Get-ProjectProcesses | Where-Object ProcessId -eq $child.Id)
    if ($identity.Count -ne 1) { throw "Started $Kind but could not verify its process. Inspect logs in data/app-logs; no unrelated process will be terminated." }
    $record = @{ ProcessId=$identity[0].ProcessId; CreatedAt=$identity[0].CreatedAt; Entry=$identity[0].Entry; Output=$output; Error=$errorLog }
    $recordPath = Join-Path $runtimeDirectory ($Kind.ToLowerInvariant() + '.json')
    $record | ConvertTo-Json | Set-Content -LiteralPath $recordPath -Encoding UTF8
    Write-Host ("Started {0}, PID {1}. Log: {2}" -f $Kind, $child.Id, $output)
}

function Wait-ProjectReady([string]$Kind) {
    $timer = [Diagnostics.Stopwatch]::StartNew()
    Write-Host ("Waiting for {0} HTTP readiness (up to {1}s)..." -f $Kind, $StartupTimeoutSeconds)
    while ($timer.Elapsed.TotalSeconds -lt $StartupTimeoutSeconds) {
        $state = @(Get-ProjectStatus | Where-Object Component -eq $Kind)[0]
        if ($state.State -eq 'READY') { return }
        if ($state.State -eq 'STOPPED' -or $state.State -eq 'CONFLICT') { break }
        Start-Sleep -Seconds 1
    }
    throw "$Kind did not become ready. Existing/newly started processes are left intact for inspection. Use Status and inspect logs; Start never restarts an unhealthy process automatically."
}

function Stop-VerifiedProcess($Expected) {
    $fresh = @(Get-ProjectProcesses | Where-Object ProcessId -eq $Expected.ProcessId)
    if ($fresh.Count -eq 0) { Write-Host ($Expected.Component + ' is already stopped.'); return }
    if ($fresh.Count -ne 1 -or $fresh[0].CreatedAt -ne $Expected.CreatedAt -or $fresh[0].CommandLine -cne $Expected.CommandLine -or -not (Test-SamePath $fresh[0].Executable $Expected.Executable)) {
        throw 'Process identity changed. Refusing to stop a reused or ambiguous PID.'
    }
    $process = Get-Process -Id $Expected.ProcessId -ErrorAction Stop
    if ([Math]::Abs(($process.StartTime.ToUniversalTime() - [DateTime]::Parse($Expected.CreatedAt).ToUniversalTime()).TotalMilliseconds) -gt 5) {
        throw 'Process start time changed before termination. Refusing to stop it.'
    }
    # Windows process termination, not a graceful application shutdown endpoint.
    Stop-Process -InputObject $process -ErrorAction Stop
    if (-not $process.WaitForExit(10000)) { throw 'Process did not exit within 10 seconds.' }
    Write-Host ("Stopped {0}, PID {1}." -f $Expected.Component, $Expected.ProcessId)
}

$commandLock = $null
$lockAcquired = $false
$backendSettings = $null
try {
    if ($Action -eq 'Status') { Show-ProjectStatus; exit 0 }
    if ($env:OS -ne 'Windows_NT') { throw 'This launcher requires Windows.' }
    # A path-specific named mutex serializes Start/Stop across terminal windows; no stale lock file.
    $hasher = [Security.Cryptography.SHA256]::Create()
    try { $hash = [BitConverter]::ToString($hasher.ComputeHash([Text.Encoding]::UTF8.GetBytes($projectDirectory.ToLowerInvariant()))).Replace('-', '') }
    finally { $hasher.Dispose() }
    $commandLock = New-Object Threading.Mutex($false, ('Local\BitcoinWatchApp-' + $hash.Substring(0,24)))
    try { $lockAcquired = $commandLock.WaitOne(0) } catch [Threading.AbandonedMutexException] { $lockAcquired = $true }
    if (-not $lockAcquired) { throw 'Another Start/Stop command is running for this project. Wait, then check Status.' }

    $initial = @(Get-ProjectStatus)
    if (@($initial | Where-Object State -eq 'CONFLICT').Count -gt 0) { throw 'Conflicting port or multiple project processes. No process was started/stopped. Check Status first.' }
    if ($Action -eq 'Start' -and $lanOrigin -and @($initial | Where-Object { $_.ProcessIds.Count -gt 0 }).Count -gt 0) {
        throw 'LAN mode cannot reuse local-only processes. Stop the application first, then start again with -LanAddress.'
    }

    if ($Action -eq 'Start') {
        $plans = @{}
        foreach ($item in $initial) {
            if ($item.ProcessIds.Count -gt 0) {
                if ($item.Component -eq 'Backend' -and $BackendJar) {
                    $chosen = Resolve-BackendArtifact
                    if (-not (Test-SamePath $chosen $item.Entry)) { throw 'A different backend JAR is already running. Start does not replace it; stop explicitly before upgrading.' }
                }
                continue
            }
            if ($item.Component -eq 'Backend') {
                $artifact = Resolve-BackendArtifact
                $javaCommand = Get-Command java.exe -ErrorAction Stop
                $backendSettings = Read-BackendSettings
                $plans['Backend'] = @{ Executable=$javaCommand.Source; Arguments=@('-jar', ('"' + $artifact + '"'), '--spring.profiles.active=postgres', '--server.address=127.0.0.1', '--server.port=8080'); Settings=$backendSettings }
                Write-Host ('Backend JAR selected: ' + $artifact)
            } else {
                if (-not (Test-Path -LiteralPath $viteEntry -PathType Leaf)) { throw 'Vite is missing. Install frontend dependencies first; Start does not run npm install.' }
                $nodeCommand = Get-Command node.exe -ErrorAction Stop
                $plans['Frontend'] = @{ Executable=$nodeCommand.Source; Arguments=@(('"' + $viteEntry + '"'), '--host', $frontendHost, '--port', '5173', '--strictPort'); Settings=@{ VITE_API_PROXY_TARGET='http://127.0.0.1:8080' } }
            }
        }
        foreach ($kind in $components) {
            if ($plans.ContainsKey($kind)) {
                if (-not $PSCmdlet.ShouldProcess($kind, 'Start local BTC Watch process')) { continue }
                $current = @(Get-ProjectStatus | Where-Object Component -eq $kind)[0]
                if ($current.State -eq 'CONFLICT') { throw 'A conflicting process appeared during startup. No additional process will be started.' }
                if ($current.ProcessIds.Count -gt 0) {
                    Write-Host ($kind + ' appeared during startup; reusing it without launching a duplicate.')
                    Wait-ProjectReady $kind
                    continue
                }
                $plan = $plans[$kind]
                Start-ProjectProcess $kind $plan.Executable $plan.Arguments $plan.Settings
            } else { Write-Host ($kind + ' is already running; no duplicate process started.') }
            if (-not $WhatIfPreference) { Wait-ProjectReady $kind }
        }
    } else {
        # Snapshot all identities before acting; stop frontend before backend.
        $targets = @(Get-ProjectProcesses | Where-Object { $_.Component -in $components } | Sort-Object Component -Descending)
        foreach ($target in $targets) {
            if ($PSCmdlet.ShouldProcess(($target.Component + ' PID ' + $target.ProcessId), 'Terminate this project process (not a graceful shutdown)')) { Stop-VerifiedProcess $target }
        }
        if ($targets.Count -eq 0) { Write-Host 'No matching project process is running.' }
    }
    Show-ProjectStatus
    if ($Action -eq 'Start' -and $lanOrigin) { Write-Host ('LAN access: ' + $lanOrigin + '/') }
} catch {
    Write-Error ('BTC Watch: ' + $_.Exception.Message) -ErrorAction Continue
    exit 1
} finally {
    if ($backendSettings) { $backendSettings.Clear() }
    if ($lockAcquired) { $commandLock.ReleaseMutex() }
    if ($commandLock) { $commandLock.Dispose() }
}
