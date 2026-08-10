param(
    [string]$Image = "agentflow-runtime:0.2.0",
    [int]$Port = 18080
)

$ErrorActionPreference = "Stop"
$suffix = [Guid]::NewGuid().ToString("N").Substring(0, 10)
$container = "agentflow-restart-$suffix"
$volume = "agentflow-restart-data-$suffix"
$baseUrl = "http://localhost:$Port"
$token = "restart-test-token-$suffix"

function Wait-Health {
    param([int]$TimeoutSeconds = 45)
    $deadline = (Get-Date).AddSeconds($TimeoutSeconds)
    while ((Get-Date) -lt $deadline) {
        try {
            $health = Invoke-RestMethod "$baseUrl/actuator/health" -TimeoutSec 2
            if ($health.status -eq "UP") { return }
        } catch { Start-Sleep -Milliseconds 500 }
    }
    throw "Runtime did not become healthy within $TimeoutSeconds seconds"
}

function Start-Runtime {
    param([int]$MockDelayMs)
    docker run -d --name $container --read-only --tmpfs /tmp:size=64m `
        -p "${Port}:8080" -v "${volume}:/data" `
        -e SPRING_PROFILES_ACTIVE=prod `
        -e AGENTFLOW_MODEL_PROVIDER=mock `
        -e AGENTFLOW_MODEL_MOCK_DELAY_MS=$MockDelayMs `
        -e AGENTFLOW_WRITE_TOKEN=$token $Image | Out-Null
    Wait-Health
}

try {
    docker volume create $volume | Out-Null
    Start-Runtime -MockDelayMs 15000

    $requestId = "restart-$suffix"
    $body = @{
        requestId = $requestId
        userId = "restart-verifier"
        goal = "calculate 17 * 23"
        timeoutSeconds = 120
    } | ConvertTo-Json
    $created = Invoke-RestMethod "$baseUrl/api/v1/tasks" -Method Post `
        -Headers @{ "X-AgentFlow-Token" = $token } -ContentType "application/json" -Body $body

    $deadline = (Get-Date).AddSeconds(15)
    do {
        $beforeCrash = Invoke-RestMethod "$baseUrl/api/v1/tasks/$($created.taskId)"
        if ($beforeCrash.status -eq "WAITING_MODEL") { break }
        Start-Sleep -Milliseconds 200
    } while ((Get-Date) -lt $deadline)
    if ($beforeCrash.status -ne "WAITING_MODEL") {
        throw "Task never entered WAITING_MODEL; latest=$($beforeCrash.status)"
    }

    docker kill $container | Out-Null
    docker rm $container | Out-Null
    Start-Runtime -MockDelayMs 0

    $deadline = (Get-Date).AddSeconds(30)
    do {
        $afterRestart = Invoke-RestMethod "$baseUrl/api/v1/tasks/$($created.taskId)"
        if ($afterRestart.status -eq "SUCCEEDED") { break }
        Start-Sleep -Milliseconds 250
    } while ((Get-Date) -lt $deadline)
    if ($afterRestart.status -ne "SUCCEEDED") {
        throw "Recovered task did not succeed; latest=$($afterRestart.status)"
    }

    $outbox = Invoke-RestMethod "$baseUrl/api/v1/runtime/outbox"
    if ($outbox.consumedEvents -lt 2) {
        throw "Expected initial and recovery events to be consumed; actual=$($outbox.consumedEvents)"
    }
    [pscustomobject]@{
        taskId = $created.taskId
        statusBeforeCrash = $beforeCrash.status
        statusAfterRestart = $afterRestart.status
        consumedEvents = $outbox.consumedEvents
        totalDispatchAttempts = $outbox.totalDispatchAttempts
    } | ConvertTo-Json
} finally {
    docker rm -f $container 2>$null | Out-Null
    docker volume rm $volume 2>$null | Out-Null
}
