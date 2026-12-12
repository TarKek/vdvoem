param(
    [Parameter(Mandatory=$true)][ValidatePattern('^[1-9][0-9]*$')][string]$IosRun,
    [ValidatePattern('^[1-9][0-9]*$')][string]$IosRunAttempt = '1',
    [Parameter(Mandatory=$true)][ValidatePattern('^[1-9][0-9]*$')][string]$BackendRun,
    [ValidatePattern('^[1-9][0-9]*$')][string]$BackendRunAttempt = '1',
    [Parameter(Mandatory=$true)][ValidatePattern('^[A-Za-z0-9-]{1,48}$')][string]$Marker,
    [Parameter(Mandatory=$true)][string]$DeviceId,
    [Parameter(Mandatory=$true)][string]$Adb
)

$ErrorActionPreference = 'Stop'
$repository = 'TarKek/vdvoem'
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$evidence = Join-Path $repoRoot "build/kmp/sync-e2e-$Marker"
$deadline = (Get-Date).ToUniversalTime().AddMinutes(85)
$uuidPattern = '\A[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}\z'

function Assert-Deadline([datetime]$limit, [string]$message) {
    if ((Get-Date).ToUniversalTime() -ge $limit) { throw $message }
}

function Test-True($value) {
    return ($value -is [bool] -and $value -eq $true)
}

function Invoke-Gh([string[]]$arguments) {
    # In Windows PowerShell 5 native stderr becomes ErrorRecord. Capture it with
    # Continue locally, and never mix it into JSON or expose signed URLs/tokens.
    $ErrorActionPreference = 'Continue'
    try {
        $output = @(& gh @arguments 2>&1)
        $exitCode = $LASTEXITCODE
    } catch { throw 'GitHub CLI invocation failed' }
    return [pscustomobject]@{
        ExitCode = $exitCode
        Text = (@($output | Where-Object { $_ -is [string] }) -join "`n")
    }
}

function Read-GhJson([string]$apiPath) {
    for ($attempt = 0; $attempt -lt 3; $attempt++) {
        Assert-Deadline $deadline 'GitHub evidence deadline exceeded'
        $result = Invoke-Gh @('api', '--method', 'GET', $apiPath)
        if ($result.ExitCode -eq 0) {
            try {
                $value = ConvertFrom-Json -InputObject $result.Text -ErrorAction Stop
                if ($value -is [pscustomobject]) { return $value }
            } catch {}
        }
        if ($attempt -lt 2) { Start-Sleep -Seconds 2 }
    }
    throw 'Cannot read GitHub workflow evidence after three attempts'
}

function Read-Run([string]$runId, [string]$runAttempt, [string]$workflow, [string]$commit = '') {
    # Cancellation targets the latest attempt. Check it as well as the immutable
    # attempt endpoint, including on every poll and after artifact downloads.
    $latest = Read-GhJson "repos/$repository/actions/runs/$runId"
    $fixed = Read-GhJson "repos/$repository/actions/runs/$runId/attempts/$runAttempt"
    $workflowPathPattern = '\A' + [regex]::Escape($workflow) + '(?:@refs/(?:heads|tags)/[A-Za-z0-9._/-]+)?\z'
    foreach ($state in @($latest, $fixed)) {
        if (([string]$state.id) -cne $runId -or ([string]$state.run_attempt) -cne $runAttempt -or
            $state.path -cnotmatch $workflowPathPattern -or $state.head_sha -cnotmatch '\A[0-9a-f]{40}\z' -or
            ($commit -and $state.head_sha -cne $commit) -or
            $state.status -cnotin @('queued', 'waiting', 'pending', 'requested', 'in_progress', 'completed')) {
            throw 'Workflow run, attempt or commit identity changed'
        }
    }
    if ($latest.head_sha -cne $fixed.head_sha) { throw 'Workflow attempt commit differs from the current run' }
    return $fixed
}

