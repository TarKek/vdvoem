param(
    [Parameter(Mandatory = $true)]
    [ValidateSet('publish', 'receive', 'persisted')]
    [string]$Phase,
    [Parameter(Mandatory = $true)]
    [ValidatePattern('^[a-zA-Z0-9-]{1,48}$')]
    [string]$Marker,
    [string]$BackendUrl,
    [Parameter(Mandatory = $true)]
    [string]$DeviceId,
    [Parameter(Mandatory = $true)]
    [string]$Adb,
    [switch]$ResumeCreatedPair
)

$ErrorActionPreference = 'Stop'
$disposableUrlPattern = '\Ahttps://(?:[a-z0-9]+(?:-[a-z0-9]+)*\.trycloudflare\.com|[a-z0-9]+\.app\.lhr\.life)\z'
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$evidenceDir = Join-Path $repoRoot "build/kmp/sync-e2e-$Marker"
New-Item -ItemType Directory -Force -Path $evidenceDir | Out-Null

if ($Phase -eq 'publish' -and $BackendUrl -cnotmatch $disposableUrlPattern) {
    throw 'publish requires the disposable Cloudflare or localhost.run root HTTPS URL'
}
if ($ResumeCreatedPair -and $Phase -ne 'publish') { throw 'ResumeCreatedPair is only valid for publish' }

if ($Phase -eq 'persisted') {
    # Application startup schedules a sync itself. Stop the disposable backend first,
    # so a successful read cannot be a fresh download that masks lost local storage.
    $storedReport = & $Adb -s $DeviceId shell run-as app.vdvoem.kmpqa cat "files/ci/sync-e2e-$Marker.json"
    if ($LASTEXITCODE -ne 0) { throw 'Could not read existing E2E endpoint' }
    $storedEvidence = ($storedReport -join "`n") | ConvertFrom-Json
    if ($storedEvidence.backend -cnotmatch $disposableUrlPattern) {
        throw 'Unexpected endpoint in E2E evidence'
    }
    $backendResponded = $false
    try {
        $health = Invoke-WebRequest -UseBasicParsing -TimeoutSec 10 -Uri "$($storedEvidence.backend)/health"
        $backendResponded = $health.StatusCode -eq 200
    } catch {
        # A stopped disposable tunnel returns an HTTP error or refuses the connection.
    }
    if ($backendResponded) { throw 'Stop the disposable backend before the persisted phase' }
    'Backend unavailable before cold relaunch' | Out-File -Encoding utf8 (Join-Path $evidenceDir 'android-offline-precondition.txt')
}

# Each invocation terminates the old process, including before the no-network persistence phase.
& $Adb -s $DeviceId shell am force-stop app.vdvoem.kmpqa
if ($LASTEXITCODE -ne 0) { throw 'Could not stop QA process' }
$instrumentArgs = @('-s', $DeviceId, 'shell', 'am', 'instrument', '-w', '-r',
    '-e', 'class', 'app.vdvoem.ci.SyncE2ETest',
    '-e', 'e2ePhase', $Phase, '-e', 'e2eMarker', $Marker)
if ($Phase -eq 'publish') { $instrumentArgs += @('-e', 'e2eUrl', $BackendUrl) }
if ($ResumeCreatedPair) { $instrumentArgs += @('-e', 'e2eResumeCreatedPair', 'true') }
$instrumentArgs += 'app.vdvoem.kmpqa.test/androidx.test.runner.AndroidJUnitRunner'
$result = & $Adb @instrumentArgs
$instrumentExit = $LASTEXITCODE
$result | Out-File -Encoding utf8 (Join-Path $evidenceDir "android-$Phase.txt")
$result | Write-Output
if ($instrumentExit -ne 0 -or -not ($result -match '^OK \(1 test\)')) {
    throw "Android $Phase failed; inspect evidence before choosing a retry"
}

# The report contains synthetic IDs/invite, never a device token or a vault dump.
$report = & $Adb -s $DeviceId shell run-as app.vdvoem.kmpqa cat "files/ci/sync-e2e-$Marker.json"
if ($LASTEXITCODE -ne 0) { throw 'Could not read the synthetic E2E report' }
$parsed = ($report -join "`n") | ConvertFrom-Json
if ($parsed.marker -ne $Marker) { throw 'Unexpected marker in E2E report' }
$report | Out-File -Encoding utf8 (Join-Path $evidenceDir "android-$Phase.json")
$report | Write-Output
