#requires -Version 5.1
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem

function Test-PackageCurrent($Path, $Files) {
    if (-not (Test-Path -LiteralPath $Path -PathType Leaf)) { return $false }
    try {
        $archive = [IO.Compression.ZipFile]::OpenRead($Path)
        try {
            if ($archive.Entries.Count -ne $Files.Count) { return $false }
            foreach ($file in $Files.GetEnumerator()) {
                $entry = $archive.GetEntry($file.Key)
                if ($null -eq $entry) { return $false }
                $stream = $entry.Open()
                try { $packedHash = (Get-FileHash -InputStream $stream).Hash }
                finally { $stream.Dispose() }
                if ($packedHash -ne (Get-FileHash -LiteralPath $file.Value).Hash) { return $false }
            }
            return $true
        } finally { $archive.Dispose() }
    } catch [IO.InvalidDataException] { return $false }
}

$repoRoot = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
$imported = Join-Path $repoRoot 'ruoyi-admin-main/apps/web-antd/src/views/skill/prospectus/imported'
foreach ($code in @('draft-cn-bond-chapter-six', 'draft-cn-bond-chapter-seven-debt')) {
    $folder = Join-Path $imported $code
    $dimension = Join-Path $folder 'dimension.json'
    $metadata = Get-Content -LiteralPath $dimension -Raw -Encoding UTF8 | ConvertFrom-Json
    if ($metadata.skill_name -ne $code) { throw "Incorrect skill identifier in $dimension" }
    $entries = [ordered]@{
        'SKILL.md' = Join-Path $folder 'SKILL.md'
        'references/dimension.json' = $dimension
    }
    foreach ($resource in $metadata.resources) {
        if ($resource -notmatch '^(agents|references|scripts)/[a-z0-9_.-]+\.(md|py|yaml)$') {
            throw "Invalid resource path in ${code}: $resource"
        }
        $entries[$resource] = Join-Path $folder $resource
    }
    foreach ($file in $entries.Values) {
        if (-not (Test-Path -LiteralPath $file -PathType Leaf)) { throw "Skill source missing: $file" }
    }
    $target = Join-Path $folder 'skill.zip'
    if (Test-PackageCurrent $target $entries) { continue }
    $temporary = Join-Path $folder ('skill-' + [Guid]::NewGuid().ToString('N') + '.tmp')
    try {
        $zip = [IO.Compression.ZipFile]::Open($temporary, [IO.Compression.ZipArchiveMode]::Create)
        try {
            foreach ($entry in $entries.GetEnumerator()) {
                $added = $zip.CreateEntry($entry.Key, [IO.Compression.CompressionLevel]::Optimal)
                $added.LastWriteTime = [DateTimeOffset]::new(2026, 1, 1, 0, 0, 0, [TimeSpan]::Zero)
                $source = [IO.File]::OpenRead($entry.Value)
                try {
                    $output = $added.Open()
                    try { $source.CopyTo($output) }
                    finally { $output.Dispose() }
                } finally { $source.Dispose() }
            }
        } finally { $zip.Dispose() }
        if (Test-Path -LiteralPath $target) {
            $backup = $temporary + '.previous'
            [IO.File]::Replace($temporary, $target, $backup)
            Remove-Item -LiteralPath $backup
        }
        else { [IO.File]::Move($temporary, $target) }
        Write-Host "Packed $code ($($entries.Count) files)"
    } finally {
        if (Test-Path -LiteralPath $temporary) { Remove-Item -LiteralPath $temporary }
    }
}
