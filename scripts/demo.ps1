param(
    [string]$BaseUrl = "http://127.0.0.1:8080",
    [string]$WriteToken = $env:AGENTFLOW_WRITE_TOKEN
)

$ErrorActionPreference = "Stop"

function New-AgentTask {
    param(
        [string]$RequestId,
        [string]$PromptVersion,
        [string]$FailureMode = "NONE",
        [string]$Goal
    )

    if ([string]::IsNullOrWhiteSpace($Goal)) {
        $Goal = -join ([char[]](0x67E5,0x8BE2,0x676D,0x5DDE,0x5929,0x6C14,0x5E76,0x7ED9,0x51FA,0x51FA,0x884C,0x5EFA,0x8BAE))
    }
    $payload = @{
        requestId = $RequestId
        userId = "interview-demo"
        goal = $Goal
        maxSteps = 4
        timeoutSeconds = 60
        promptVersion = $PromptVersion
        failureMode = $FailureMode
    } | ConvertTo-Json

    $headers = @{}
    if (-not [string]::IsNullOrWhiteSpace($WriteToken)) {
        $headers["X-Agentflow-Token"] = $WriteToken
    }
    Invoke-RestMethod -Method Post -Uri "$BaseUrl/api/v1/tasks" -Headers $headers `
        -ContentType "application/json; charset=utf-8" -Body $payload
}

function Wait-AgentTask {
    param([string]$TaskId)
    for ($i = 0; $i -lt 100; $i++) {
        $task = Invoke-RestMethod "$BaseUrl/api/v1/tasks/$TaskId"
        if ($task.status -in @("SUCCEEDED", "FAILED", "CANCELLED")) {
            return $task
        }
        Start-Sleep -Milliseconds 100
    }
    throw "Task $TaskId did not finish"
}

function Show-Run {
    param([string]$Label, [object]$Created)
    $task = Wait-AgentTask $Created.taskId
    $steps = Invoke-RestMethod "$BaseUrl/api/v1/tasks/$($task.taskId)/steps"
    $modelCalls = Invoke-RestMethod "$BaseUrl/api/v1/tasks/$($task.taskId)/model-calls"
    $evaluation = Invoke-RestMethod "$BaseUrl/api/v1/tasks/$($task.taskId)/evaluation"
    [pscustomobject]@{
        Demo = $Label
        TaskId = $task.taskId
        Status = $task.status
        Prompt = $task.promptVersion
        Retries = $task.retryCount
        Tools = (@($steps) | ForEach-Object { "$($_.toolName)($($_.status))" }) -join " -> "
        ModelCalls = @($modelCalls).Count
        ModelTokens = (@($modelCalls) | Measure-Object -Property totalTokens -Sum).Sum
        EvaluationPassed = $evaluation.passed
        FailureReasons = $evaluation.failureReasons -join ","
    }
}

$suffix = [DateTimeOffset]::UtcNow.ToUnixTimeMilliseconds()
$v1 = New-AgentTask "demo-v1-$suffix" "travel-agent:1.0.0"
$v2 = New-AgentTask "demo-v2-$suffix" "travel-agent:1.1.0"
$retry = New-AgentTask "demo-retry-$suffix" "travel-agent:1.1.0" "WEATHER_TOOL_FAIL_ONCE"
$weatherGoal = -join ([char[]](0x67E5,0x8BE2,0x676D,0x5DDE,0x5929,0x6C14,0x5E76,0x7ED9,0x51FA,0x51FA,0x884C,0x5EFA,0x8BAE))
$compound = New-AgentTask "demo-compound-$suffix" "travel-agent:1.1.0" "NONE" "$weatherGoal 17 * 23"

Show-Run "Prompt v1 quality failure" $v1
Show-Run "Prompt v2 quality pass" $v2
Show-Run "Temporary failure and retry" $retry
Show-Run "Bounded multi-tool loop" $compound

Write-Host "Bad cases:"
Invoke-RestMethod "$BaseUrl/api/v1/bad-cases" | Format-Table taskId, category, promptVersion
