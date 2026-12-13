# Razorpay Clone — Config Service

[![Docker Hub image for Config Service](https://img.shields.io/badge/Docker_Hub-Image-2496ED?logo=docker&logoColor=white)](https://hub.docker.com/r/chinmay189jain/razorpay-config-service)

Config Service is the Spring Cloud Config Server for the API gateway and the merchant, payment, operations and vault services. It runs on port `8888`. This module owns the HTTP service and its Git connection. The separate `razorpay-clone-config` repository owns the versioned YAML that clients receive. [Configuration repository and architecture diagram](https://github.com/chinmayjain571/razorpay-clone-config#architecture)

## How configuration reaches a service

1. **The server starts with its own settings.** Its local `application.yaml` defines the Git backend and selects `main` as the default label. The application entry point uses `@EnableConfigServer` to expose Spring Cloud Config’s HTTP endpoints. [Server configuration](src/main/resources/application.yaml) · [Application entry point](src/main/java/com/project/razorpay/config_service/ConfigServiceApplication.java)
2. **Each client requests its environment at startup.** The five clients declare a required `configserver:` import. They contact `CONFIG_SERVER_URL`, which defaults to `http://localhost:8888`, and identify themselves by `spring.application.name`. The server includes a Eureka client, but these applications use the configured URL directly for this lookup. [Payment client configuration](../payment-service/src/main/resources/application.yaml)
3. **The response identifies the configuration revision.** A request to `/{application}/{profile}/{label}` returns the matching property sources and the Git commit in `version`. For example, `/payment-service/k8s/main` selects the shared and payment-specific settings for Kubernetes. After a configuration change, check the served revision and restart the affected clients to load it. [Shared settings and precedence](https://github.com/chinmayjain571/razorpay-clone-config#loading-and-precedence)

## Container Image

[chinmay189jain/razorpay-config-service](https://hub.docker.com/r/chinmay189jain/razorpay-config-service)

```sh
docker pull chinmay189jain/razorpay-config-service:latest
```

GitHub Actions uses Jib to publish each selected `main` build with both `latest` and the full commit SHA. Kubernetes pulls `latest` when it starts a container. [Image workflow](../.github/workflows/backend-images.yml) · [Deployment manifest](../k8-kubernetes/k8s/services/config-service.yaml)

## Running locally

Use JDK 23 and the included Maven Wrapper. The module uses Spring Boot 4.1.2, the Spring Cloud 2025.1.4 release train and Spring Boot Actuator. [Build definition](pom.xml)

Set the following inputs in the process environment or in the module’s Git-ignored `.env` file. The file uses Java properties syntax. Set `RAZORPAY_CONFIG_ENV_FILE` to load it from a different location.

| Input | Purpose |
|---|---|
| `GIT_URL` | Clone URL for the centralized configuration repository. |
| `GIT_USERNAME` | Git account used by Config Server to read the repository. |
| `GIT_TOKEN` | Token supplied as the Git password. Read access is sufficient. |

From the `config-service` directory in PowerShell, start the server before the consuming applications.

```powershell
.\mvnw.cmd spring-boot:run
```

In a second terminal, inspect the revision served to the payment service without printing configuration values.

```powershell
$config = Invoke-RestMethod 'http://localhost:8888/payment-service/default/main'
$config | Select-Object name, profiles, label, version
```

Run `.\mvnw.cmd test` with the same Git settings to execute the application-context smoke test. The HTTP lookup above also exercises the Git backend. [Context test](src/test/java/com/project/razorpay/config_service/ConfigServiceApplicationTests.java)

## Deployment and security

The Maven build binds Jib’s image publish goal to the `package` phase. In Kubernetes, one replica serves clients through a ClusterIP Service in the `razorpay-core` namespace. The deployment checks readiness at `/actuator/health` on port `8888`. Clients receive the in-cluster Config Server URL from `app-config`. [Deployment and Service](../k8-kubernetes/k8s/services/config-service.yaml) · [Client ConfigMap](../k8-kubernetes/k8s/infra/configmap.yaml)

The deployment injects the repository URL, username and token from the `app-secrets` Kubernetes Secret. These credentials authenticate the server to Git. The module configures no application-level authentication on the HTTP configuration endpoint, so access to that endpoint depends on network reachability.
