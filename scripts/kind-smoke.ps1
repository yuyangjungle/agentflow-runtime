param(
    [string]$ClusterName = "agentflow",
    [string]$WriteToken = "kind-local-token",
    [int]$LocalPort = 18085,
    [string]$KindPath = "C:\Users\14316\AppData\Local\agentflow-tools\kind-v0.30.0.exe",
    [switch]$DeleteClusterAfter
)

$ErrorActionPreference = "Stop"
$nodeImage = "kindest/node:v1.34.0@sha256:7416a61b42b1662ca6ca89f02028ac133a309a2a30ba309614e8ec94d976dc5a"
$applicationImage = "agentflow-runtime:0.2.0"
$forward = $null
$forwardOut = Join-Path $env:TEMP "agentflow-kind-port-forward.out.log"
$forwardErr = Join-Path $env:TEMP "agentflow-kind-port-forward.err.log"

function Assert-NativeSuccess([string]$operation) {
    if ($LASTEXITCODE -ne 0) {
        throw "$operation failed with exit code $LASTEXITCODE"
    }
}

try {
    if (-not (Test-Path -LiteralPath $KindPath)) {
        throw "kind executable not found: $KindPath"
    }

    $cgroupVersion = docker info --format '{{.CgroupVersion}}'
    Assert-NativeSuccess "docker info"
    Write-Host "Docker cgroup version: $cgroupVersion"
    if ($cgroupVersion -eq "1") {
        Write-Host "Using Kubernetes 1.34 because Kubernetes 1.35+ no longer supports cgroup v1."
    }

    $clusters = @(& $KindPath get clusters)
    Assert-NativeSuccess "kind get clusters"
    if ($clusters -notcontains $ClusterName) {
        & $KindPath create cluster --name $ClusterName --image $nodeImage --wait 120s
        Assert-NativeSuccess "kind create cluster"
    }

    docker build -t $applicationImage .
    Assert-NativeSuccess "docker build"
    & $KindPath load docker-image $applicationImage --name $ClusterName
    Assert-NativeSuccess "kind load docker-image"

    kubectl create secret generic agentflow-runtime-secret `
        --from-literal="AGENTFLOW_WRITE_TOKEN=$WriteToken" `
        --dry-run=client -o yaml | kubectl apply -f -
    Assert-NativeSuccess "create runtime secret"
    kubectl apply -k .\k8s
    Assert-NativeSuccess "apply Kubernetes resources"
    kubectl rollout status deployment/agentflow-runtime --timeout=120s
    Assert-NativeSuccess "wait for rollout"

    $forward = Start-Process -FilePath "kubectl" `
        -ArgumentList @("port-forward", "service/agentflow-runtime", "${LocalPort}:80") `
        -WindowStyle Hidden -RedirectStandardOutput $forwardOut -RedirectStandardError $forwardErr `
        -PassThru

    $baseUrl = "http://localhost:$LocalPort"
    $healthy = $false
    for ($attempt = 0; $attempt -lt 30; $attempt++) {
        try {
            $health = Invoke-RestMethod -Uri "$baseUrl/actuator/health" -TimeoutSec 2
            if ($health.status -eq "UP") {
                $healthy = $true
                break
            }
        } catch {
            Start-Sleep -Milliseconds 500
        }
    }
    if (-not $healthy) {
        throw "Port-forwarded application did not become healthy"
    }

    $requestId = "kind-smoke-$([guid]::NewGuid().ToString('N'))"
    $headers = @{"X-Agentflow-Token" = $WriteToken; "Content-Type" = "application/json"}
    $body = @{
        requestId = $requestId
        userId = "kind-smoke"
        goal = "calculate 17 * 23"
        timeoutSeconds = 30
    } | ConvertTo-Json -Compress
    $created = Invoke-RestMethod -Method Post -Uri "$baseUrl/api/v1/tasks" -Headers $headers -Body $body

    $terminal = $null
    for ($attempt = 0; $attempt -lt 100; $attempt++) {
        $task = Invoke-RestMethod -Uri "$baseUrl/api/v1/tasks/$($created.taskId)"
        if ($task.status -in @("SUCCEEDED", "FAILED", "CANCELLED")) {
            $terminal = $task
            break
        }
        Start-Sleep -Milliseconds 50
    }
    if ($null -eq $terminal -or $terminal.status -ne "SUCCEEDED") {
        throw "Smoke task did not succeed"
    }

    [pscustomobject]@{
        cluster = $ClusterName
        node = (kubectl get node -o jsonpath='{.items[0].metadata.name}')
        kubernetesVersion = (kubectl get node -o jsonpath='{.items[0].status.nodeInfo.kubeletVersion}')
        pod = (kubectl get pod -l app=agentflow-runtime -o jsonpath='{.items[0].metadata.name}')
        pvc = (kubectl get pvc agentflow-runtime-data -o jsonpath='{.status.phase}')
        health = $health.status
        taskId = $terminal.taskId
        taskStatus = $terminal.status
        result = $terminal.result
    } | ConvertTo-Json
} finally {
    if ($null -ne $forward -and -not $forward.HasExited) {
        Stop-Process -Id $forward.Id
        Wait-Process -Id $forward.Id -ErrorAction SilentlyContinue
    }
    if ($DeleteClusterAfter -and (Test-Path -LiteralPath $KindPath)) {
        & $KindPath delete cluster --name $ClusterName
    }
}
