param(
    [switch]$SkipGradle
)

$ErrorActionPreference = "Stop"
$project = Split-Path -Parent $PSScriptRoot
$coordinateFile = Join-Path $project 'app/build/reports/dependencies/runtime-maven.txt'

if (-not $SkipGradle) {
    Push-Location $project
    try {
        & .\gradlew.bat :app:writeRuntimeCoordinates --console=plain
        if ($LASTEXITCODE -ne 0) { throw "Gradle: $LASTEXITCODE" }
    } finally {
        Pop-Location
    }
}

$coordinates = @(Get-Content -LiteralPath $coordinateFile | Where-Object { $_ -match '^[^:]+:[^:]+:[^:]+$' })
if ($coordinates.Count -eq 0) { throw 'Gradle did not report Maven coordinates.' }
$queries = @(
    foreach ($coordinate in $coordinates) {
        $group, $module, $version = $coordinate -split ':', 3
        @{ package = @{ name = "${group}:${module}"; ecosystem = 'Maven' }; version = $version }
    }
)
$payload = @{ queries = $queries } | ConvertTo-Json -Depth 5 -Compress
$response = Invoke-RestMethod -Uri 'https://api.osv.dev/v1/querybatch' -Method Post -ContentType 'application/json' -Body $payload -TimeoutSec 60
if ($response.results.Count -ne $coordinates.Count) { throw 'Incomplete OSV batch response.' }

$advisories = @(
    for ($index = 0; $index -lt $coordinates.Count; $index++) {
        $item = $response.results[$index]
        if ($item.next_page_token) { throw "OSV response paginated for $($coordinates[$index])." }
        foreach ($entry in $item.vulns) {
            [pscustomobject]@{ Package = $coordinates[$index]; Advisory = $entry.id }
        }
    }
)
Write-Output "Maven components: $($coordinates.Count). OSV matches: $($advisories.Count)."
if ($advisories.Count -gt 0) {
    $advisories | Format-Table -AutoSize
    exit 1
}
