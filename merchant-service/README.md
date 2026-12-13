# Razorpay Clone — Merchant Service

[![Docker Hub image for Merchant Service](https://img.shields.io/badge/Docker_Hub-Image-2496ED?logo=docker&logoColor=white)](https://hub.docker.com/r/chinmay189jain/razorpay-merchant-service)

Merchant Service manages business accounts, owner logins, API keys, customer records and webhook subscriptions. Payment Service consults it when an order includes customer details. Operations Service looks up delivery targets and settlement bank details here, and hosted checkout uses the merchant’s registered return URL to send the customer back to the store.

The service uses Java 23, Spring Boot 4.1.2, Spring MVC, Spring Data JPA, PostgreSQL and Redis. MapStruct maps entities to API responses, JJWT signs login tokens, and `common-lib` supplies request-scoped merchant identity, JPA auditing, error responses, cache contracts and encryption beans. [Build definition](pom.xml) · [Shared library](../common-lib/README.md)

## Contents

[Merchant onboarding](#merchant-onboarding) · [API key lifecycle](#api-key-lifecycle) · [Customers and webhook configuration](#customers-and-webhook-configuration) · [Data model](#data-model) · [HTTP API](#http-api) · [Running locally and testing](#running-locally-and-testing) · [Container Image](#container-image) · [Kubernetes](#kubernetes)

## Merchant onboarding

Signup checks the merchant email, creates an active merchant and saves its first application user with the `OWNER` role and a BCrypt password hash. Both inserts share a transaction, so an owner-creation failure rolls back the merchant. The database also enforces unique email addresses within the merchant and user tables. [Signup implementation](src/main/java/com/project/razorpay/merchant_service/service/impl/AuthServiceImpl.java) · [Merchant entity](src/main/java/com/project/razorpay/merchant_service/entity/Merchant.java)

Login verifies the password and returns a signed JWT valid for 100 minutes. The email is the subject, and the token includes the merchant ID and role. The API Gateway verifies the token and supplies the merchant context used by this service’s management controllers. Gateway policy also permits merchant Basic credentials on the management routes. The checkout return URL has a separate, checkout-code-only rule. [Token issuance](src/main/java/com/project/razorpay/merchant_service/security/JwtUtil.java) · [Gateway access rules](../api-gateway-service/README.md#routes-and-access)

## API key lifecycle

| Operation | What changes |
|---|---|
| Create | Generates a public key ID for `TEST` or `LIVE` and a random secret. The response includes the record UUID, the public key ID and the raw secret. PostgreSQL stores the BCrypt hash. |
| List | Returns the merchant’s key metadata, including environment and enabled status. The response omits the secret and its hash. |
| Rotate | Takes the record UUID, checks ownership and requires an enabled key. It keeps the public ID, installs a new hash and retains the immediately preceding hash with a 24-hour grace deadline. The response carries the new raw secret. |
| Revoke | The service method checks ownership, disables the record and evicts cached metadata. See the HTTP API section for the controller’s binding limitation. |

![API key rotation, cache invalidation and the gateway's next metadata lookup](docs/diagrams/key-rotation.svg)

The gateway caches key metadata in Redis for five minutes and fetches it from Merchant Service on a cache miss. Rotation and revocation evict that entry **inside** the database transaction. A concurrent lookup between eviction and commit can repopulate the cache with the previous row. The rotation path uses neither an entity version nor an explicit row lock. [Key lifecycle implementation](src/main/java/com/project/razorpay/merchant_service/service/impl/ApiKeyServiceImpl.java) · [Redis cache](../common-lib/src/main/java/com/project/razorpay/common_lib/cache/RedisApiKeyCache.java) · [Gateway key verification](../api-gateway-service/src/main/java/com/project/razorpay/api_gateway_service/auth_handler/ApiKeyAuthHandler.java)

## Customers and webhook configuration

**Customer lookup during order creation.** Payment Service sends the merchant ID and customer details to the internal find-or-create endpoint. Merchant Service returns an existing customer ID for the same merchant and email, creates a record on a miss, and returns no ID when the email is blank. An existing match keeps its original details. The lookup and insert are separate operations, and the schema has no unique constraint on the merchant/email pair, so concurrent first requests can create duplicates. [Customer service](src/main/java/com/project/razorpay/merchant_service/service/impl/CustomerServiceImpl.java) · [Payment-side caller](../payment-service/src/main/java/com/project/razorpay/payment_service/service/impl/OrderServiceImpl.java)

**Webhook delivery.** A configuration has a server-to-server target URL, a browser return URL and an event subscription. Creation generates a signing secret, returns it to the merchant and stores its AES-GCM ciphertext. Subsequent management reads omit the secret. For delivery, Operations requests enabled targets for one merchant and event. Merchant Service filters the comma-separated subscription case-insensitively and decrypts the matching secrets. Blank subscriptions and `ALL` match every event. Operations signs and sends the HTTP request and handles retries. [Configuration service](src/main/java/com/project/razorpay/merchant_service/service/impl/WebhookConfigServiceImpl.java) · [Target lookup](src/main/java/com/project/razorpay/merchant_service/service/impl/MerchantLookupServiceImpl.java) · [Operations consumer](../operations-service/src/main/java/com/project/razorpay/operations_service/webhook/WebhookKafkaConsumer.java)

**Checkout return.** Checkout asks for one distinct, nonblank browser return URL across the merchant’s enabled configurations. No match produces 404, conflicting URLs produce 409, and the selected value must be an absolute HTTP(S) URL without embedded credentials. The response uses `Cache-Control: no-store`. The update DTO requires a return URL, but the update implementation changes only the target URL and event types. [Repository query](src/main/java/com/project/razorpay/merchant_service/repository/WebhookConfigRepository.java) · [Checkout caller](../checkout-frontend/src/data/checkoutReturn.ts)

## Data model

![Merchant database with user, API key, customer and webhook configuration relationships](docs/diagrams/merchant-data-model.svg)

[View the full PostgreSQL schema, including column types and inherited audit fields.](docs/diagrams/merchant-schema.svg)

All five entities have UUID primary keys and inherit creation and modification audit fields. The user-to-merchant foreign key is nullable in the mapping, although signup always sets it. Keys, customers and webhook configurations require a merchant. The public API key ID is independently unique. Indexes support queries by merchant status, merchant/environment/key status, and merchant/webhook enabled status. Settlement reads use the bank details stored on the merchant record. [Entity mappings](src/main/java/com/project/razorpay/merchant_service/entity) · [Auditing configuration](src/main/java/com/project/razorpay/merchant_service/MerchantServiceApplication.java)

## HTTP API

Public paths below are reached through the gateway. The internal routes serve the named backend clients.

| Caller | Method and path | Purpose |
|---|---|---|
| Public | `POST /v1/auth/signup` · `POST /v1/auth/login` | Create a merchant and owner, or obtain a login token. |
| Merchant | `POST` or `GET /v1/merchants/api-keys` · `POST /v1/merchants/api-keys/{keyId}/rotate` | Create, list or rotate keys. The rotation parameter is the record UUID. |
| Merchant | `POST` or `GET /v1/merchants/webhooks` · `GET`, `PUT` or `DELETE /v1/merchants/webhooks/{id}` | Manage the merchant’s webhook configurations. |
| Hosted checkout | `GET /v1/merchants/webhooks/checkout-return-url` | Resolve the browser return destination for the authenticated checkout. |
| API Gateway | `GET /internal/api-keys/{keyId}` | Read verification metadata by **public key ID**. |
| Payment Service | `POST /internal/customers/find-or-create` | Resolve a merchant-scoped customer ID. |
| Operations Service | `GET /internal/merchants/{merchantId}/webhook-targets?eventType=…` | Resolve delivery targets for an event. |
| Operations Service | `GET /internal/merchants/active-ids` · `GET /internal/merchants/{merchantId}/settlement-bank-details` | Select active merchants and retrieve payout details. |

The revoke controller maps the literal suffix `/keyId` while declaring `@PathVariable UUID keyId`. A UUID-addressed DELETE endpoint is therefore unavailable in this revision. [API key controller](src/main/java/com/project/razorpay/merchant_service/controller/ApiKeyController.java) · [Other controllers](src/main/java/com/project/razorpay/merchant_service/controller)

## Running locally and testing

1. Use JDK 23. From the microservices repository root, install the shared JAR and enter the module.

   ```powershell
   cd common-lib
   .\mvnw.cmd install
   cd ..\merchant-service
   ```

2. Start Config Service and provision the PostgreSQL database `razorpay-merchant-db`. Local defaults use Config Server on port 8888, PostgreSQL on 5432 and Redis on 6379. The shared configuration enables Hibernate schema updates. Redis supports API-key cache invalidation. Start Eureka for discovery and the API Gateway to exercise authenticated merchant routes. [Config Service](../config-service/README.md) · [Merchant settings](https://github.com/chinmayjain571/razorpay-clone-config/blob/main/merchant-service.yml) · [Shared settings](https://github.com/chinmayjain571/razorpay-clone-config/blob/main/application.yml)
3. Supply `RAZORPAY_DB_PASSWORD`, `JWT_SECRET` (shared with the gateway) and `WEBHOOK_SECRET_ENCRYPTION_KEY` (a Base64-encoded AES key) through the process environment or a private Java properties file. `RAZORPAY_ENV_FILE` selects the file and defaults to `./.env`. Set `CONFIG_SERVER_URL` if Config Service is elsewhere. [Bootstrap configuration](src/main/resources/application.yaml)
4. Run `.\mvnw.cmd spring-boot:run`. Merchant Service listens on port 9010 by default. With the same configuration and database available, run `.\mvnw.cmd test` for the module’s Spring application-context smoke test. [Test source](src/test/java/com/project/razorpay/merchant_service/MerchantServiceApplicationTests.java)

## Container Image

[chinmay189jain/razorpay-merchant-service on Docker Hub](https://hub.docker.com/r/chinmay189jain/razorpay-merchant-service)

The workflow uses `latest` as the rolling tag. Use this command once the first build publishing that tag completes:

```sh
docker pull chinmay189jain/razorpay-merchant-service:latest
```

The module binds Jib 3.5.2 to Maven’s `package` phase. For selected builds on `main`, the GitHub Actions workflow installs `common-lib`, compiles the service and invokes Jib with both the commit SHA and `latest`. [Image workflow](../.github/workflows/backend-images.yml)

## Kubernetes

One replica runs in `razorpay-core`. The ClusterIP Service exposes port 80 and forwards to container port 9010. The deployment references `:latest` with `imagePullPolicy: Always` and probes `/actuator/health` for readiness. It imports the shared ConfigMap, obtains the merchant database password, JWT secret and webhook encryption key from a Kubernetes Secret, and excludes the shared outbound mock-bank client. [Deployment and Service](../k8-kubernetes/k8s/services/merchant-service.yaml) · [ConfigMap](../k8-kubernetes/k8s/infra/configmap.yaml)
