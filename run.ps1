<#
  Marquee (cinema booking) - one-command start for Windows.

  .\run.ps1          Start the app (starts Docker Desktop if needed) and open it in your browser
  .\run.ps1 -Stop    Stop the app (bookings stay saved)
  .\run.ps1 -Logs    Show the app's live log (Ctrl + C to leave)
  .\run.ps1 -Reset   Stop the app and delete all saved data

  If Windows says "running scripts is disabled", double-click run.cmd instead, or run:
  powershell -ExecutionPolicy Bypass -File .\run.ps1
#>
param(
    [switch]$Stop,
    [switch]$Logs,
    [switch]$Reset
)

# Docker prints progress to stderr; "Continue" stops Windows PowerShell 5.1 from treating that as a failure.
$ErrorActionPreference = "Continue"
Set-Location -Path $PSScriptRoot
$AppUrl = "http://localhost:8081"

function Write-Step($text) { Write-Host "> $text" -ForegroundColor Cyan }
function Write-Ok($text)   { Write-Host "  $text" -ForegroundColor Green }
function Write-Bad($text)  { Write-Host "  $text" -ForegroundColor Red }

function Test-DockerEngine {
    docker info *> $null
    return ($LASTEXITCODE -eq 0)
}

function New-RandomText([int]$bytes) {
    $buffer = New-Object byte[] $bytes
    [System.Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($buffer)
    return [Convert]::ToBase64String($buffer)
}

# ---- 1. Docker ---------------------------------------------------------------
if (-not (Get-Command docker -ErrorAction SilentlyContinue)) {
    Write-Bad "Docker Desktop is not installed."
    Write-Host "  Install it with:  winget install Docker.DockerDesktop"
    Write-Host "  Then restart your PC and run this script again."
    exit 1
}

if (-not (Test-DockerEngine)) {
    # Docker Desktop installs machine-wide (Program Files) or per-user (LocalAppData).
    $dockerDesktop = @(
        (Join-Path $env:ProgramFiles "Docker\Docker\Docker Desktop.exe"),
        (Join-Path $env:LOCALAPPDATA "Programs\DockerDesktop\Docker Desktop.exe")
    ) | Where-Object { Test-Path $_ } | Select-Object -First 1
    if (-not $dockerDesktop) {
        Write-Bad "Docker is installed but Docker Desktop wasn't found."
        Write-Host "  Open Docker Desktop yourself, wait for 'Engine running', then run this script again."
        exit 1
    }
    Write-Step "Starting Docker Desktop (this can take 1-2 minutes)..."
    Start-Process $dockerDesktop
    $ready = $false
    for ($i = 0; $i -lt 60; $i++) {
        Start-Sleep -Seconds 5
        if (Test-DockerEngine) { $ready = $true; break }
        Write-Host "." -NoNewline
    }
    Write-Host ""
    if (-not $ready) {
        Write-Bad "Docker didn't finish starting."
        Write-Host "  Look at the Docker Desktop window for a message. If it mentions WSL, run:"
        Write-Host "    wsl --update"
        Write-Host "  then restart your PC and run this script again."
        exit 1
    }
}
Write-Ok "Docker is running."

# ---- Stop / logs / reset -------------------------------------------------------
if ($Stop)  { Write-Step "Stopping Marquee...";  docker compose --profile app down;    Write-Ok "Stopped. Bookings are saved."; exit 0 }
if ($Reset) { Write-Step "Deleting all saved data..."; docker compose --profile app down -v; Write-Ok "Done. Next start begins fresh."; exit 0 }
if ($Logs)  { docker compose --profile app logs -f app; exit 0 }

# ---- 2. Secrets in .env (only on this PC, never uploaded) -----------------------
$envFile = Join-Path $PSScriptRoot ".env"
$lines = @()
if (Test-Path $envFile) { $lines = @(Get-Content $envFile) }
$changed = $false

if (-not ($lines | Where-Object { $_ -match '^JWT_SECRET=(?!replace-me)\S{40,}' })) {
    $lines = @($lines | Where-Object { $_ -notmatch '^JWT_SECRET=' }) + "JWT_SECRET=$(New-RandomText 32)"
    $changed = $true
}
if (-not ($lines | Where-Object { $_ -match '^ADMIN_EMAIL=\S+' })) {
    $lines = @($lines | Where-Object { $_ -notmatch '^ADMIN_EMAIL=' }) + "ADMIN_EMAIL=admin@marquee.local"
    $changed = $true
}
if (-not ($lines | Where-Object { $_ -match '^ADMIN_PASSWORD=\S{8,}' })) {
    $password = (New-RandomText 12) -replace '[+/=]', 'x'
    $lines = @($lines | Where-Object { $_ -notmatch '^ADMIN_PASSWORD=' }) + "ADMIN_PASSWORD=$password"
    $changed = $true
}
if ($changed) {
    Write-Step "Creating login secrets in .env (only on this PC, never uploaded)..."
    Set-Content -Path $envFile -Value $lines -Encoding ASCII
    Write-Ok "Saved."
}
$adminEmail = (($lines | Where-Object { $_ -match '^ADMIN_EMAIL=' }) -replace '^ADMIN_EMAIL=', '')
$adminPassword = (($lines | Where-Object { $_ -match '^ADMIN_PASSWORD=' }) -replace '^ADMIN_PASSWORD=', '')

# Demo showtimes are scheduled at local times on this PC's clock (e.g. 7:30 PM here)
$offset = [TimeZoneInfo]::Local.GetUtcOffset([DateTime]::Now)
$sign = if ($offset -lt [TimeSpan]::Zero) { "-" } else { "+" }
$env:DEMO_TIMEZONE = "{0}{1:hh\:mm}" -f $sign, $offset.Duration()

# ---- 3. Build and start --------------------------------------------------------
Write-Step "Building and starting Marquee (the first time takes a few minutes)..."
docker compose --profile app up --build -d
if ($LASTEXITCODE -ne 0) {
    Write-Bad "Docker couldn't start the app. Read the error above."
    Write-Host "  If it says port 5433 or 8081 is already in use, close the program using it"
    Write-Host "  and run this script again."
    exit 1
}

# ---- 4. Wait until it answers, then open the browser ---------------------------
Write-Step "Waiting for the app to be ready..."
$up = $false
for ($i = 0; $i -lt 60; $i++) {
    try {
        $res = Invoke-WebRequest -Uri "$AppUrl/api/movies" -UseBasicParsing -TimeoutSec 3
        if ($res.StatusCode -eq 200) { $up = $true; break }
    } catch { }
    Start-Sleep -Seconds 3
    Write-Host "." -NoNewline
}
Write-Host ""

if (-not $up) {
    Write-Bad "The app didn't respond. See what happened with:  .\run.ps1 -Logs"
    exit 1
}

Write-Ok "Marquee is running at $AppUrl"
Write-Host ""
Write-Host "  Admin sign-in (Admin tab):" -ForegroundColor Yellow
Write-Host "    Email:    $adminEmail"
Write-Host "    Password: $adminPassword"
Write-Host ""
Write-Host "  Stop it any time with:  .\run.ps1 -Stop"
Start-Process $AppUrl