function Find-Artifact([string]$runId, [string]$name, [string]$commit) {
    $foundArtifacts = @()
    # The run endpoint lists artifacts from all attempts. Names contain the exact
    # attempt; fetch every page rather than assuming it appears among the first 30.
    for ($page = 1; ; $page++) {
        $listing = Read-GhJson "repos/$repository/actions/runs/$runId/artifacts?per_page=100&page=$page"
        if ($null -eq $listing.artifacts -or $listing.artifacts -isnot [array]) {
            throw 'Invalid GitHub artifact listing'
        }
        $items = @($listing.artifacts)
        $foundArtifacts += @($items | Where-Object { $_.name -ceq $name })
        if ($items.Count -lt 100) { break }
    }
    if ($foundArtifacts.Count -gt 1) { throw 'Ambiguous evidence artifact name' }
    if ($foundArtifacts.Count -eq 0) { return $null }
    $artifact = $foundArtifacts[0]
    if ($artifact.expired -isnot [bool] -or $artifact.expired -or
        ([string]$artifact.id) -cnotmatch '\A[1-9][0-9]*\z' -or
        ([string]$artifact.workflow_run.id) -cne $runId -or $artifact.workflow_run.head_sha -cne $commit) {
        throw 'Evidence artifact is expired or belongs to a different run or commit'
    }
    return $artifact
}

function Download-Artifact([string]$runId, $artifact, [string]$commit, [string]$destination) {
    if ($null -eq $artifact) { throw 'Required evidence artifact is missing' }
    # Each invocation has an empty destination; old evidence can never satisfy it.
    New-Item -ItemType Directory -Path $destination | Out-Null
    $result = Invoke-Gh @('run', 'download', $runId, '--repo', $repository, '--name', $artifact.name, '--dir', $destination)
    if ($result.ExitCode -ne 0) { throw 'Cannot download required evidence artifact' }
    $after = Find-Artifact $runId $artifact.name $commit
    if ($null -eq $after -or $after.id -ne $artifact.id) { throw 'Evidence artifact changed during download' }
}

function Read-OneJson([string]$directory, [string]$filename) {
    $files = @(Get-ChildItem -Recurse $directory -Filter $filename -File)
    if ($files.Count -ne 1) { throw "Expected exactly one $filename" }
    try { $value = Get-Content -Raw $files[0].FullName | ConvertFrom-Json } catch { throw "Invalid $filename" }
    if ($value -isnot [pscustomobject]) { throw "Expected a JSON object in $filename" }
    return $value
}

