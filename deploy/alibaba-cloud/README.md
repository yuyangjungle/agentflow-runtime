# Alibaba Cloud deployment

This deployment targets one Alibaba Cloud ECS instance in Hangzhou and keeps the public
surface intentionally small:

- Nginx is the only service bound to the host (`80/tcp`).
- Spring Boot listens on `127.0.0.1:8080`; PostgreSQL listens only locally.
- `/actuator/health` and `/actuator/info` are public; other actuator endpoints
  are blocked at the gateway.
- API writes require `X-AgentFlow-Token`; secrets live only in the server-side
  systemd environment file and are never committed.
- PostgreSQL data is stored under the server database volume, not in Git.

The initial interview deployment uses the public IP over HTTP. A custom domain
and TLS can be added after domain registration/ICP requirements are settled.

## Start

The live interview deployment currently uses a systemd service because Docker Hub
DNS resolution was unreliable during the timed setup. On the server:

```bash
cd /opt/agentflow-runtime
sudo systemctl stop agentflow-runtime
mvn -B -DskipTests package
sudo cp deploy/alibaba-cloud/agentflow-runtime.service /etc/systemd/system/agentflow-runtime.service
sudo systemctl daemon-reload
sudo systemctl restart agentflow-runtime
sudo systemctl reload nginx
curl --fail http://127.0.0.1/actuator/health
```

Do not expose ports `8080` or `5432` in the Alibaba Cloud security group. The
Docker Compose files remain as reproducible deployment material, but the public
demo at `http://8.136.32.105/` is the ECS systemd deployment.
