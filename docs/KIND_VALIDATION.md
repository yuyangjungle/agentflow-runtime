# kind 本地 Kubernetes 验证记录

验证日期：2026-08-10 至 2026-08-11

## 结论

Kubernetes manifests 已通过 YAML 解析、自动化结构测试、`kubectl` 客户端校验和真实 kind 集群验证。兼容回退到 kind v0.30.0 + Kubernetes v1.34.0 后，控制平面、应用 Deployment、Service、PVC、探针、鉴权、任务执行、Pod 自愈与数据持久化均验证成功。

## 已验证环境

- Docker Engine 26.0.0（Linux containers）
- kubectl：Docker Desktop 随附版本
- kind v0.32.0：官方 Windows amd64 二进制，SHA-256 校验通过
- kind v0.30.0：官方 Windows amd64 二进制，SHA-256 校验通过

## 实际实验

### Kubernetes 1.36.1

使用 kind v0.32.0 和 release 中固定 digest 的 `kindest/node:v1.36.1`。节点镜像成功下载，kubeadm 进入控制平面初始化，但当前 Docker Desktop 运行在 cgroup v1；Kubernetes 1.35+ 已移除 cgroup v1 支持，控制平面未能完成 bootstrap。kind 自动删除了失败节点，没有遗留半成品集群。

### Kubernetes 1.34.0 兼容回退

改用匹配 release 的 kind v0.30.0 和 `kindest/node:v1.34.0`，以兼容 cgroup v1。第一次下载受 Docker Hub 代理链路影响而停滞；2026-08-11 重试后完整镜像 digest 成功落盘，单节点控制平面达到 `Ready`。

应用镜像载入 kind 的 containerd 后，Deployment 成功 rollout，Pod 为 `1/1 Ready`、零重启，1 GiB PVC 为 `Bound`。通过 Service port-forward 创建计算任务并得到 391；删除应用 Pod 后，Deployment 创建新 Pod，同一 taskId 及结果仍可从 PVC 查询。

## 已完成的 manifest 验证

- ConfigMap、Secret、Deployment、Service 均可被 YAML 解析器读取。
- Deployment 固定 `replicas: 1`。
- startup/readiness/liveness probe 均在真实 Pod 中通过。
- 非 root、只读根文件系统、默认 seccomp、删除 capabilities 和资源限制均存在。
- Deployment 强制引用 `agentflow-runtime-secret`；无 Token 写请求实测返回 401。
- `/data` 使用 PVC，`/tmp` 使用有界 `emptyDir`；根目录写入失败而 `/data` 写入成功。
- `Recreate` 策略避免滚动更新时两个 Pod 同时打开嵌入式 H2。
- `KubernetesManifestTest` 会在 CI 中持续检查上述关键结构。

## 已执行的复验命令

```powershell
kind create cluster --name agentflow --image kindest/node:v1.34.0@sha256:7416a61b42b1662ca6ca89f02028ac133a309a2a30ba309614e8ec94d976dc5a
kind load docker-image agentflow-runtime:0.2.0 --name agentflow
kubectl create secret generic agentflow-runtime-secret `
  --from-literal=AGENTFLOW_WRITE_TOKEN=kind-local-token `
  --dry-run=client -o yaml | kubectl apply -f -
kubectl apply -k .\k8s
kubectl rollout status deployment/agentflow-runtime
kubectl get pods,service,pvc
```

完整一键脚本和排障顺序见 [`KUBERNETES_RUNBOOK.md`](KUBERNETES_RUNBOOK.md)。面试中可以准确表述为“在真实 kind Kubernetes 1.34 集群完成了单副本部署与 Pod 自愈/PVC 持久化验证”，但不能表述为多节点、无停机或生产级高可用。
