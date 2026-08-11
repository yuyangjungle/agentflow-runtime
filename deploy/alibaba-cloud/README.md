# Alibaba Cloud deployment

This deployment targets one Simple Application Server and keeps the public
surface intentionally small:

- Nginx is the only service bound to the host (`80/tcp`).
- Spring Boot and PostgreSQL are reachable only on the Compose network.
- `/actuator/health` and `/actuator/info` are public; other actuator endpoints
  are blocked at the gateway.
- API writes require `X-AgentFlow-Token`; secrets live only in the server-side
  `.env` file and are never committed.
- PostgreSQL data is stored in the named `agentflow-postgres-data` volume.

The initial interview deployment uses the public IP over HTTP. A custom domain
and TLS can be added after domain registration/ICP requirements are settled.

## Start

Place the prebuilt `agentflow-runtime:0.2.0` image on the server, copy this
directory to `/opt/agentflow`, create `.env` from `.env.example`, then run:

```bash
docker compose up -d
docker compose ps
curl --fail http://127.0.0.1/actuator/health
```

Do not expose ports `8080` or `5432` in the Alibaba Cloud firewall.
