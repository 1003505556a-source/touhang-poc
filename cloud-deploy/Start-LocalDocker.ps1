#requires -Version 5.1
[CmdletBinding()]
param(
    [ValidateSet('Start', 'Init', 'Config', 'Status', 'Logs', 'Stop')]
    [string] $Action = 'Start',
    [ValidateSet('mysql', 'redis', 'minio', 'weaviate', 'financial-agent', 'backend', 'admin-web', 'user-web')]
    [string[]] $Service,
    [switch] $Follow,
    [switch] $SkipBuild,
    [ValidateRange(60, 3600)]
    [int] $WaitSeconds = 900
)

$ErrorActionPreference = 'Stop'
$envFile = Join-Path $PSScriptRoot '.env.local'
$envExample = Join-Path $PSScriptRoot '.env.example'
$composeArgs = @(
    'compose', '--project-name', 'ruoyi-ai-local', '--project-directory', $PSScriptRoot,
    '--env-file', $envFile, '--parallel', '1',
    '-f', (Join-Path $PSScriptRoot 'docker-compose.yml'),
    '-f', (Join-Path $PSScriptRoot 'compose.local.yml')
)

function New-LocalSecret {
    $bytes = New-Object byte[] 32
    $rng = [Security.Cryptography.RandomNumberGenerator]::Create()
    try { $rng.GetBytes($bytes) }
    finally { $rng.Dispose() }
    return [BitConverter]::ToString($bytes).Replace('-', '').ToLowerInvariant()
}

function Initialize-LocalEnvironment {
    if (Test-Path -LiteralPath $envFile -PathType Leaf) { return }
    $config = [IO.File]::ReadAllText($envExample)
    $settings = @{
        MYSQL_ROOT_PASSWORD = (New-LocalSecret)
        MINIO_ROOT_PASSWORD = (New-LocalSecret)
        INDUSTRY_FUND_OPTION_MCP_TOKEN = (New-LocalSecret)
        MINIO_PUBLIC_URL = 'http://127.0.0.1:9000'
    }
    foreach ($setting in $settings.GetEnumerator()) {
        $config = $config -replace ('(?m)^' + $setting.Key + '=[^\r\n]*'), ($setting.Key + '=' + $setting.Value)
    }
    [IO.File]::WriteAllText($envFile, $config, (New-Object Text.UTF8Encoding($false)))
    Write-Host "Created $envFile"
}

function Find-Docker {
    $command = Get-Command docker.exe -ErrorAction SilentlyContinue
    if ($command) { return $command.Source }
    foreach ($candidate in @(
        "$env:LOCALAPPDATA\Programs\DockerDesktop\resources\bin\docker.exe",
        "$env:ProgramFiles\Docker\Docker\resources\bin\docker.exe"
    )) {
        if (Test-Path -LiteralPath $candidate -PathType Leaf) { return $candidate }
    }
    throw 'Docker CLI not found. Install and start Docker Desktop with the WSL 2 backend. See LOCAL_DOCKER_WINDOWS.md.'
}

function Invoke-Compose {
    param([Parameter(Mandatory)][string[]] $ComposeCommand)
    & $docker @composeArgs @ComposeCommand
    if ($LASTEXITCODE -ne 0) {
        throw "Docker Compose '$($ComposeCommand -join ' ')' failed with exit code $LASTEXITCODE."
    }
}

function Assert-FrontendsReady {
    foreach ($port in @(5666, 5137)) {
        $url = "http://127.0.0.1:$port/"
        $ready = $false
        for ($attempt = 0; $attempt -lt 8; $attempt++) {
            & curl.exe --noproxy '*' --fail --silent --max-time 3 --output NUL $url
            if ($LASTEXITCODE -eq 0) { $ready = $true; break }
            Start-Sleep -Seconds 2
        }
        if (-not $ready) { throw "No successful response from $url. Use -Action Status or -Action Logs." }
    }
}

function Initialize-LocalObjectBucket {
    $initialize = @'
set -eu
mc=$(command -v mc || printf '%s' /opt/bitnami/minio-client/bin/mc)
config=$(mktemp -d)
trap 'rm -rf "$config"' EXIT
"$mc" --config-dir "$config" alias set app http://127.0.0.1:9000 "$MINIO_ROOT_USER" "$MINIO_ROOT_PASSWORD" >/dev/null
"$mc" --config-dir "$config" mb --ignore-existing app/ruoyi >/dev/null
'@
    $encoded = [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes(($initialize -replace "`r`n", "`n")))
    Invoke-Compose -ComposeCommand @('exec', '-T', 'minio', 'sh', '-c', "printf %s $encoded | base64 -d | sh")
}

if ($Action -in @('Init', 'Start')) { Initialize-LocalEnvironment }
if ($Action -eq 'Init') {
    Write-Host "Local configuration: $envFile"
    return
}
if (-not (Test-Path -LiteralPath $envFile -PathType Leaf)) {
    throw 'Run this script with -Action Init first.'
}

$docker = Find-Docker
& $docker compose version
if ($LASTEXITCODE -ne 0) { throw 'Docker Compose v2 is required.' }

if ($Action -in @('Start', 'Config')) {
    Invoke-Compose -ComposeCommand @('config', '--quiet')
}
if ($Action -eq 'Config') {
    Write-Host 'Compose configuration is valid.'
    return
}

$dockerOS = & $docker info --format '{{.OSType}}'
if ($LASTEXITCODE -ne 0 -or "$dockerOS".Trim() -ne 'linux') {
    throw 'The Docker Linux engine is unavailable. Start Docker Desktop and wait for it to be ready.'
}

switch ($Action) {
    'Start' {
        $buildMode = if ($SkipBuild) { '--no-build' } else { '--build' }
        try {
            Invoke-Compose -ComposeCommand @('up', '-d', $buildMode, '--wait', '--wait-timeout', "$WaitSeconds")
            Initialize-LocalObjectBucket
            Assert-FrontendsReady
        } catch {
            & $docker @composeArgs ps -a
            throw
        }
        Invoke-Compose -ComposeCommand @('ps')
        Write-Host 'Admin web  http://127.0.0.1:5666'
        Write-Host 'User web   http://127.0.0.1:5137'
        Write-Host 'Backend    http://127.0.0.1:6039'
        Write-Host 'MinIO      http://127.0.0.1:9090'
    }
    'Status' { Invoke-Compose -ComposeCommand @('ps', '-a') }
    'Logs' {
        $logArgs = @('logs', '--tail', '120')
        if ($Follow) { $logArgs += '--follow' }
        if ($Service) { $logArgs += $Service }
        Invoke-Compose -ComposeCommand $logArgs
    }
    'Stop' { Invoke-Compose -ComposeCommand @('stop') }
}
