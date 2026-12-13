# Razorpay Clone — Microservices

![Java 23](https://img.shields.io/badge/Java-23-315D83) ![Spring Boot 4.1.2](https://img.shields.io/badge/Spring_Boot-4.1.2-487F32) ![React 19](https://img.shields.io/badge/React-19-176B87) ![Apache Kafka](https://img.shields.io/badge/Apache_Kafka-event_streaming-333333) ![Kubernetes](https://img.shields.io/badge/Kubernetes-Minikube-326CE5)

A payment gateway built with **Java, Spring Boot and React**. A merchant creates an order, the customer pays through hosted checkout, and a simulated bank reports the authorization result. The merchant verifies the result through the API while background workers deliver signed webhooks and prepare settlements.

This project takes the four business domains of the [modular monolith](https://github.com/chinmayjain571/razorpay-clone-monolithic) and gives each its own service and PostgreSQL database. A central design problem is how to let a customer retry a payment while allowing **only one successful capture per order**, even when bank callbacks arrive concurrently.

This independent learning project is inspired by Razorpay and has no affiliation with it. The demonstrations use test data and simulated bank authorizations.

## Payment demonstrations

### Card payment flow

A customer places a ₹50,000 order in Mock Merchant, enters test card details in hosted checkout and completes the verification step at Mock Bank. Checkout shows the payment result before the browser returns to the store, where the merchant verifies the payment and receives a confirmation notification.

![Card checkout from order creation through bank verification to the merchant’s successful payment page](.github/screenshots/card-payment-flow.gif)

### Net banking payment flow

For a ₹1,00,000 order, the customer selects net banking, signs in to the demo bank, reviews the amount and confirms payment. The browser returns to the merchant’s order summary with the verified result.

![Net banking checkout with demo bank sign-in, payment review and the merchant’s final confirmation](.github/screenshots/netbanking-payment-flow.gif)

## Contents

[Architecture](#system-architecture) · [Capabilities](#business-capabilities) · [Modules and images](#modules-and-images) · [Engineering decisions](#engineering-decisions) · [Technology](#technology-stack) · [Repositories](#project-ecosystem) · [Run locally](#run-locally) · [Image publishing](#image-publishing) · [Kubernetes and observability](#kubernetes-and-observability)

## System architecture

![Customer and merchant traffic through the API Gateway, four domain services and their databases, HTTP integrations, event delivery, configuration, discovery and telemetry](.github/diagrams/system-architecture.svg)

[Editable Mermaid source](.github/diagrams/system-architecture.mmd) · [Gateway routing](api-gateway-service/docs/diagrams/gateway-routing.svg) · [Checkout flow](checkout-frontend/docs/diagrams/checkout-flow.svg) · [Kubernetes deployment](k8-kubernetes/docs/diagrams/kubernetes-architecture.svg)

**The browser return and the bank callback serve different purposes.** Mock Bank reports the customer’s decision to Payment through the gateway. The browser returns to checkout, which queries payment status and posts the order and payment IDs to the merchant. Mock Merchant checks the order against its session and verifies both IDs through the gateway. A signed webhook can arrive independently of the browser.

**Data ownership follows the business operation.** Merchant owns customer and account records. Vault owns card material. Payment owns orders, attempts and refunds. Operations owns delivery attempts, settlements and refund allocations. Services exchange identifiers and call owner APIs through OpenFeign. Kafka carries committed business events to consumers that can work after the original request completes.

## Business capabilities

| Domain | Implemented behavior |
| --- | --- |
| Merchant accounts | Register a business and owner, authenticate with a JWT, issue and rotate API keys, resolve customers and configure checkout returns and webhook subscriptions. |
| Orders and checkout | Create orders in integer minor units, track receipt references and expiry, issue short-lived checkout codes and resume a payable order after an abandoned attempt. |
| Payment methods | Tokenize cards in Vault. Payment opens UPI and net banking sessions, while Vault opens card sessions. Checkout follows the bank redirect and recovers the result on return. |
| Payment lifecycle | Record authorization and capture transitions, handle repeated callbacks, support manual capture of an authorized payment, cancel eligible orders and process full refund requests. |
| Merchant notifications | Filter subscriptions by event type, sign the serialized request, schedule retries and preserve exhausted deliveries for inspection. |
| Settlement and accounting | Select eligible captures, calculate merchant payouts, track transfer registration and callbacks, and offset eligible refunds against later settlements. |

The [Mock Bank](https://github.com/chinmayjain571/mock-bank-service) demo covers checkout authorization. [Refund processing](payment-service/README.md#refunds-and-cancellation) and [settlement processing](operations-service/README.md#merchant-settlements) describe the gateway’s own state transitions, accounting and bank integration contracts.

## Modules and images

Each module name opens its implementation guide. The seven backend applications have separate Docker Hub repositories.

| Module | Responsibility | Docker Hub |
| --- | --- | --- |
| [`config-service`](config-service/README.md) | Serve Git-backed configuration to five Spring clients. | [Config](https://hub.docker.com/r/chinmay189jain/razorpay-config-service) |
| [`discovery-service`](discovery-service/README.md) | Register and discover local service instances with Eureka. | [Discovery](https://hub.docker.com/r/chinmay189jain/razorpay-discovery-service) |
| [`common-lib`](common-lib/README.md) | Share contracts, merchant context, auditing, Redis utilities and bank clients as a Maven JAR. | — |
| [`api-gateway-service`](api-gateway-service/README.md) | Route requests, authenticate callers, enforce checkout scope and apply rate limits. | [API Gateway](https://hub.docker.com/r/chinmay189jain/razorpay-api-gateway-service) |
| [`merchant-service`](merchant-service/README.md) | Manage merchants, owners, credentials, customers and subscriptions. | [Merchant](https://hub.docker.com/r/chinmay189jain/razorpay-merchant-service) |
| [`vault-service`](vault-service/README.md) | Encrypt card numbers, issue tokens and initiate card authorization. | [Vault](https://hub.docker.com/r/chinmay189jain/razorpay-vault-service) |
| [`payment-service`](payment-service/README.md) | Coordinate orders, checkout access, payment attempts, capture and refunds. | [Payment](https://hub.docker.com/r/chinmay189jain/razorpay-payment-service) |
| [`operations-service`](operations-service/README.md) | Deliver webhooks, settle payments and account for refunds. | [Operations](https://hub.docker.com/r/chinmay189jain/razorpay-operations-service) |
| [`checkout-frontend`](checkout-frontend/README.md) | Present payment methods and manage redirects, retries and status recovery. | — |
| [`observability`](observability/README.md) | Run local metrics, dashboards and tracing with Docker Compose. | — |
| [`k8-kubernetes`](k8-kubernetes/README.md) | Deploy the backend and supporting infrastructure on Minikube. | — |

## Engineering decisions

### One capture across multiple attempts

The [React checkout](checkout-frontend/src/App.tsx) reuses the payload and idempotency key when retrying an uncertain payment request. A new attempt gets a new key. Before a bank redirect, [checkout saves the return context](checkout-frontend/src/data/checkoutReturn.ts) in tab-scoped storage without card details or tokens.

- **Repeated request.** The shared [idempotency filter](common-lib/src/main/java/com/project/razorpay/common_lib/idempotency/IdempotencyFilter.java) claims a key in Redis and replays eligible responses. PostgreSQL separately enforces merchant-scoped uniqueness for payment and refund keys.
- **Competing attempts.** [Automatic and manual capture](payment-service/src/main/java/com/project/razorpay/payment_service/service/impl/PaymentServiceImpl.java) acquire pessimistic locks in the same order, first the order and then the payment. Both check the order’s status and prior capture history. A successful capture records `CAPTURED` and marks the order `PAID` in one transaction.
- **Late approval.** If a different attempt already paid the order, Payment retains the authorization reference and records a local `CANCELLED` transition with `ORDER_ALREADY_PAID`. Local cancellation skips capture without reversing the bank authorization.

[Payment attempt sequence](payment-service/docs/diagrams/payment-attempt.svg) · [Payment state machine](payment-service/docs/diagrams/payment-states.svg)

### Authorization across transaction boundaries

The [authorization recorder](payment-service/src/main/java/com/project/razorpay/payment_service/saga/PaymentAuthorizationRecorder.java) commits the attempt before the processor call. A [method router](payment-service/src/main/java/com/project/razorpay/payment_service/gateway/PaymentGatewayRouter.java) selects the card, UPI or net banking adapter. A subsequent transaction saves the processor outcome. If routing throws, a compensating transaction records failure, transition history and an outbox event.

This saga-style sequence keeps the initial order lock out of the bank round trip. HTTP timeouts bound network waits, circuit breakers limit calls to failing dependencies, and separate thread-pool bulkheads isolate payment methods. [Operations](operations-service/src/main/java/com/project/razorpay/operations_service/settlement/SettlementIntegrationGateway.java) applies retries to selected service calls during settlement.

### Security at each boundary

| Boundary | How the implementation protects it |
| --- | --- |
| Merchant and checkout | The [gateway filter](api-gateway-service/src/main/java/com/project/razorpay/api_gateway_service/security/GatewayAuthFilter.java) selects credentials by route and HTTP method. Merchant integrations use HTTP Basic with an API key pair. Account management also accepts a Bearer JWT. Checkout receives a code bound to the merchant and order. Fixed-window limits apply separately to API keys and checkout codes. |
| Credentials | Merchant stores BCrypt hashes and allows a 24-hour grace period for the previous secret after rotation. It evicts cached key metadata so the gateway can reload the current record. [Key rotation](merchant-service/docs/diagrams/key-rotation.svg) |
| Card data | [Vault](vault-service/src/main/java/com/project/razorpay/vault_service/service/impl/VaultServiceImpl.java) encrypts each card number with a fresh AES-GCM data key and wraps that key with a master key. Payment receives a token. The gateway binds the token hash to the checkout context. |
| Bank callbacks | The [callback handler](api-gateway-service/src/main/java/com/project/razorpay/api_gateway_service/auth_handler/BankCallbackAuthHandler.java) checks the bank credential, HMAC-SHA256 signature and timestamp, then claims the request ID in Redis to reject replays. |

### Event delivery and settlement accounting

1. **Publish committed events.** Payment and Operations write outbox rows alongside business changes. A [poller](payment-service/src/main/java/com/project/razorpay/payment_service/outbox/OutboxPoller.java) publishes asynchronously to Kafka. Broker acknowledgement and the database update commit separately, so consumers can see a repeated event.
2. **Deliver independently.** Operations signs the webhook body with HMAC-SHA256. Redis sorted sets index deliveries by due time. ShedLock coordinates scheduled polls, while the [dispatcher](operations-service/src/main/java/com/project/razorpay/operations_service/webhook/WebhookDeliveryScheduler.java) uses virtual threads and a semaphore to bound concurrent sends. A seventh failed attempt moves the delivery to `DEAD` with a linked dead-letter record.
3. **Settle eligible payments.** Operations requests unsettled captures from Payment and prepares a payout before submitting a transfer. A successful callback triggers a separate HTTP update to Payment. That update and the local settlement transaction commit independently. [Settlement sequence](operations-service/docs/diagrams/settlement-transfer.svg)
4. **Account for refunds.** A [separate consumer](operations-service/src/main/java/com/project/razorpay/operations_service/settlement/refund/RefundSettlementKafkaConsumer.java) tracks processed refunds by refund ID. Once the original payment belongs to a processed settlement, Operations can reserve offsets against future payouts. An outstanding balance can span several settlements.

[Transactional outbox](payment-service/docs/diagrams/outbox-delivery.svg) · [Webhook delivery](operations-service/docs/diagrams/webhook-delivery.svg) · [Refund allocation](operations-service/docs/diagrams/refund-allocation.svg)

## Technology stack

| Area | Technologies |
| --- | --- |
| Backend | Java 23, Spring Boot 4.1.2 for the seven applications, Spring MVC, Spring Data JPA, Hibernate, MapStruct, Lombok |
| Service integration | Spring Cloud 2025.1.4, Gateway Server Web MVC, Config Server, Eureka, LoadBalancer, OpenFeign |
| Hosted checkout | React 19, TypeScript, Vite 8, Tailwind CSS 4, Fetch API |
| Persistence and events | PostgreSQL, Redis, Spring Kafka, Apache Kafka |
| Security and resilience | Spring Security, JJWT, BCrypt, AES-GCM, HMAC-SHA256, Resilience4j, ShedLock |
| Observability | Spring Boot Actuator, Micrometer, Brave, Prometheus, Grafana, Zipkin |
| Build and deployment | Maven Wrapper, npm, GitHub Actions, Jib, Docker Compose, Kubernetes, Kustomize, Minikube |

## Project ecosystem

| Repository | Role |
| --- | --- |
| [razorpay-clone-microservices](https://github.com/chinmayjain571/razorpay-clone-microservices) | This repository contains the backend services, hosted checkout and deployment tooling. |
| [razorpay-clone-monolithic](https://github.com/chinmayjain571/razorpay-clone-monolithic) | The original Spring Boot application keeps the four domains in one process. Its in-process Vault call became an internal HTTP request, and settlement updates now cross a database boundary. |
| [razorpay-clone-config](https://github.com/chinmayjain571/razorpay-clone-config) | Shared and service-specific YAML for local execution and the `k8s` profile. |
| [mock-merchant-service](https://github.com/chinmayjain571/mock-merchant-service) | Demo storefront that creates orders, verifies payment returns and receives signed webhooks. |
| [mock-bank-service](https://github.com/chinmayjain571/mock-bank-service) | Demo bank that opens authorization sessions, hosts approval pages and calls the gateway. |

## Run locally

Use **JDK 23**, the included Maven wrappers, **Node.js 22.12+** and npm. Check out this repository, Mock Merchant and Mock Bank. Config Service needs Git read access to `razorpay-clone-config`. The modular monolith is independent of this startup sequence.

### 1. Prepare the infrastructure

Use the default local profile. Start PostgreSQL on `5432`, Redis on `6379` and Kafka with a host listener on `29092`. Create `razorpay-merchant-db`, `razorpay-payment-db`, `razorpay-vault-db` and `razorpay-operations-db`. Give each configured database user permission to create and update tables. Hibernate uses `ddl-auto: update`.

Make the Kafka topics `order.events`, `payment.events`, `refund.events` and `settlement.events` available. The [central configuration guide](https://github.com/chinmayjain571/razorpay-clone-config) covers the service YAML files, property precedence and environment overrides.

### 2. Supply local settings

Use process environment variables or private Java properties files. Config Service reads `RAZORPAY_CONFIG_ENV_FILE` and the five clients read `RAZORPAY_ENV_FILE`. Both default to `./.env` relative to the process working directory.

| Component | Settings to supply |
| --- | --- |
| [Config Service](config-service/README.md#running-locally) | `GIT_URL`, `GIT_USERNAME` and `GIT_TOKEN` for the configuration repository’s `main` branch. |
| Four domain services | Each uses `RAZORPAY_DB_PASSWORD` for its own database. Merchant needs `WEBHOOK_SECRET_ENCRYPTION_KEY` and Vault needs `VAULT_MASTER_KEY`, both Base64-encoded AES keys. |
| Gateway and Merchant | Share `JWT_SECRET` for issuing and verifying merchant sessions. |
| Bank integration | Match `RAZORPAY_MOCK_BANK_API_KEY` and `RAZORPAY_MOCK_BANK_SIGNING_SECRET` in Payment, Vault and Operations to Mock Bank’s session credentials. Match the gateway’s `RAZORPAY_MOCK_BANK_CALLBACK_API_KEY` and `RAZORPAY_MOCK_BANK_CALLBACK_SIGNING_SECRET` to the bank’s callback pair. Mock Bank uses the same names without the `RAZORPAY_` prefix. |

### 3. Start the services

From the microservices repository root, install the shared library once. Repeat after changing `common-lib`.

```powershell
Push-Location common-lib
.\mvnw.cmd install
Pop-Location
```

Run `.\mvnw.cmd spring-boot:run` **inside each Java module or supporting repository**, in separate terminals. Wait for Config Service to serve its Git configuration before starting the clients.

| Order | Working directories | Local ports |
| --- | --- | --- |
| 1 | `discovery-service`, `config-service` | [Eureka](http://localhost:8761) · Config `8888` |
| 2 | `merchant-service`, `vault-service`, `payment-service`, `operations-service` | `9010`, `9040`, `9020`, `9030` |
| 3 | `api-gateway-service` | [Gateway 8080](http://localhost:8080/actuator/health) |
| 4 | `mock-bank-service` | `8086`. Set `CHECKOUT_RETURN_URL` to `http://localhost:3000/checkout/return`. |

Start [hosted checkout](checkout-frontend/README.md#running-locally) in another terminal from the microservices root. [Vite](checkout-frontend/vite.config.ts) proxies API requests to `http://localhost:8080` by default.

```powershell
Set-Location checkout-frontend
npm ci
npm run dev
```

### 4. Connect the demo merchant

1. Through the gateway on `8080`, use [Merchant’s HTTP API](merchant-service/README.md#http-api) to sign up, log in and issue a test API key. Configure a `PAYMENT_STATUS_CHANGED` subscription with checkout return URL `http://localhost:8085/payments/return` and webhook target `http://localhost:8085/webhooks/razorpay`.
2. In [Mock Merchant](https://github.com/chinmayjain571/mock-merchant-service), set `RAZORPAY_GATEWAY_URL` to `http://localhost:8080` and `RAZORPAY_CHECKOUT_URL` to `http://localhost:3000`. Supply the issued `RAZORPAY_KEY_ID`, `RAZORPAY_KEY_SECRET` and `RAZORPAY_WEBHOOK_SECRET` privately. Run `.\mvnw.cmd spring-boot:run` from its root.
3. Open [the storefront](http://localhost:8085/), enter an INR amount and select **Order Now**. Use test data, authorize at Mock Bank and check the verified result back at the store. The separate webhook notification exercises the Kafka and Operations path.

## Image publishing

The [GitHub Actions workflow](.github/workflows/backend-images.yml) runs on pushes to `main` and supports manual dispatch on `main`. It compares the push range, excludes `README.md` files and selects changed backend modules. A `common-lib` change selects the gateway and four domain services. A workflow change, a manual run or an unavailable base commit selects all seven applications.

Each matrix job installs the shared JAR if needed, then runs Maven Jib for one application. It builds with JDK 23, uses an Eclipse Temurin 25 JRE base image and publishes the commit SHA and `latest` tags to the [Docker Hub repositories](#modules-and-images).

```sh
docker pull chinmay189jain/razorpay-payment-service:latest
```

Deployment is manual. The Kubernetes manifests use `:latest` with `imagePullPolicy: Always`. Make sure all six deployment images have that tag before starting the cluster. Publishing an image leaves existing pods running until they are replaced.

## Kubernetes and observability

**Minikube.** The [Kustomize bundle](k8-kubernetes/k8s/kustomization.yaml) deploys six application Deployments and six infrastructure StatefulSets in `razorpay-core`. Service DNS replaces local Eureka lookups. ConfigMaps and Secrets supply runtime settings, readiness probes check `/actuator/health`, and five persistent volume claims back PostgreSQL, Redis, Kafka, Prometheus and Grafana. The gateway exposes NodePort `30080`. Checkout and the demo applications remain on the host. [Deployment guide](k8-kubernetes/README.md) · [Cluster diagram](k8-kubernetes/docs/diagrams/kubernetes-architecture.svg)

**Local telemetry.** Prometheus scrapes `/actuator/prometheus` every five seconds on the gateway and four domain services. Grafana queries Prometheus, while Micrometer Tracing and Brave report sampled spans to Zipkin. To keep port `3000` available for checkout, start only metrics and tracing from the repository root.

```powershell
docker compose -f observability/docker-compose.yml up -d prometheus zipkin
```

Check [Prometheus targets](http://localhost:9090/targets), submit a payment and search [Zipkin](http://localhost:9411) for `api-gateway-service`. To include Grafana, free host port `3000` and follow the [observability guide](observability/README.md). [Telemetry diagram](observability/docs/diagrams/observability-architecture.svg)
