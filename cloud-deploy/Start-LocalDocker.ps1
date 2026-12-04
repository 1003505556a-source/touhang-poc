#requires -Version 5.1
[CmdletBinding()]
param(
    [ValidateSet('Start', 'Init', 'Config', 'Status', 'Logs', 'Stop')]
    [string] $Action = 'Start',
    [ValidateSet('mysql', 'redis', 'minio', 'weaviate', 'financial-agent', 'backend', 'admin-web', 'user-web')]
    [string[]] $Service,
    [switch] $Follow,
    [switch] $Build,
    [switch] $SkipBuild,
    [ValidateRange(60, 3600)]
    [int] $WaitSeconds = 900
)

$ErrorActionPreference = 'Stop'
if ($Build -and $SkipBuild) { throw 'Choose either -Build or -SkipBuild.' }
if (-not $env:TEMP -or -not (Test-Path -LiteralPath $env:TEMP -PathType Container) -or
    -not $env:TMP -or -not (Test-Path -LiteralPath $env:TMP -PathType Container)) {
    $dockerTemp = Join-Path $env:LOCALAPPDATA 'Temp'
    New-Item -ItemType Directory -Path $dockerTemp -Force | Out-Null
    $env:TEMP = $dockerTemp
    $env:TMP = $dockerTemp
}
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

function Test-DockerEngine {
    # Query the server so a stopped Docker Desktop does not pass on client version alone.
    $operatingSystem = & $docker version --format '{{.Server.Os}}' 2>$null
    return $LASTEXITCODE -eq 0 -and "$operatingSystem".Trim() -eq 'linux'
}

function Start-DockerEngine {
    foreach ($candidate in @(
        "$env:LOCALAPPDATA\Programs\DockerDesktop\Docker Desktop.exe",
        "$env:ProgramFiles\Docker\Docker\Docker Desktop.exe"
    )) {
        if (Test-Path -LiteralPath $candidate -PathType Leaf) {
            if (-not (Get-Process -Name 'Docker Desktop' -ErrorAction SilentlyContinue)) {
                Start-Process -FilePath $candidate -WindowStyle Hidden
            }
            Write-Host 'Waiting for the Docker Desktop Linux engine...'
            $until = (Get-Date).AddSeconds(120)
            do {
                Start-Sleep -Seconds 3
                if (Test-DockerEngine) { return }
            } while ((Get-Date) -lt $until)
            break
        }
    }
    throw 'The Docker Linux engine is unavailable. Check Docker Desktop and wait for it to be ready.'
}

function Invoke-Compose {
    param([Parameter(Mandatory)][string[]] $ComposeCommand)
    & $docker @composeArgs @ComposeCommand
    if ($LASTEXITCODE -ne 0) {
        throw "Docker Compose '$($ComposeCommand -join ' ')' failed with exit code $LASTEXITCODE."
    }
}

function Assert-FrontendsReady {
    foreach ($url in @('http://127.0.0.1:5666/', 'http://127.0.0.1:5137/', 'http://127.0.0.1:5666/api/auth/code')) {
        $ready = $false
        for ($attempt = 0; $attempt -lt 8; $attempt++) {
            $response = & curl.exe --noproxy '*' --fail --silent --max-time 3 $url
            if ($LASTEXITCODE -eq 0 -and ($response -join '').Trim().Length -gt 0) { $ready = $true; break }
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

if (-not (Test-DockerEngine)) {
    if ($Action -eq 'Start') { Start-DockerEngine }
    else { throw 'The Docker Linux engine is unavailable. Run the script with -Action Start to open Docker Desktop.' }
}

switch ($Action) {
    'Start' {
        & (Join-Path $PSScriptRoot 'scripts/Sync-ProspectusSkillPackages.ps1')
        try {
            if (-not $SkipBuild) {
                foreach ($component in @('financial-agent', 'backend', 'admin-web', 'user-web')) {
                    $image = & $docker image ls --quiet "ruoyi-ai-local-${component}:latest"
                    if ($LASTEXITCODE -ne 0) { throw "Could not inspect the $component image." }
                    if (-not $image -or ($Build -and (-not $Service -or $component -in $Service))) {
                        Invoke-Compose -ComposeCommand @('build', $component)
                    }
                }
            }
            Invoke-Compose -ComposeCommand @('up', '-d', '--no-build', '--wait', '--wait-timeout', "$WaitSeconds")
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
        Write-Host 'MinIO      http://127.0.0.1:19090'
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
