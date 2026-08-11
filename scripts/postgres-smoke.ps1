param(
    [int]$Port = 8081,
    [string]$WriteToken = "postgres-smoke-token",
    [string]$PostgresPassword = "agentflow-local-password",
    [switch]$SkipBuild
)

$ErrorActionPreference = "Stop"
$compose = "compose.postgres.yaml"
$baseUrl = "http://127.0.0.1:$Port"
$env:AGENTFLOW_POSTGRES_PORT = "$Port"
$env:AGENTFLOW_WRITE_TOKEN = $WriteToken
$env:AGENTFLOW_POSTGRES_PASSWORD = $PostgresPassword

if (-not $SkipBuild) {
    & mvn -q -DskipTests package
    if ($LASTEXITCODE -ne 0) { throw "Maven package failed" }
}

& docker compose -f $compose up -d --build
if ($LASTEXITCODE -ne 0) { throw "PostgreSQL Compose startup failed" }

function Wait-Healthy {
    $deadline = (Get-Date).AddSeconds(60)
    do {
        try { $health = Invoke-RestMethod "$baseUrl/actuator/health" -TimeoutSec 2 }
        catch { $health = $null }
        if (-not $health) { Start-Sleep -Milliseconds 500 }
    } while (-not $health -and (Get-Date) -lt $deadline)
    if (-not $health -or $health.status -ne "UP") { throw "Runtime health check timed out" }
}

function Read-Evidence([string]$TaskId) {
    $task = Invoke-RestMethod "$baseUrl/api/v1/tasks/$TaskId"
    $steps = Invoke-RestMethod "$baseUrl/api/v1/tasks/$TaskId/steps"
    $calls = Invoke-RestMethod "$baseUrl/api/v1/tasks/$TaskId/model-calls"
    [pscustomobject]@{
        TaskId = $task.taskId
        Status = $task.status
        CurrentStep = $task.currentStep
        StepCount = ($steps | Measure-Object).Count
        ModelCallCount = ($calls | Measure-Object).Count
    }
}

Wait-Healthy
$weatherGoal = -join ([char[]](0x67E5,0x8BE2,0x676D,0x5DDE,0x5929,0x6C14,0x5E76,0x7ED9,0x51FA,0x51FA,0x884C,0x5EFA,0x8BAE))
$payload = @{
    requestId = "postgres-smoke-$([DateTimeOffset]::UtcNow.ToUnixTimeMilliseconds())"
    userId = "postgres-smoke"
    goal = "$weatherGoal 17 * 23"
    maxSteps = 4
    timeoutSeconds = 60
} | ConvertTo-Json
$created = Invoke-RestMethod -Method Post -Uri "$baseUrl/api/v1/tasks" `
    -Headers @{"X-Agentflow-Token" = $WriteToken} `
    -ContentType "application/json; charset=utf-8" -Body $payload

$deadline = (Get-Date).AddSeconds(30)
do {
    $task = Invoke-RestMethod "$baseUrl/api/v1/tasks/$($created.taskId)"
    if ($task.status -in @("SUCCEEDED", "FAILED", "CANCELLED")) { break }
    Start-Sleep -Milliseconds 100
} while ((Get-Date) -lt $deadline)

$before = Read-Evidence $created.taskId
if ($before.Status -ne "SUCCEEDED" -or $before.StepCount -ne 2 -or $before.ModelCallCount -ne 3) {
    throw "Unexpected pre-recreate evidence: $($before | ConvertTo-Json -Compress)"
}

$dbStartedBefore = & docker inspect agentflow-runtime-postgres-postgres-1 --format "{{.State.StartedAt}}"
& docker compose -f $compose up -d --force-recreate --no-deps agentflow-runtime
if ($LASTEXITCODE -ne 0) { throw "Application container recreation failed" }
Wait-Healthy

$after = Read-Evidence $created.taskId
$dbStartedAfter = & docker inspect agentflow-runtime-postgres-postgres-1 --format "{{.State.StartedAt}}"
if ($after -ne $null -and ($after.Status -ne "SUCCEEDED" -or $after.StepCount -ne 2 `
        -or $after.ModelCallCount -ne 3 -or $dbStartedBefore -ne $dbStartedAfter)) {
    throw "PostgreSQL persistence verification failed"
}

[pscustomobject]@{
    Result = "PASSED"
    TaskId = $after.TaskId
    Status = $after.Status
    StepsAfterRecreate = $after.StepCount
    ModelCallsAfterRecreate = $after.ModelCallCount
    DatabaseStartedAt = $dbStartedAfter
}

Write-Host "Containers remain running. 'docker compose -f compose.postgres.yaml down' stops them and preserves the named volume."
