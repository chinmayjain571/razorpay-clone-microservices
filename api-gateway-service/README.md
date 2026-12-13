# Razorpay Clone — API Gateway Service

[![Docker Hub image for API Gateway Service](https://img.shields.io/badge/Docker_Hub-Image-2496ED?logo=docker&logoColor=white)](https://hub.docker.com/r/chinmay189jain/razorpay-api-gateway-service)

The gateway is the HTTP entry point for merchant applications, hosted checkout and mock-bank callbacks. It decides which credential a caller may use for a particular method and path, verifies that credential, and forwards the request to the service that owns the operation. For example, checkout can initiate a payment for its bound order, while capture and refund management require merchant API credentials.

The implementation uses Java 23, Spring Boot 4.1.2, Spring Cloud 2025.1.4 and **Spring Cloud Gateway Server Web MVC**. Authentication runs in a servlet security filter. Redis supplies shared verification state, OpenFeign handles merchant key lookups, and Actuator exposes health and metrics. [Build definition](pom.xml) · [Shared library](../common-lib/README.md)

## Contents

[Request lifecycle](#request-lifecycle) · [Routes and access](#routes-and-access) · [Credential verification](#credential-verification) · [Failure handling](#failure-handling) · [Running locally and testing](#running-locally-and-testing) · [Container Image](#container-image) · [Kubernetes](#kubernetes)

## Request lifecycle

![Gateway path from route matching through credential verification and Redis to the four downstream services](docs/diagrams/gateway-routing.svg)

1. **Match the request.** The gateway compiles protected path patterns at startup and checks the most specific matching path and HTTP method first. When no protected rule matches, it checks the public allowlist. An unmatched private request has no permitted scheme. [Route matcher](src/main/java/com/project/razorpay/api_gateway_service/security/SecurityRouteMatcher.java) · [Gateway rules and route predicates](https://github.com/chinmayjain571/razorpay-clone-config/blob/main/api-gateway-service.yml)
2. **Authenticate once.** `GatewayAuthFilter` runs before Spring Security’s anonymous filter. Public requests pass through. For protected requests it dispatches to the handler for the allowed `Authorization` scheme, then sets a request-local principal. The chain is stateless and uses no login session. [Security chain](src/main/java/com/project/razorpay/api_gateway_service/security/WebSecurityConfig.java) · [Authentication filter](src/main/java/com/project/razorpay/api_gateway_service/security/GatewayAuthFilter.java)
3. **Forward to the owner.** The handler supplies scheme-specific identity headers through a servlet request wrapper. The gateway disables the shared inbound merchant-context filter and its own idempotency response filter. Downstream services consume the forwarded identity and handle eligible duplicate writes. [Request wrapper](src/main/java/com/project/razorpay/api_gateway_service/security/HeaderAugmentingRequestWrapper.java) · [Downstream idempotency filter](../common-lib/src/main/java/com/project/razorpay/common_lib/idempotency/IdempotencyFilter.java)

## Routes and access

| Destination | Operations | Gateway access |
|---|---|---|
| Merchant Service | Signup and login under `/v1/auth/**` | Public |
| Merchant Service | API keys and webhook configuration under `/v1/merchants/**` | Basic or Bearer for configured methods. The more specific `GET /v1/merchants/webhooks/checkout-return-url` requires Checkout. |
| Payment Service | Create an order, issue a checkout code, cancel an order, capture a payment, create or read refunds | Basic |
| Payment Service | Read an order (`GET` or `HEAD`), or get payment status (`GET`) | Basic or Checkout |
| Payment Service and Vault Service | `POST /v1/payments` and `POST /v1/vault/tokenize` | Checkout |
| Payment Service and Operations Service | Bank payment authorization or refund results, and settlement results | BankCallback on the configured POST routes |
| Gateway Actuator | `/actuator/health` and `/actuator/prometheus` | Public |

Routing predicates and security rules are separate. For example, `/v1/checkout/orders/{orderId}` appears in a payment route predicate but has no matching access rule. Hosted checkout reads orders at `/v1/orders/{orderId}`. Likewise, `/webhook/**` is a public forwarding rule to Operations. Outbound merchant webhook delivery is a separate operation owned by that service. [Checkout proxy routes](../checkout-frontend/vite.config.ts) · [Payment controller](../payment-service/src/main/java/com/project/razorpay/payment_service/controller/PaymentController.java)

## Credential verification

**Merchant API key · Basic.** The gateway reads key metadata from a five-minute Redis cache and calls Merchant Service’s internal key lookup on a miss. It checks that the key is enabled and verifies the secret with BCrypt, allowing the previous secret during its rotation grace period. A separate 30-second cache of successful checks reduces repeated BCrypt work. Successful requests forward merchant ID, key ID and environment. The configured fixed-window limit is 200 requests per minute per key. [API-key handler](src/main/java/com/project/razorpay/api_gateway_service/auth_handler/ApiKeyAuthHandler.java) · [Feign lookup](src/main/java/com/project/razorpay/api_gateway_service/client/ApiKeyLookupClient.java) · [Shared cache](../common-lib/src/main/java/com/project/razorpay/common_lib/cache/RedisApiKeyCache.java)

**Merchant session · Bearer.** JJWT verifies the signed token with the merchant service’s shared HMAC key. The gateway forwards the `merchant_id` and `role` claims as `X-Merchant-Id` and `X-User-Role`. Gateway access rules select schemes by path and method. The filter creates the principal with an empty authority list, so forwarding a role does not itself enforce a gateway role check. [JWT verifier](src/main/java/com/project/razorpay/api_gateway_service/auth_handler/JwtVerifier.java) · [Bearer handler](src/main/java/com/project/razorpay/api_gateway_service/auth_handler/JwtAuthHandler.java)

**Hosted checkout · Checkout.** Payment Service issues a code bound in Redis to one merchant and order. The gateway resolves that binding and applies a separate per-code limit of 60 requests per minute by default. For status reads, it checks the single `orderId` query value. Payment Service verifies the payment and order together. Payment initiation and tokenization require an `X-Idempotency-Key`, which the gateway scopes to the checkout code and operation before forwarding. [Code issuance](../payment-service/src/main/java/com/project/razorpay/payment_service/service/impl/CheckoutCodeServiceImpl.java) · [Checkout handler](src/main/java/com/project/razorpay/api_gateway_service/auth_handler/CheckoutCodeAuthHandler.java)

![Checkout card flow showing how the gateway binds a vault token to the merchant and order before payment initiation](docs/diagrams/checkout-card.svg)

For card payments the gateway buffers a successful vault tokenization response, binds the token hash to the merchant and order for the code’s remaining lifetime, then releases the response with `Cache-Control: no-store`. A subsequent card payment must present that token for the same binding. UPI and net banking share the order check and skip the card-token step. [Vault tokenization controller](../vault-service/src/main/java/com/project/razorpay/vault_service/controller/VaultController.java)

**Mock bank · BankCallback.** The gateway checks a dedicated API key and verifies an HMAC-SHA256 signature over the request metadata and exact body bytes. It checks timestamp freshness and claims the request ID in Redis to reject replays across gateway instances. It removes callback credentials, signing headers, merchant and key IDs, and the idempotency header before forwarding. Payment and Operations apply the result against their own records. [Callback verifier](src/main/java/com/project/razorpay/api_gateway_service/auth_handler/BankCallbackAuthHandler.java) · [Payment callback controller](../payment-service/src/main/java/com/project/razorpay/payment_service/controller/MockBankCallbackController.java)

## Failure handling

| Response | Example at the gateway |
|---|---|
| `400` / `413` | Invalid checkout payment input receives 400. The signed bank callback handler returns 413 for a body larger than 16 KiB. |
| `401` / `403` | Missing or invalid credentials receive 401. A recognized scheme that the route disallows receives 403. |
| `429` | The Basic or Checkout limit was exceeded. The response includes `Retry-After`. Accepted requests on these paths include limit and remaining-count headers. |
| `502` / `503` | An invalid tokenization response from Vault can produce 502. Unavailable Redis verification for checkout or signed callback replay protection produces 503. |

Authentication errors use `errorCode` and `errorDescription`. A merchant key lookup failure on a cache miss follows the invalid-key path and can appear to the caller as 401. By contrast, checkout verification explicitly reports store unavailability. These differences matter when diagnosing an authentication error during a dependency outage. [Gateway filter](src/main/java/com/project/razorpay/api_gateway_service/security/GatewayAuthFilter.java)

## Running locally and testing

1. Use JDK 23. From the microservices repository root in PowerShell, install the shared JAR and enter the gateway module.

   ```powershell
   cd common-lib
   .\mvnw.cmd install
   cd ..\api-gateway-service
   ```

2. Start Config Service and supply the shared and gateway-specific YAML. The gateway’s required Config Server import defaults to `http://localhost:8888` and can be overridden with `CONFIG_SERVER_URL`. For normal local routing, start Eureka, Redis and the downstream services. The four default `lb://` routes and the named merchant Feign client use service discovery. [Gateway bootstrap](src/main/resources/application.yaml) · [Config Service](../config-service/README.md) · [Discovery Service](../discovery-service/README.md)
3. Supply `JWT_SECRET` to match Merchant Service, and `RAZORPAY_MOCK_BANK_CALLBACK_API_KEY` and `RAZORPAY_MOCK_BANK_CALLBACK_SIGNING_SECRET` to match the bank. Use the process environment or the optional Java properties file selected by `RAZORPAY_ENV_FILE` (default `./.env`). Start the gateway on its configured port, 8080.

   ```powershell
   .\mvnw.cmd spring-boot:run
   ```

Open `http://localhost:8080/actuator/health` for health or `/actuator/prometheus` for metrics. With the same configuration available, run `.\mvnw.cmd test` from this module. The checked-in test loads the Spring context. [Test source](src/test/java/com/project/razorpay/api_gateway_service/ApiGatewayServiceApplicationTests.java)

## Container Image

[chinmay189jain/razorpay-api-gateway-service on Docker Hub](https://hub.docker.com/r/chinmay189jain/razorpay-api-gateway-service)

```sh
docker pull chinmay189jain/razorpay-api-gateway-service:latest
```

The module binds Jib 3.5.2 to Maven’s `package` phase. For selected gateway builds on `main`, the backend workflow installs `common-lib`, compiles the gateway and invokes Jib to publish the image with both `latest` and the full commit SHA. [Image workflow](../.github/workflows/backend-images.yml)

## Kubernetes

In `razorpay-core`, the `k8s` profile disables Eureka for the gateway. The deployment sets explicit HTTP destinations for all four Kubernetes Services and configures the merchant Feign URL separately. It loads JWT and callback credentials from Secrets and excludes the shared outbound mock-bank client. One replica listens on port 8080, with readiness checked at `/actuator/health`. The NodePort Service maps port 30080 to service port 80 and container port 8080. The manifest references `:latest` with `imagePullPolicy: Always`, so deploying it as written requires that tag to be published. [Gateway deployment and Service](../k8-kubernetes/k8s/services/api-gateway.yaml) · [Cluster configuration](../k8-kubernetes/k8s/infra/configmap.yaml)
