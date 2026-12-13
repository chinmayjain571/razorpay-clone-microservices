# Razorpay Clone — Observability

This module runs Prometheus, Grafana and Zipkin for five Spring Boot services. Prometheus collects service metrics, Grafana queries them by service, and Zipkin shows how an individual request moves between instrumented services.

## Architecture

![Grafana queries Prometheus, which scrapes Spring Boot Actuator every five seconds. Micrometer Tracing reports sampled spans directly to Zipkin.](docs/diagrams/observability-architecture.svg)

Each service includes Spring Boot Actuator. The [shared library](../common-lib/pom.xml) supplies Micrometer’s Prometheus registry and the Zipkin starter with the Brave tracing bridge. The [central configuration](https://github.com/chinmayjain571/razorpay-clone-config/blob/main/application.yml) exposes `health`, `info` and `prometheus` and adds the Spring application name as the `application` metric tag.

**Metrics.** [prometheus.yml](prometheus.yml) defines one static job per service. Prometheus runs in Docker and reaches the host applications through `host.docker.internal`. It requests `GET /actuator/prometheus` every **5 seconds**.

| Prometheus job | Scrape target | Inspect from the host |
| --- | --- | --- |
| [api-gateway-service](../api-gateway-service/README.md) | `host.docker.internal:8080` | [Gateway metrics](http://localhost:8080/actuator/prometheus) |
| [merchant-service](../merchant-service/README.md) | `host.docker.internal:9010` | [Merchant metrics](http://localhost:9010/actuator/prometheus) |
| [payment-service](../payment-service/README.md) | `host.docker.internal:9020` | [Payment metrics](http://localhost:9020/actuator/prometheus) |
| [operations-service](../operations-service/README.md) | `host.docker.internal:9030` | [Operations metrics](http://localhost:9030/actuator/prometheus) |
| [vault-service](../vault-service/README.md) | `host.docker.internal:9040` | [Vault metrics](http://localhost:9040/actuator/prometheus) |

**Traces.** The shared sampling probability is `1.0`. The local Zipkin receiver is `http://localhost:9411/api/v2/spans`, the Spring Boot 4.1.2 default. When an instrumented client propagates trace context, Zipkin groups the caller and downstream spans under one trace ID.

## Run locally

Start Docker Desktop and the backend services separately. The [Compose file](docker-compose.yml) starts only the observability tools. Run these commands from `observability/`.

```shell
docker compose config --quiet
docker compose up -d
docker compose ps
```

| Tool | Local UI | First check |
| --- | --- | --- |
| Prometheus | [Targets](http://localhost:9090/targets) | Look for five `UP` targets once the services are running. |
| Grafana | [Explore](http://localhost:3000/explore) | Select Prometheus and run `up`. A value of `1` indicates a successful scrape. |
| Zipkin | [Trace search](http://localhost:9411/) | Send a request through the gateway, then search for recent traces. |

Grafana and the [checkout development server](../checkout-frontend/package.json) both default to host port `3000`. Leave that port free for Grafana. Compose enables anonymous administrator access for this local environment. Run `docker compose down` to stop the stack and retain the `grafana-data` volume.

## Grafana provisioning and dashboards

The [data source definition](provisioning/datasources/datasource.yml) sets Prometheus as the default and uses `http://prometheus:9090` on the Compose network. The [dashboard provider](provisioning/dashboards/dashboards.yml) scans `/etc/grafana/provisioning/dashboards` every 30 seconds.

**Local Compose.** Compose mounts `./grafana/provisioning`, while the tracked definitions live under `./provisioning`. On a fresh volume, add a Prometheus data source in Grafana with the URL above and select **Save & test**. Use Explore for local queries.

**Kubernetes.** The [Grafana manifest](../k8-kubernetes/k8s/stateful/grafana.yaml) supplies the **Service CPU & Memory** dashboard through a ConfigMap. It refreshes every 10 seconds and defaults to the last 30 minutes. The [cluster Prometheus configuration](../k8-kubernetes/k8s/stateful/prometheus.yaml) uses the same five job names with Kubernetes Service addresses.

| Dashboard panel | Equivalent local PromQL for the five configured jobs |
| --- | --- |
| CPU Usage by Service (%) | `process_cpu_usage * 100` |
| JVM Memory Used by Service | `sum by (job) (jvm_memory_used_bytes)` |

## Verify a distributed trace

With the gateway and Payment Service running, read an order through the gateway using a valid merchant request to `GET /v1/orders/{orderId}`. In Zipkin, search for `api-gateway-service`, open a recent trace and inspect the span timings. Look for `payment-service` under the same trace ID to confirm context propagation across the HTTP call. [Gateway access rules](../api-gateway-service/README.md#routes-and-access) · [Order controller](../payment-service/src/main/java/com/project/razorpay/payment_service/controller/OrderController.java)
