# kind 本地 Kubernetes 验证记录

验证日期：2026-08-10

## 结论

Kubernetes manifests 已通过 YAML 解析和自动化结构测试，但本机尚未完成可运行的 kind 集群，因此不能声称“已经部署到 Kubernetes”。应用本身的 Docker 构建、健康检查和完整 Demo 已独立验证成功。

## 已验证环境

- Docker Engine 26.0.0（Linux containers）
- kubectl：Docker Desktop 随附版本
- kind v0.32.0：官方 Windows amd64 二进制，SHA-256 校验通过
- kind v0.30.0：官方 Windows amd64 二进制，SHA-256 校验通过

## 实际实验

### Kubernetes 1.36.1

使用 kind v0.32.0 和 release 中固定 digest 的 `kindest/node:v1.36.1`。节点镜像成功下载，kubeadm 进入控制平面初始化，但当前 Docker Desktop 运行在 cgroup v1；Kubernetes 1.35+ 已移除 cgroup v1 支持，控制平面未能完成 bootstrap。kind 自动删除了失败节点，没有遗留半成品集群。

### Kubernetes 1.34.0 兼容回退

改用匹配 release 的 kind v0.30.0 和 `kindest/node:v1.34.0`，以兼容 cgroup v1。Docker Desktop 访问 `registry-1.docker.io` 的代理链路持续停滞并返回 `EOF`，节点镜像未完整拉取，因此没有进入应用 YAML 部署阶段。

## 已完成的 manifest 验证

- ConfigMap、Secret、Deployment、Service 均可被 YAML 解析器读取。
- Deployment 固定 `replicas: 1`。
- readiness/liveness probe 均存在。
- 非 root、安全上下文和资源限制均存在。
- Deployment 已引用可选的 `agentflow-runtime-secret`。
- `KubernetesManifestTest` 会在 CI 中持续检查上述关键结构。

## 环境修复后的复验命令

```powershell
kind create cluster --name agentflow --image kindest/node:v1.34.0@sha256:7416a61b42b1662ca6ca89f02028ac133a309a2a30ba309614e8ec94d976dc5a
kind load docker-image agentflow-runtime:0.2.0 --name agentflow
kubectl apply -f .\k8s\configmap.yaml
kubectl apply -f .\k8s\service.yaml
kubectl apply -f .\k8s\deployment.yaml
kubectl rollout status deployment/agentflow-runtime
kubectl get pods,service
```

集群真正成功后，再补做删除 Pod、自愈观察和 port-forward 访问实验。在此之前，面试中的准确表述应是“完成了容器化和 K8s 资源设计，并实际排查过本地 kind 环境兼容性，但没有把失败实验包装成部署成功”。
