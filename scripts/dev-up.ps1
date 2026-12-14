<#
.SYNOPSIS
    Brings up the local development database and applies migrations.

.DESCRIPTION
    Starts the Postgres container, waits for it to report healthy, then runs
    Flyway. Safe to re-run: Flyway skips migrations it has already applied.

.EXAMPLE
    ./scripts/dev-up.ps1
    ./scripts/dev-up.ps1 -Reset   # destroys the volume first
#>
[CmdletBinding()]
param(
    [switch]$Reset
)

$ErrorActionPreference = 'Stop'
$repoRoot = Split-Path -Parent $PSScriptRoot
$compose = Join-Path $repoRoot 'infra/docker-compose.dev.yml'

if (-not (Get-Command docker -ErrorAction SilentlyContinue)) {
    throw 'docker not found on PATH. Start Docker Desktop and reopen the terminal.'
}

docker info *> $null
if (-not $?) {
    throw 'The Docker engine is not running. Start Docker Desktop and try again.'
}

if ($Reset) {
    Write-Host 'Removing the existing database volume...' -ForegroundColor Yellow
    docker compose -f $compose down -v
}

Write-Host 'Starting Postgres...' -ForegroundColor Cyan
docker compose -f $compose up -d

# Wait for the healthcheck rather than a fixed sleep. Postgres accepts TCP
# connections a second or two before it is ready to serve queries, so a naive
# sleep produces intermittent "database system is starting up" failures.
$deadline = (Get-Date).AddSeconds(60)
do {
    $state = docker inspect --format '{{.State.Health.Status}}' machinaguard-postgres 2>$null
    if ($state -eq 'healthy') { break }
    if ((Get-Date) -gt $deadline) { throw "Postgres did not become healthy within 60s (last state: $state)" }
    Start-Sleep -Milliseconds 800
} while ($true)

Write-Host 'Postgres is healthy.' -ForegroundColor Green

Write-Host 'Applying migrations...' -ForegroundColor Cyan
Push-Location (Join-Path $repoRoot 'backend')
try {
    ./mvnw -B flyway:migrate flyway:info
    if ($LASTEXITCODE -ne 0) { throw "Flyway failed with exit code $LASTEXITCODE" }
}
finally {
    Pop-Location
}

Write-Host ''
Write-Host 'Ready.' -ForegroundColor Green
Write-Host '  Database  localhost:5432/machinaguard'
Write-Host '  Adminer   http://localhost:8081'
