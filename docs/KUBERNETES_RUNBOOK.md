# Kubernetes deployment and troubleshooting runbook

## Verified result

On 2026-08-11 this repository was deployed to a real local kind cluster, not only validated as YAML:

- kind v0.30.0 with Kubernetes v1.34.0;
- one control-plane node reached `Ready`;
- the local application image was loaded into containerd;
- Deployment rollout completed with one `Ready` Pod and zero restarts;
- the 1 GiB `ReadWriteOnce` PVC reached `Bound`;
- startup, readiness and liveness probes passed;
- a token-authenticated task completed with result `391`;
- an unauthenticated write returned HTTP 401;
- the container ran as UID/GID 10001;
- writing to `/` failed because the root filesystem was read-only, while `/data` was writable;
- after deleting the application Pod, the Deployment created a replacement Pod and the same completed task remained queryable from the PVC.

The last item proves Pod-level self-healing plus data survival. It does **not** prove multi-node high availability: the application remains one replica with an embedded H2 database.

## One-command local smoke test

The script builds the image, creates or reuses the compatible kind cluster, creates a non-production local Secret, applies the manifests, waits for rollout, port-forwards the Service, and completes a task:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\kind-smoke.ps1
```

To remove the local cluster after the test:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\kind-smoke.ps1 -DeleteClusterAfter
```

The default token is only for a local disposable cluster. Pass `-WriteToken` for any shared environment, and never commit a real model key.

## Manual deployment

```powershell
$kind = 'C:\Users\14316\AppData\Local\agentflow-tools\kind-v0.30.0.exe'
$node = 'kindest/node:v1.34.0@sha256:7416a61b42b1662ca6ca89f02028ac133a309a2a30ba309614e8ec94d976dc5a'

& $kind create cluster --name agentflow --image $node --wait 120s
docker build -t agentflow-runtime:0.2.0 .
& $kind load docker-image agentflow-runtime:0.2.0 --name agentflow

kubectl create secret generic agentflow-runtime-secret `
  --from-literal=AGENTFLOW_WRITE_TOKEN=kind-local-token `
  --dry-run=client -o yaml | kubectl apply -f -
kubectl apply -k .\k8s
kubectl rollout status deployment/agentflow-runtime --timeout=120s
kubectl get pods,service,pvc -o wide
kubectl port-forward service/agentflow-runtime 18085:80
```

Then open `http://localhost:18085/`, `/actuator/health`, or `/actuator/prometheus`.

## Why these resources exist

| Resource or setting | Reason |
|---|---|
| `replicas: 1` | Local queue and embedded H2 are not safe for active-active replicas. |
| `strategy: Recreate` | Prevents two versions from opening the same H2 database during rollout. |
| PVC mounted at `/data` | Preserves task, trace and evaluation data across Pod replacement. |
| `emptyDir` mounted at `/tmp` | Gives Java a writable temporary directory while the root filesystem stays read-only. |
| required Secret | Prevents an accidentally unprotected write API; real keys stay outside Git. |
| startup probe | Gives JVM/database initialization time before liveness enforcement. |
| readiness probe | Removes the Pod from Service endpoints until it can serve traffic. |
| liveness probe | Lets kubelet restart a stuck process. |
| CPU/memory requests and limits | Supports scheduling and bounds resource use. |
| non-root + dropped capabilities + RuntimeDefault seccomp | Reduces container privileges. |
| Prometheus annotations | Advertises `/actuator/prometheus` to compatible discovery setups. |

## Fast diagnosis sequence

Use this order because it moves from desired state to the narrowest failure evidence:

```powershell
kubectl get deployment,pod,service,pvc -o wide
kubectl describe pod -l app=agentflow-runtime
kubectl logs deployment/agentflow-runtime --tail=200
kubectl get events --sort-by=.lastTimestamp
kubectl get endpoints agentflow-runtime
kubectl describe pvc agentflow-runtime-data
```

### Pod is Pending

- `FailedScheduling`: inspect requests, taints and node capacity.
- PVC is `Pending`: inspect the default StorageClass and provisioner events.
- `ErrImagePull` or `ImagePullBackOff`: for kind, run `kind load docker-image ...`; for a real cluster, push to a registry and configure pull credentials.

### Pod starts but never becomes Ready

- inspect `kubectl logs` for database permission or bind errors;
- check that `/data` and `/tmp` are mounted writable;
- call `/actuator/health/readiness` through `kubectl port-forward pod/<pod> 18086:8080`;
- do not weaken the probe until the underlying startup failure is understood.

### Service cannot be reached

- `ClusterIP` is intentionally not public; use port-forward, Ingress or a cloud LoadBalancer;
- confirm the Service selector matches Pod label `app=agentflow-runtime`;
- check that Endpoints contains the Ready Pod IP;
- distinguish connection refusal from HTTP 401: 401 proves routing works but authentication is missing.

### Rollout is blocked

- `Recreate` intentionally causes a short outage for the single-replica H2 MVP;
- inspect the old/new ReplicaSet and events;
- use `kubectl rollout undo deployment/agentflow-runtime` only after confirming the prior image and schema are compatible.

## Production evolution

Do not scale this manifest above one replica. First replace H2 with a shared MySQL/PostgreSQL service, move wake-up delivery to RocketMQ/Kafka, add distributed ownership leases, and make tool side effects idempotent. Then split API and Worker Deployments, add PodDisruptionBudgets, topology spread, HPA based on queue/latency metrics, centralized Prometheus/Grafana, and an ingress or Higress/MSE gateway.

Interview-safe wording:

> I deployed the single-replica runtime to a real kind Kubernetes 1.34 cluster, verified probes, required Secret, non-root/read-only security, PVC persistence, token enforcement, task execution and Pod self-healing. I deliberately used Recreate and one replica because H2 and the local queue do not support active-active; production scaling requires a shared database and external MQ first.