function Invoke-AndroidPhase([string]$phase) {
    $ErrorActionPreference = 'Continue'
    try {
        $output = @(& powershell.exe -NoProfile -ExecutionPolicy Bypass -File (Join-Path $PSScriptRoot 'android-sync-e2e.ps1') `
            -Phase $phase -Marker $Marker -DeviceId $DeviceId -Adb $Adb 2>&1)
        $exitCode = $LASTEXITCODE
    } catch { throw "Android $phase invocation failed" }
    if ($exitCode -ne 0) { throw "Android $phase failed; inspect the local Android evidence" }
}

function Assert-AndroidReceipt($report, $online, [bool]$relaunch) {
    if ($report.marker -cne $Marker -or $report.backend -cne $android.backend -or
        -not (Test-True $report.androidPublished) -or -not (Test-True $report.iosReceived) -or
        $report.pairId -cne $online.pairId -or $report.androidEventId -cne $online.androidEventId -or
        $report.iosEventId -cne $online.iosEventId -or ($relaunch -and -not (Test-True $report.androidRelaunchVerified))) {
        throw 'Android receipt does not confirm the exact marker, backend, pair and event UUIDs'
    }
}

function Assert-BackendOffline([string]$url) {
    $consecutive = 0
    for ($probe = 0; $probe -lt 20; $probe++) {
        Assert-Deadline $deadline 'Backend health deadline exceeded'
        $available = $false
        try {
            $response = Invoke-WebRequest -UseBasicParsing -TimeoutSec 5 -Uri "$url/health"
            $available = $response.StatusCode -eq 200
        } catch {
            # HTTP status errors are still proof that the transport reached a
            # server; only connection/DNS/timeout failures count as unavailable.
            if ($_.Exception.Response) { $available = $true }
        }
        if ($available) { $consecutive = 0 } else { $consecutive++ }
        if ($consecutive -ge 3) { return }
        Start-Sleep -Seconds 3
    }
    throw 'Disposable backend is still available after teardown'
}

$android = Read-OneJson $evidence 'android-publish.json'
if ($android.marker -cne $Marker -or -not (Test-True $android.androidPublished) -or
    $android.pairId -cnotmatch $uuidPattern -or $android.androidEventId -cnotmatch $uuidPattern -or
    $android.backend -cnotmatch '\Ahttps://(?:[a-z0-9]+(?:-[a-z0-9]+)*\.trycloudflare\.com|[a-z0-9]+\.app\.lhr\.life)\z') {
    throw 'Android publish evidence is incomplete or invalid'
}
$downloads = Join-Path $evidence ("finish-" + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $downloads | Out-Null
$backendWorkflow = '.github/workflows/backend-e2e.yml'
$iosWorkflow = '.github/workflows/ios-sync-e2e.yml'
$backendState = Read-Run $BackendRun $BackendRunAttempt $backendWorkflow
$backendCommit = $backendState.head_sha
if ($backendState.status -cne 'in_progress') { throw 'Disposable backend is not running' }
$backendArtifact = Find-Artifact $BackendRun "backend-e2e-endpoint-$BackendRun-$BackendRunAttempt" $backendCommit
$backendDirectory = Join-Path $downloads 'backend'
Download-Artifact $BackendRun $backendArtifact $backendCommit $backendDirectory
$endpoint = Read-OneJson $backendDirectory 'endpoint.json'
if (-not (Test-True $endpoint.disposable) -or ([string]$endpoint.runId) -cne $BackendRun -or
    ([string]$endpoint.runAttempt) -cne $BackendRunAttempt -or $endpoint.baseUrl -cne $android.backend -or
    $endpoint.commit -cne $backendCommit) {
    throw 'Backend identity does not match the published Android pair'
}
$iosState = Read-Run $IosRun $IosRunAttempt $iosWorkflow
$iosCommit = $iosState.head_sha
$sha = [System.Security.Cryptography.SHA256]::Create()
try {
    $urlDigest = ([BitConverter]::ToString($sha.ComputeHash([Text.Encoding]::UTF8.GetBytes($android.backend)))).Replace('-', '').ToLowerInvariant()
} finally { $sha.Dispose() }

$onlineName = "ios-sync-e2e-online-$IosRun-$IosRunAttempt"
$onlineDirectory = Join-Path $downloads 'ios-online'
while ($true) {
    Assert-Deadline $deadline 'iOS online milestone deadline exceeded'
    $state = Read-Run $IosRun $IosRunAttempt $iosWorkflow $iosCommit
    if ($state.status -ceq 'completed') { throw 'iOS finished before the required online milestone was consumed' }
    $onlineArtifact = Find-Artifact $IosRun $onlineName $iosCommit
    if ($null -ne $onlineArtifact -and $state.status -ceq 'in_progress') { break }
    Start-Sleep -Seconds 15
}
Download-Artifact $IosRun $onlineArtifact $iosCommit $onlineDirectory
$online = Read-OneJson $onlineDirectory 'online-ready.json'
if ($online.schemaVersion -isnot [int] -or $online.schemaVersion -ne 1 -or $online.phase -cne 'online_ready' -or
    ([string]$online.iosRunId) -cne $IosRun -or ([string]$online.iosRunAttempt) -cne $IosRunAttempt -or
    $online.iosCommit -cne $iosCommit -or $online.marker -cne $Marker -or
    -not (Test-True $online.passed) -or
    ([string]$online.backendRunId) -cne $BackendRun -or ([string]$online.backendRunAttempt) -cne $BackendRunAttempt -or
    $online.backendUrlSha256 -cne $urlDigest -or -not (Test-True $online.databaseOnline.passed) -or
    $online.onlineXctest -cne 'passed' -or $online.pairId -cne $android.pairId -or
    $online.androidEventId -cne $android.androidEventId -or $online.iosEventId -cnotmatch $uuidPattern -or
    $online.iosEventId -ceq $online.androidEventId -or
    $online.onlineMarkers -isnot [pscustomobject] -or
    @($online.onlineMarkers.PSObject.Properties | Where-Object { $_.Value -isnot [bool] -or -not $_.Value }).Count -ne 0 -or
    @($online.onlineMarkers.PSObject.Properties).Count -ne 6) {
    throw 'iOS online milestone does not match this Android pair and backend'
}
$state = Read-Run $IosRun $IosRunAttempt $iosWorkflow $iosCommit
if ($state.status -cne 'in_progress') { throw 'iOS is no longer running at the online milestone' }
Invoke-AndroidPhase 'receive'
$received = Read-OneJson $evidence 'android-receive.json'
Assert-AndroidReceipt $received $online $false

# Both peers must have completed the online exchange before teardown. Refresh the
# identities immediately before the only destructive operation in this script.
$state = Read-Run $IosRun $IosRunAttempt $iosWorkflow $iosCommit
if ($state.status -cne 'in_progress') { throw 'iOS stopped before the coordinated cancellation' }
$backendState = Read-Run $BackendRun $BackendRunAttempt $backendWorkflow $backendCommit
if ($backendState.status -cne 'in_progress') { throw 'Backend stopped before the coordinated cancellation' }
Assert-Deadline $deadline 'Backend cancellation deadline exceeded'
$cancel = Invoke-Gh @('run', 'cancel', $BackendRun, '--repo', $repository)
if ($cancel.ExitCode -ne 0) { throw 'Could not request disposable backend teardown' }
$teardownDeadline = (Get-Date).ToUniversalTime().AddMinutes(5)
if ($teardownDeadline -gt $deadline) { $teardownDeadline = $deadline }
do {
    Assert-Deadline $teardownDeadline 'Backend teardown deadline exceeded'
    $backendState = Read-Run $BackendRun $BackendRunAttempt $backendWorkflow $backendCommit
    if ($backendState.status -cne 'completed') { Start-Sleep -Seconds 5 }
} while ($backendState.status -cne 'completed')
if ($backendState.conclusion -cne 'cancelled') { throw 'Unexpected disposable backend teardown result' }
Assert-BackendOffline $android.backend
Invoke-AndroidPhase 'persisted'
$persisted = Read-OneJson $evidence 'android-persisted.json'
Assert-AndroidReceipt $persisted $online $true

do {
    Assert-Deadline $deadline 'iOS final evidence deadline exceeded'
    $state = Read-Run $IosRun $IosRunAttempt $iosWorkflow $iosCommit
    if ($state.status -cne 'completed') { Start-Sleep -Seconds 15 }
} while ($state.status -cne 'completed')
if ($state.conclusion -cne 'success') { throw 'iOS offline verification did not succeed' }
$finalArtifact = Find-Artifact $IosRun "ios-sync-e2e-x86_64-$IosRun-$IosRunAttempt" $iosCommit
$finalDirectory = Join-Path $downloads 'ios-final'
Download-Artifact $IosRun $finalArtifact $iosCommit $finalDirectory
$state = Read-Run $IosRun $IosRunAttempt $iosWorkflow $iosCommit
if ($state.status -cne 'completed' -or $state.conclusion -cne 'success') { throw 'iOS final workflow state changed' }
$scope = Read-OneJson $finalDirectory 'scope.json'
if ($scope.result -cne 'passed_ios_leg' -or $scope.marker -cne $Marker -or
    -not (Test-True $scope.relaunch_offline) -or -not (Test-True $scope.local_database.passed) -or
    -not (Test-True $scope.database_handoff.passed) -or
    -not (Test-True $scope.database_handoff.sameDataContainer) -or
    -not (Test-True $scope.database_handoff.uuidEqual) -or
    -not (Test-True $scope.database_handoff.privacyEqual)) {
    throw 'Final iOS scope does not confirm offline persistence and privacy'
}
foreach ($check in @('both_events_same_pair', 'shared_diary_received', 'shared_reminder_received',
    'private_reminder_absent', 'surprise_wish_absent', 'surprise_gift_absent', 'task_tombstone_received')) {
    if (-not (Test-True $scope.local_database.checks.$check.passed)) { throw 'Final iOS database check is incomplete' }
}
$databaseIds = @($scope.local_database.checks.both_events_same_pair.ids)
if ($databaseIds.Count -ne 2 -or $databaseIds -cnotcontains $online.androidEventId -or
    $databaseIds -cnotcontains $online.iosEventId) { throw 'Final iOS database event UUIDs differ from the online exchange' }
@{
    result = 'passed_android_ios_exchange_and_both_offline_relaunches'
    marker = $Marker; iosRun = $IosRun; iosRunAttempt = $IosRunAttempt
    iosCommit = $iosCommit; backendRun = $BackendRun; backendRunAttempt = $BackendRunAttempt
    backendCommit = $backendCommit; backendFinalConclusion = $backendState.conclusion
    pairId = $online.pairId; androidEventId = $online.androidEventId; iosEventId = $online.iosEventId
    eventIdsMatch = $true; iosDatabasePrivacy = $true; androidReceive = $true
    androidOfflinePersistence = $true; iosOfflineRelaunch = $true
    physicalIphone = 'not_run'; lwwAndTimeoutAcceptance = 'not_run'
} | ConvertTo-Json | Set-Content -Encoding utf8 (Join-Path $evidence 'cross-platform-result.json')
Write-Output 'Android/iOS exchange, privacy and both offline relaunches: PASS'
