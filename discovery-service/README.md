# Razorpay Clone — Discovery Service

[![Docker Hub image for Discovery Service](https://img.shields.io/badge/Docker_Hub-Image-2496ED?logo=docker&logoColor=white)](https://hub.docker.com/r/chinmay189jain/razorpay-discovery-service)

Discovery Service runs the Eureka registry for the local microservices stack. It keeps track of the instances registered under each service name. A gateway route such as `lb://payment-service` can therefore find the payment service without embedding its host and port in the route. Once the caller selects an instance, it sends the request directly to that instance.

The module uses Java 23, Spring Boot 4.1.2, Spring Cloud 2025.1.4, the Netflix Eureka Server starter and Spring Boot Actuator. The application enables the registry with `@EnableEurekaServer`. [Build definition](pom.xml) · [Application entry point](src/main/java/com/project/razorpay/discovery_service/DiscoveryServiceApplication.java)

## Registration and lookup

1. **Start the registry.** The server reads its own `application.yaml` and listens on port `8761`. Its settings disable self-registration and registry fetching, so this standalone instance can start before Config Service or any business service. [Server configuration](src/main/resources/application.yaml)
2. **Register service instances.** The API gateway and the merchant, payment, operations and vault services include Eureka clients. Their shared local configuration points to `http://localhost:8761/eureka/` and prefers an IP address when advertising an instance. Clients register under their application names, renew their registrations with heartbeats and fetch registry updates. Config Service also includes a Eureka client. The five consuming applications bootstrap their configuration from a separate Config Server URL. [Shared client settings](https://github.com/chinmayjain571/razorpay-clone-config/blob/main/application.yml) · [Config Service](../config-service/README.md)
3. **Resolve a destination.** The gateway’s four default `lb://` routes use the registered domain service names. Internal calls can use the same registry. For example, the payment service’s Feign client targets `vault-service` by name when `VAULT_SERVICE_URI` is unset. [Gateway routes](https://github.com/chinmayjain571/razorpay-clone-config/blob/main/api-gateway-service.yml) · [Payment-to-vault client](../payment-service/src/main/java/com/project/razorpay/payment_service/client/VaultServiceClient.java)

## Kubernetes deployment

The checked-in Kubernetes deployment uses Service DNS and omits Discovery Service from its Kustomization. For the gateway and domain services, the shared `k8s` profile disables Spring Cloud discovery, Eureka registration and registry fetching. The gateway deployment supplies HTTP destinations such as `http://payment-service`, and the payment deployment points its vault client at `http://vault-service`. Both calls use Kubernetes Service names directly. [Kustomization](../k8-kubernetes/k8s/kustomization.yaml) · [Gateway deployment](../k8-kubernetes/k8s/services/api-gateway.yaml) · [Payment deployment](../k8-kubernetes/k8s/services/payment-service.yaml)

## Container Image

[chinmay189jain/razorpay-discovery-service](https://hub.docker.com/r/chinmay189jain/razorpay-discovery-service)

```sh
docker pull chinmay189jain/razorpay-discovery-service:latest
```

GitHub Actions invokes Jib directly to publish each selected `main` build with both `latest` and the full commit SHA. [Image workflow](../.github/workflows/backend-images.yml)

## Running locally

With JDK 23 installed, run the Maven Wrapper from the `discovery-service` directory in PowerShell.

```powershell
.\mvnw.cmd spring-boot:run
```

Open `http://localhost:8761/` for the Eureka dashboard. An empty registry is expected when only this module is running. After starting a client, inspect its registration from a second terminal.

```powershell
$registry = Invoke-RestMethod 'http://localhost:8761/eureka/apps' -Headers @{ Accept = 'application/json' }
$registry.applications.application | Select-Object -ExpandProperty name
```

Use `http://localhost:8761/actuator/health` to check the registry application’s health. Run `.\mvnw.cmd test` for the module’s application-context smoke test. [Context test](src/test/java/com/project/razorpay/discovery_service/DiscoveryServiceApplicationTests.java)
