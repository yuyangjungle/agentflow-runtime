# Deployment

## Local

```powershell
mvn test
mvn package
java -jar target/agentflow-runtime.jar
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
DASHSCOPE_BASE_URL=https://dashscope.aliyuncs.com/compatible-mode/v1
DASHSCOPE_MODEL=qwen-plus
```

Never store the real API key in source code, YAML committed to Git, screenshots, or logs.

## Docker

Build the JAR before building the image:

```powershell
mvn package
docker compose up --build
```

## Public demo profile

The production-oriented Compose file keeps H2 data in a named volume, hides Actuator details,
applies CPU/memory limits, runs with a read-only root filesystem, and requires a token for write APIs.

Create a local environment file that is ignored by Git:

```powershell
Copy-Item .env.prod.example .env.prod
$token = ([guid]::NewGuid().ToString("N") + [guid]::NewGuid().ToString("N"))
(Get-Content .env.prod) -replace 'replace-with-a-long-random-value', $token | Set-Content .env.prod
```

Start the public-demo profile:

```powershell
docker compose --env-file .env.prod -f compose.prod.yaml up -d --build
```

Read endpoints remain public. State-changing `/api/**` requests require:

```text
X-AgentFlow-Token: <AGENTFLOW_WRITE_TOKEN>
```

Before exposing the service to the internet:

1. Allow only ports 22, 80 and 443 at the cloud firewall.
2. Put Nginx/Caddy in front of port 8080; do not expose 8080 permanently.
3. Configure HTTPS and request-rate limiting at the reverse proxy.
4. Keep the write token outside Git, container images, screenshots and logs.
5. Keep the default model provider as `mock` unless model cost and abuse controls are ready.
6. Treat the file-backed H2 database as demo persistence, not a production database.

## PostgreSQL profile

For a shared durable database while retaining one Worker replica:

```powershell
$env:AGENTFLOW_WRITE_TOKEN = "replace-with-a-secret"
$env:AGENTFLOW_POSTGRES_PASSWORD = "replace-with-a-database-password"
docker compose -f compose.postgres.yaml up -d --build
```

The runtime is exposed on port `8081` by default so it can coexist with the H2 demo on `8080`.
Run `scripts/postgres-smoke.ps1` to verify a compound task remains queryable after only the
application container is recreated. See [POSTGRES_VALIDATION.md](POSTGRES_VALIDATION.md).

Database schema changes are managed by Flyway. The initial V1 migration supports empty databases
and a baseline-0 bridge for pre-Flyway H2/PostgreSQL schemas. See
[FLYWAY_MIGRATIONS.md](FLYWAY_MIGRATIONS.md) before adding or changing columns.

## Kubernetes MVP

The files in `k8s/` demonstrate a single-replica deployment with resource limits and health probes.

The single-replica manifests were verified on kind Kubernetes 1.34, including probes, required
Secret, non-root/read-only security, PVC persistence, task execution and Pod replacement. The exact
evidence and cgroup compatibility finding are recorded in [KIND_VALIDATION.md](KIND_VALIDATION.md).

Important limitation: the Kubernetes manifest still uses H2 and the wake-up queue remains
process-local. Worker ownership leases now protect in-flight database writes, but the manifest is
still single-replica until the cross-instance transport path is replaced and validated.

## Production evolution

Before horizontal scaling:

1. Replace `LocalTaskQueue` with RocketMQ.
2. Promote the verified PostgreSQL/Flyway adapter to managed PostgreSQL and keep owner leases tuned to the production SLO.
3. Replace `LocalPromptRegistry` with Nacos Prompt Registry.
4. Route model traffic through Higress/MSE AI Gateway.
5. Export OpenTelemetry traces and business metrics.
6. Separate API and Worker into independent Deployments.
7. Scale API by request rate and Worker by queue lag.
