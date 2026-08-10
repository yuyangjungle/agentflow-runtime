param(
    [int]$Port = 18086,
    [string]$WriteToken = "qwen-smoke-token",
    [string]$Model = "qwen-plus",
    [string]$BaseUrl = "https://dashscope.aliyuncs.com/compatible-mode/v1",
    [switch]$RequireKey
)

$ErrorActionPreference = "Stop"

if ([string]::IsNullOrWhiteSpace($env:DASHSCOPE_API_KEY)) {
    $message = "SKIPPED: DASHSCOPE_API_KEY is not set; no live Qwen claim was made."
    if ($RequireKey) { throw $message }
    Write-Host $message
    exit 0
}

$jar = Join-Path $PSScriptRoot "..\target\agentflow-runtime.jar"
if (-not (Test-Path -LiteralPath $jar)) {
    throw "Build the application first with: mvn clean package"
}

$stdout = Join-Path $env:TEMP "agentflow-qwen-smoke.out.log"
$stderr = Join-Path $env:TEMP "agentflow-qwen-smoke.err.log"
$process = $null
$previousProvider = $env:AGENTFLOW_MODEL_PROVIDER
$previousModel = $env:DASHSCOPE_MODEL
$previousBaseUrl = $env:DASHSCOPE_BASE_URL
$previousToken = $env:AGENTFLOW_WRITE_TOKEN

try {
    $env:AGENTFLOW_MODEL_PROVIDER = "qwen"
    $env:DASHSCOPE_MODEL = $Model
    $env:DASHSCOPE_BASE_URL = $BaseUrl
    $env:AGENTFLOW_WRITE_TOKEN = $WriteToken
    $process = Start-Process -FilePath "java" `
        -ArgumentList @("-jar", $jar, "--server.port=$Port") `
        -WindowStyle Hidden -RedirectStandardOutput $stdout -RedirectStandardError $stderr `
        -PassThru

    $base = "http://localhost:$Port"
    $healthy = $false
    for ($attempt = 0; $attempt -lt 60; $attempt++) {
        if ($process.HasExited) {
            throw "Application exited during startup. Inspect $stdout and $stderr"
        }
        try {
            $health = Invoke-RestMethod -Uri "$base/actuator/health" -TimeoutSec 2
            if ($health.status -eq "UP") {
                $healthy = $true
                break
            }
        } catch {
            Start-Sleep -Milliseconds 500
        }
    }
    if (-not $healthy) { throw "Qwen smoke application did not become healthy" }

    $headers = @{"X-Agentflow-Token" = $WriteToken; "Content-Type" = "application/json"}
    $request = @{
        requestId = "qwen-smoke-$([guid]::NewGuid().ToString('N'))"
        userId = "qwen-smoke"
        goal = "查询杭州天气并计算 17 * 23，再给出出行建议"
        maxSteps = 4
        timeoutSeconds = 120
    } | ConvertTo-Json -Compress
    $created = Invoke-RestMethod -Method Post -Uri "$base/api/v1/tasks" -Headers $headers -Body $request

    $terminal = $null
    for ($attempt = 0; $attempt -lt 240; $attempt++) {
        $task = Invoke-RestMethod -Uri "$base/api/v1/tasks/$($created.taskId)"
        if ($task.status -in @("SUCCEEDED", "FAILED", "CANCELLED")) {
            $terminal = $task
            break
        }
        Start-Sleep -Milliseconds 500
    }
    if ($null -eq $terminal) { throw "Live Qwen task did not reach a terminal state" }

    $steps = Invoke-RestMethod -Uri "$base/api/v1/tasks/$($created.taskId)/steps"
    [pscustomobject]@{
        liveQwenVerified = ($terminal.status -eq "SUCCEEDED")
        model = $terminal.modelName
        taskId = $terminal.taskId
        status = $terminal.status
        errorCode = $terminal.errorCode
        toolSteps = @($steps).Count
        result = $terminal.result
    } | ConvertTo-Json

    if ($terminal.status -ne "SUCCEEDED") {
        throw "Live Qwen task failed with errorCode=$($terminal.errorCode)"
    }
} finally {
    $env:AGENTFLOW_MODEL_PROVIDER = $previousProvider
    $env:DASHSCOPE_MODEL = $previousModel
    $env:DASHSCOPE_BASE_URL = $previousBaseUrl
    $env:AGENTFLOW_WRITE_TOKEN = $previousToken
    if ($null -ne $process -and -not $process.HasExited) {
        Stop-Process -Id $process.Id
        Wait-Process -Id $process.Id -ErrorAction SilentlyContinue
    }
}
