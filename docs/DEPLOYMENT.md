# Deployment

## Local

```powershell
mvn test
mvn package
java -jar target/agentflow-runtime-0.1.0-SNAPSHOT.jar
```

Run the complete interview demo from another terminal:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\demo.ps1
```

Default mode is fully offline and uses `MockModelClient`.

## Optional Qwen mode

The application supports Alibaba Cloud Model Studio's OpenAI-compatible Chat Completions endpoint.

Required environment variables:

```text
AGENTFLOW_MODEL_PROVIDER=qwen
DASHSCOPE_API_KEY=<secret>
DASHSCOPE_BASE_URL=https://<WorkspaceId>.cn-beijing.maas.aliyuncs.com/compatible-mode/v1
DASHSCOPE_MODEL=qwen-plus
```

Never store the real API key in source code, YAML committed to Git, screenshots, or logs.

## Docker

Build the JAR before building the image:

```powershell
mvn package
docker compose up --build
```

## Kubernetes MVP

The files in `k8s/` demonstrate a single-replica deployment with resource limits and health probes.

The manifests have been authored and inspected, but a real Kubernetes cluster was not available during local verification. Do not describe them as deployed until `kubectl apply` and runtime probes have been verified against a cluster.

Important limitation: the current queue and H2 database are process-local. Running multiple replicas would create isolated queues and databases, so the manifest deliberately uses one replica.

## Production evolution

Before horizontal scaling:

1. Replace `LocalTaskQueue` with RocketMQ.
2. Replace H2 with MySQL/PostgreSQL and add optimistic locking.
3. Replace `LocalPromptRegistry` with Nacos Prompt Registry.
4. Route model traffic through Higress/MSE AI Gateway.
5. Export OpenTelemetry traces and business metrics.
6. Separate API and Worker into independent Deployments.
7. Scale API by request rate and Worker by queue lag.
