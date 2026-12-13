# Razorpay Clone — Kubernetes Deployment

This module runs the payment gateway backend and its supporting infrastructure in the [`razorpay-core` namespace](k8s/infra/namespace.yaml). A single [Kustomization](k8s/kustomization.yaml) defines six application Deployments, six infrastructure StatefulSets and a Service for each workload. Each runs one replica for local development.

## Architecture

![Minikube deployment showing host traffic entering the API gateway, internal Service routing, configuration, observability and persistent volumes](docs/diagrams/kubernetes-architecture.svg)

The [checkout frontend](../checkout-frontend/README.md), Mock Merchant and Mock Bank run on the host. The only NodePort Service, `api-gateway`, routes checkout requests, merchant API calls and bank callbacks from **node port 30080** through port 80 to the gateway pod on port 8080.

Inside the cluster, the gateway and four domain services use **Kubernetes Service DNS**. The [shared `k8s` profile](https://github.com/chinmayjain571/razorpay-clone-config/blob/main/application.yml) disables Eureka registration and registry lookups for these clients. The standalone local setup uses [Discovery Service](../discovery-service/README.md). [Editable diagram](docs/diagrams/kubernetes-architecture.mmd)

## Application workloads

Each [application manifest](k8s/services/) pairs a Deployment with a Service of the same name. The gateway routes to all four domain APIs. Payment also calls Merchant and Vault directly, while Operations calls Merchant and Payment.

| Application | Service and manifest | Exposure | Service port → pod port |
| --- | --- | --- | --- |
| [API Gateway](../api-gateway-service/README.md) | [`api-gateway`](k8s/services/api-gateway.yaml) | NodePort `30080` | `80 → 8080` |
| [Config](../config-service/README.md) | [`config-service`](k8s/services/config-service.yaml) | ClusterIP | `8888 → 8888` |
| [Merchant](../merchant-service/README.md) | [`merchant-service`](k8s/services/merchant-service.yaml) | ClusterIP | `80 → 9010` |
| [Payment](../payment-service/README.md) | [`payment-service`](k8s/services/payment-service.yaml) | ClusterIP | `80 → 9020` |
| [Operations](../operations-service/README.md) | [`operations-service`](k8s/services/operations-service.yaml) | ClusterIP | `80 → 9030` |
| [Vault](../vault-service/README.md) | [`vault-service`](k8s/services/vault-service.yaml) | ClusterIP | `80 → 9040` |

**Images.** The [backend workflow](../.github/workflows/backend-images.yml) uses Maven Jib to publish service images. The Deployments reference `chinmay189jain/razorpay-<module>:latest` with `imagePullPolicy: Always`. For example, `api-gateway` runs `chinmay189jain/razorpay-api-gateway-service:latest`. Running pods pick up a new `latest` image when replaced.

**Readiness.** Kubernetes checks `GET /actuator/health` on each application’s pod port every 15 seconds, starting after 30 seconds for Config and 60 seconds for the other services. Three consecutive failures remove a pod from normal Service traffic until it recovers. The Deployments define readiness probes only.

## Infrastructure and storage

Each [StatefulSet](k8s/stateful/) has a headless Service for DNS resolution. Five use `volumeClaimTemplates` to request separate `ReadWriteOnce` claims totaling **29 Gi**.

| Service and manifest | Cluster port | PVC | Role |
| --- | --- | --- | --- |
| [`postgres`](k8s/stateful/postgres.yaml) | `5432` | 10 Gi | PostgreSQL 16 hosts a separate database and role for each domain service. |
| [`redis`](k8s/stateful/redis.yaml) | `6379` | 2 Gi | Gateway credential caching, request limits and webhook scheduling. |
| [`kafka`](k8s/stateful/kafka.yaml) | `9092` | 10 Gi | One KRaft node runs the broker and controller (port `29093`) without ZooKeeper. |
| [`prometheus`](k8s/stateful/prometheus.yaml) | `9090` | 5 Gi | Scrapes `/actuator/prometheus` every 5 seconds on the gateway and four domain Services at port 80. |
| [`grafana`](k8s/stateful/grafana.yaml) | `3000` | 2 Gi | ConfigMaps provision Prometheus and the **Service CPU & Memory** dashboard. |
| [`zipkin`](k8s/stateful/zipkin.yaml) | `9411` | None | The shared cluster configuration names `/api/v2/spans` as the trace destination. |

The `postgres-init` ConfigMap mounts a first-run script that creates databases, users and grants when the data directory is empty. Recreating the pod with its existing claim preserves that initialization.

The default bundle excludes [Kafka UI](k8s/stateful/kafka-ui.yaml). The separate [kind cluster definition](k8s/kind-config.yaml) maps host port 8080 to node port 30080. The instructions below use Minikube because the bank address relies on `host.minikube.internal`.

## Configuration and secrets

All six Deployments import [`app-config`](k8s/infra/configmap.yaml). It activates `k8s` and supplies the Config Server and bank URLs. At startup, the gateway and domain services request settings from `http://config-service.razorpay-core.svc.cluster.local:8888`. Config Service reads shared and service-specific YAML from the `main` branch.

Prepare two private files with one `KEY=value` entry per line. Keep both out of version control.

| File | Purpose | Required keys |
| --- | --- | --- |
| `k8s/k8s-secrets.env` | Config Server Git access | `GIT_CONFIG_REPO`, `GIT_USERNAME`, `GIT_PASSWORD` |
| Same file | PostgreSQL and service accounts | `POSTGRES_PASSWORD`, `MERCHANT_DB_PASSWORD`, `PAYMENT_DB_PASSWORD`, `OPERATIONS_DB_PASSWORD`, `VAULT_DB_PASSWORD` |
| Same file | Authentication, encryption and Grafana | `JWT_SECRET`, `WEBHOOK_SECRET_ENCRYPTION_KEY`, `VAULT_MASTER_KEY`, `GRAFANA_ADMIN_PASSWORD` |
| `$HOME/mock-bank-secrets.env` | Outbound bank calls and inbound callbacks | `MOCK_BANK_API_KEY`, `MOCK_BANK_SIGNING_SECRET`, `MOCK_BANK_CALLBACK_API_KEY`, `MOCK_BANK_CALLBACK_SIGNING_SECRET` |

Kustomize generates `app-secrets` from the Git-ignored first file with a stable name. Config Service maps `GIT_CONFIG_REPO` to `GIT_URL` and `GIT_PASSWORD` to `GIT_TOKEN`. The second file supplies the separately created `mock-bank-secrets` Secret. Match its values to Mock Bank. The gateway uses the callback pair, while Payment, Operations and Vault receive the outbound pair.

## Run on Minikube

Run these PowerShell commands from `k8-kubernetes/` with Minikube, a supported driver and `kubectl` installed. The twelve pods request **2,550 millicores and 5,248 Mi** in total. The example allocates extra capacity for cluster services. Ensure a default StorageClass is available and the node can pull the referenced images.

```powershell
minikube start --cpus=4 --memory=8192 --disk-size=40g
kubectl config current-context
kubectl get storageclass
```

Confirm the context is `minikube`. On first setup, create the namespace and bank Secret before applying the bundle. The render check discards output because it includes Secret data.

```powershell
kubectl kustomize k8s | Out-Null
if ($LASTEXITCODE -ne 0) { throw "Kustomize render failed" }
kubectl apply -f k8s/infra/namespace.yaml
kubectl -n razorpay-core create secret generic mock-bank-secrets --from-env-file="$HOME/mock-bank-secrets.env"
kubectl apply -k k8s
```

For subsequent manifest updates, run `kubectl apply -k k8s`. Restart affected Deployments to reload environment variables or fetch updated Git configuration, for example `kubectl -n razorpay-core rollout restart deployment/payment-service`.

### Verify the deployment

```powershell
kubectl -n razorpay-core get deploy,sts,pods,svc,pvc
kubectl -n razorpay-core rollout status deployment/config-service --timeout=5m
kubectl -n razorpay-core rollout status deployment/api-gateway --timeout=5m
kubectl -n razorpay-core port-forward service/api-gateway 8080:80
```

Look for `1/1` ready on each workload and five `Bound` claims. Keep the forward running and open [gateway health](http://localhost:8080/actuator/health) to check for `UP`. This gives the host applications their usual gateway URL. For checkout, run Mock Bank on port `8086` so pods can reach it at `http://host.minikube.internal:8086`.

### Inspect metrics and traces

Run each forward in a separate terminal. Local port `3001` keeps port `3000` available for checkout.

```powershell
kubectl -n razorpay-core port-forward service/prometheus 9090:9090
kubectl -n razorpay-core port-forward service/grafana 3001:3000
kubectl -n razorpay-core port-forward service/zipkin 9411:9411
```

Check that all five jobs are `UP` in [Prometheus Targets](http://localhost:9090/targets), then open **Service CPU & Memory** in [Grafana](http://localhost:3001) to compare process CPU and JVM memory by service. After a checkout request, search [Zipkin](http://localhost:9411) for `api-gateway-service` to verify span delivery.
