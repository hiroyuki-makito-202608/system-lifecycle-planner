$ErrorActionPreference = 'Stop'
$hookInput = [Console]::In.ReadToEnd() | ConvertFrom-Json
$projectRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
Set-Location $projectRoot

$ErrorActionPreference = 'Continue'
$changedFiles = @(& git diff --name-only HEAD 2>$null)
$diffExitCode = $LASTEXITCODE
$changedFiles += @(& git ls-files --others --exclude-standard 2>$null)
$untrackedExitCode = $LASTEXITCODE
$ErrorActionPreference = 'Stop'
if ($diffExitCode -ne 0 -or $untrackedExitCode -ne 0) {
    throw "Could not inspect changed files (diff: $diffExitCode, untracked: $untrackedExitCode)."
}
$hasJavaChanges = @($changedFiles | Where-Object { $_ -match '^(src/main|src/test)/.*\.java$|^pom\.xml$|^\.mvn/' }).Count -gt 0

$message = 'Run verification for Java or build configuration changes.'
if ($hasJavaChanges -and $hookInput.stop_hook_active -ne $true) {
    $results = @()
    $goals = @('test', 'verify')
    foreach ($goal in $goals) {
        $output = @(& (Join-Path $projectRoot 'mvnw.cmd') $goal 2>&1)
        $exitCode = $LASTEXITCODE
        $results += "mvnw.cmd $goal : exit $exitCode"
        if ($exitCode -ne 0) {
            $results += ($output | Select-Object -Last 15 | ForEach-Object { [string]$_ })
            $message = "Automated verification failed. Review the log and fix the issue.`n" + ($results -join "`n")
            break
        }
        $results += ($output | Select-String -Pattern 'BUILD SUCCESS|Tests run:' | ForEach-Object { [string]$_.Line })
    }
    if ($exitCode -eq 0) {
        $message = "Automated verification succeeded. Include the result in the final report.`n" + ($results -join "`n")
    }
} elseif ($hookInput.stop_hook_active -eq $true) {
    $message = 'Stop hook already continued once. Do not repeat verification; review the prior result and report it.'
}

$tracePath = Join-Path $projectRoot 'target/stop-hook-runs.log'
Add-Content -Path $tracePath -Value ((Get-Date -Format 'yyyy-MM-dd HH:mm:ss') + ' ' + ($message -split "`n")[0])

@{
    hookSpecificOutput = @{
        hookEventName = 'Stop'
        additionalContext = $message
    }
} | ConvertTo-Json -Compress
exit 0
