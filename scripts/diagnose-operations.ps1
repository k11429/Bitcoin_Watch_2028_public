[CmdletBinding()]
param(
    [ValidatePattern('^[a-z][a-z0-9_]{0,62}$')]
    [string]$DatabaseName = 'bitcoin_watch',
    [string]$PostgresBin = 'C:\Program Files\PostgreSQL\18\bin'
)

$ErrorActionPreference = 'Stop'
$projectDirectory = Split-Path -Parent $PSScriptRoot
$settingsPath = Join-Path $projectDirectory '.env'
$psqlPath = Join-Path $PostgresBin 'psql.exe'
$sqlPath = Join-Path $PSScriptRoot 'diagnose-operations.sql'
foreach ($requiredPath in @($settingsPath, $psqlPath, $sqlPath)) {
    if (-not (Test-Path -LiteralPath $requiredPath -PathType Leaf)) {
        throw "Required diagnostic input not found: $requiredPath"
    }
}

# Match this project's KEY=value .env format. Never print the settings or pass a
# password on the command line. Only the existing DB credentials are consumed.
$diagnosticSettings = @{}
Get-Content -LiteralPath $settingsPath -Encoding UTF8 | ForEach-Object {
    if ($_ -match '^(DB_USERNAME|DB_PASSWORD)=(.*)$') {
        $diagnosticSettings[$matches[1]] = $matches[2]
    }
}
if ([string]::IsNullOrWhiteSpace($diagnosticSettings['DB_USERNAME']) -or
    [string]::IsNullOrEmpty($diagnosticSettings['DB_PASSWORD'])) {
    throw 'DB_USERNAME and DB_PASSWORD must be set in the project .env.'
}

$savedPgPassword = $env:PGPASSWORD
$savedClientEncoding = $env:PGCLIENTENCODING
try {
    $env:PGPASSWORD = $diagnosticSettings['DB_PASSWORD']
    $env:PGCLIENTENCODING = 'UTF8'
    # Deliberately local-only. SQL uses READ ONLY, a stable snapshot, and timeouts.
    & $psqlPath -h 127.0.0.1 -p 5432 -U $diagnosticSettings['DB_USERNAME'] `
        -d $DatabaseName -X -w -v ON_ERROR_STOP=1 -f $sqlPath
    if ($LASTEXITCODE -ne 0) {
        throw "Read-only operations diagnosis failed (psql exit $LASTEXITCODE)."
    }
} finally {
    $env:PGPASSWORD = $savedPgPassword
    $env:PGCLIENTENCODING = $savedClientEncoding
    $diagnosticSettings.Clear()
}
