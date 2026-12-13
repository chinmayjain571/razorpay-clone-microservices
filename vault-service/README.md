# Razorpay Clone — Vault Service

[![Docker Hub image for Vault Service](https://img.shields.io/badge/Docker_Hub-Image-2496ED?logo=docker&logoColor=white)](https://hub.docker.com/r/chinmay189jain/razorpay-vault-service)

Vault Service exchanges card details for an opaque token. Hosted checkout can then initiate a payment using that token, and Payment Service can request a bank session without receiving the card number. Vault owns the encrypted card and token records in PostgreSQL. Mock Bank handles customer authorization, and Payment Service owns the payment state.

Built with Java 23, Spring Boot 4.1.2, Spring MVC, Spring Data JPA and Spring Cloud 2025.1.4. The shared library supplies request-scoped merchant identity, AES key wrapping, Redis idempotency, JPA auditing and the HTTP client for Mock Bank. [Build definition](pom.xml) · [Shared library](../common-lib/README.md)

## Contents

[Tokenization and encryption](#tokenization-and-encryption) · [Card authorization](#card-authorization) · [HTTP API and trust boundaries](#http-api-and-trust-boundaries) · [Data model](#data-model) · [Concurrency and failures](#concurrency-and-failures) · [Running locally and testing](#running-locally-and-testing) · [Container Image](#container-image) · [Kubernetes](#kubernetes)

## Tokenization and encryption

1. **Validate card entry.** Vault checks the primary account number (PAN) for 13–19 digits and a valid Luhn checksum, the CVV for 3–4 digits, the expiry month for 1–12, and the year against the current year. The year check permits an earlier month in the current year. Supply a cardholder name of at least three characters. The database requires it even though the request’s length constraint alone permits null. [Request contract](src/main/java/com/project/razorpay/vault_service/dto/request/TokenizeRequest.java) · [Year validator](src/main/java/com/project/razorpay/vault_service/validation/ExpiryYearValidator.java)
2. **Encrypt the PAN.** For each new card, Vault generates a random 32-byte data encryption key (DEK) and encrypts the PAN with AES-GCM. A second AES-GCM encryptor wraps the DEK using the configured Base64-encoded master key. Both encryptors generate random 12-byte IVs. PostgreSQL holds the encrypted PAN and wrapped DEK alongside readable display and routing fields, including the last four digits, BIN, brand, expiry and cardholder name. The CVV is used only for input validation. [PAN encryptor](src/main/java/com/project/razorpay/vault_service/config/VaultEncryptionConfig.java) · [Master-key encryptor](../common-lib/src/main/java/com/project/razorpay/common_lib/config/AesEncryptionConfig.java)
3. **Issue the token.** One database transaction inserts the card and a merchant-associated token, optionally recording a customer UUID. The token uses a `tok_` prefix and 32 random bytes encoded with URL-safe Base64. The response includes the token, last four digits, detected brand and expiry. A fresh request creates a new card and token. [Tokenization implementation](src/main/java/com/project/razorpay/vault_service/service/impl/VaultServiceImpl.java) · [Token generator](../common-lib/src/main/java/com/project/razorpay/common_lib/util/RandomizerUtil.java)

The master key must remain available to decrypt existing records. The schema has no key-version column and the service exposes no key rotation or rewrapping operation. On charge, Vault clears the decrypted PAN byte array in a `finally` block. The processor also requires a Java string containing the PAN, so clearing that array does not erase every in-memory representation. [Vault implementation](src/main/java/com/project/razorpay/vault_service/service/impl/VaultServiceImpl.java)

## Card authorization

![Gateway forwards card entry to Vault, Payment requests a token-based charge, and Mock Bank reports authorization back through the gateway](docs/diagrams/card-authorization.svg)

Payment Service’s card adapter calls Vault over OpenFeign with the payment ID, token, amount and method details. Vault loads an unrevoked token, unwraps the DEK, decrypts the PAN and passes the PAN and expiry to the card processor. Two simulated card cases return a decline or expiry immediately. Otherwise the shared bank client posts to `/internal/bank-sessions`. The request contains the payment ID, method, amount and card details. When configured, the client adds bearer authentication and an HMAC-SHA256 signature over the request metadata and body. [Payment adapter](../payment-service/src/main/java/com/project/razorpay/payment_service/gateway/adapter/CardPaymentAdapter.java) · [Card processor](src/main/java/com/project/razorpay/vault_service/processor/CardPaymentProcessor.java) · [Bank session client](../common-lib/src/main/java/com/project/razorpay/common_lib/mockbank/MockBankSessionClient.java) · [Request signer](../common-lib/src/main/java/com/project/razorpay/common_lib/mockbank/MockBankRequestSigner.java)

Mock Bank checks its demo card set and expiry. A valid session yields a `PENDING` result with the session ID as the processor reference and a browser redirect URL. After the customer approves or cancels on the bank page, Mock Bank sends the authorization result through the gateway to Payment Service. Vault’s work ends with session creation. [Mock Bank authorization flow](https://github.com/chinmayjain571/mock-bank-service#authorization-flow) · [Payment callback controller](../payment-service/src/main/java/com/project/razorpay/payment_service/controller/MockBankCallbackController.java)

## HTTP API and trust boundaries

| Caller | Method and path | Contract |
|---|---|---|
| Hosted checkout via API Gateway | `POST /v1/vault/tokenize` | Requires checkout authorization and `X-Idempotency-Key` at the gateway. Vault uses the forwarded merchant identity and returns HTTP 201 with the token and card display fields. |
| Payment Service via Feign | `POST /internal/vault/charge` | Accepts `paymentId`, `token`, `amount` and `methodDetails`. Returns a processor result for a known active token. A missing or revoked token raises HTTP 404. |

**Checkout scope.** The gateway binds a hash of the returned token to the merchant and order in Redis for the checkout code’s remaining lifetime. It checks that binding on card payment initiation and sends the tokenization response with `Cache-Control: no-store`. Vault’s persisted token has a separate lifecycle. The repository filters on `revoked_at IS NULL` and exposes no expiry policy. The controllers expose no revoke or delete operation. [Gateway checkout handler](../api-gateway-service/src/main/java/com/project/razorpay/api_gateway_service/auth_handler/CheckoutCodeAuthHandler.java) · [Active-token query](src/main/java/com/project/razorpay/vault_service/repository/CardTokenRepository.java)

**Service boundary.** Vault’s public controller requires merchant context supplied by the gateway. Its internal charge route is called directly by Payment Service and has no public gateway route. The charge lookup uses the token alone and does not independently compare the merchant or customer. Access to the internal service is therefore part of the trust boundary. [Public controller](src/main/java/com/project/razorpay/vault_service/controller/VaultController.java) · [Internal controller](src/main/java/com/project/razorpay/vault_service/controller/InternalVaultController.java) · [Feign contract](../payment-service/src/main/java/com/project/razorpay/payment_service/client/VaultServiceClient.java) · [Gateway routes](https://github.com/chinmayjain571/razorpay-clone-config/blob/main/api-gateway-service.yml)

## Data model

![One vault card backs zero or more tokens. Each token references exactly one vault card.](docs/diagrams/vault-data-model.svg)

[`vault_card`](src/main/java/com/project/razorpay/vault_service/entity/VaultCard.java) holds the encrypted card and display fields. [`card_token`](src/main/java/com/project/razorpay/vault_service/entity/CardToken.java) has its own UUID primary key, a unique token and one required physical foreign key, `vault_card_id`. Its `merchant` and `customer` columns are logical UUID references to Merchant Service. The merchant is required, and the customer is optional. Both tables inherit creation and modification timestamps and auditor names. The charge query checks token revocation only, even though the card table also has a `deleted_at` column. [Detailed PostgreSQL schema](docs/diagrams/vault-schema.svg) · [Inherited audit fields](../common-lib/src/main/java/com/project/razorpay/common_lib/entity/BaseEntity.java)

PostgreSQL also checks that `brand` is one of `VISA`, `MASTERCARD`, `RUPAY` or `AMEX`. Both primary keys are single columns. [Card brands](../common-lib/src/main/java/com/project/razorpay/common_lib/enums/CardBrand.java)

## Concurrency and failures

| Boundary | Behavior |
|---|---|
| Repeated tokenization | The shared filter uses Redis to claim an idempotency key for 30 seconds. A concurrent request can receive HTTP 409. A completed successful response, including its token, is replayable for 24 hours under the same key. This cache and the PostgreSQL transaction have separate lifetimes. [Filter registration](src/main/java/com/project/razorpay/vault_service/config/WebSecurityConfig.java) · [Redis idempotency filter](../common-lib/src/main/java/com/project/razorpay/common_lib/idempotency/IdempotencyFilter.java) |
| Slow bank calls | A Resilience4j thread-pool bulkhead isolates card processing with 5 core threads, up to 10 threads and a queue of 20. The charge method joins the future inside its transaction, so the request and transaction still wait for the result. The bank client uses 2-second connect and 3-second read timeouts plus a circuit breaker. [Processor](src/main/java/com/project/razorpay/vault_service/processor/CardPaymentProcessor.java) · [Vault settings](https://github.com/chinmayjain571/razorpay-clone-config/blob/main/vault-service.yml) · [Shared settings](https://github.com/chinmayjain571/razorpay-clone-config/blob/main/application.yml) |
| Processor outcomes | A bank HTTP 422 becomes `CARD_DECLINED`. Missing or malformed session data yields `INVALID_BANK_SESSION`. Connection failures, an open circuit or a missing bank API key yield `BANK_SESSION_UNAVAILABLE`. Exceptions during decryption or processor execution become `VAULT_CHARGE_FAILED`. Payment Service maps returned failures to payment results and applies its own retry and circuit breaker around the Vault call. [Session client](../common-lib/src/main/java/com/project/razorpay/common_lib/mockbank/MockBankSessionClient.java) · [Payment adapter](../payment-service/src/main/java/com/project/razorpay/payment_service/gateway/adapter/CardPaymentAdapter.java) |

## Running locally and testing

1. Use JDK 23 and Maven. From the **microservices repository root**, install the shared JAR, then enter the module.

   ```powershell
   mvn -f common-lib/pom.xml install
   cd vault-service
   ```

2. Start Config Service on port 8888 and provision the PostgreSQL database `razorpay-vault-db` on port 5432. The configured database user needs permission to create and update tables. Start Redis on port 6379 for idempotent checkout requests and Eureka on port 8761 for local service discovery. The full card flow also uses hosted checkout, API Gateway, Payment Service, its merchant/order dependencies, and Mock Bank on port 8086. [Config Service](../config-service/README.md) · [Discovery Service](../discovery-service/README.md) · [Mock Bank setup](https://github.com/chinmayjain571/mock-bank-service#running-locally)
3. Supply `RAZORPAY_DB_PASSWORD`, `VAULT_MASTER_KEY` (a Base64-encoded AES key), `RAZORPAY_MOCK_BANK_API_KEY` and `RAZORPAY_MOCK_BANK_SIGNING_SECRET` using the environment or a private Java properties file. Match the bank credentials to Mock Bank. The bootstrap imports Config Server first, followed by the optional file at `RAZORPAY_ENV_FILE` (default `./.env`). Override `CONFIG_SERVER_URL` or `BANK_URL` when those services run elsewhere. [Bootstrap configuration](src/main/resources/application.yaml) · [Centralized configuration](https://github.com/chinmayjain571/razorpay-clone-config/blob/main/vault-service.yml)
4. Run `mvn spring-boot:run` from the module. Vault listens on port 9040. Check `http://localhost:9040/actuator/health`. With configuration and PostgreSQL available, run `mvn test` for the module’s Spring context smoke test. Its scope is application startup. It does not exercise tokenization or bank authorization. [Smoke test](src/test/java/com/project/razorpay/vault_service/VaultServiceApplicationTests.java)

## Container Image

[chinmay189jain/razorpay-vault-service on Docker Hub](https://hub.docker.com/r/chinmay189jain/razorpay-vault-service)

The workflow publishes a commit tag and a rolling `latest` tag. Once the first build publishing `latest` completes, use the same pull command as the other services.

```shell
docker pull chinmay189jain/razorpay-vault-service:latest
```

At verification, Docker Hub listed one active commit tag. To pull the currently published image before `latest` becomes available, resolve its tag from Docker Hub in PowerShell.

```powershell
$image = 'chinmay189jain/razorpay-vault-service'
$tags = Invoke-RestMethod "https://hub.docker.com/v2/repositories/$image/tags?page_size=1&ordering=last_updated"
docker pull "${image}:$($tags.results[0].name)"
```

On `main`, GitHub Actions selects Vault for relevant module or shared-library changes, installs `common-lib`, compiles with Java 23 and publishes through Maven Jib 3.5.2 using an Eclipse Temurin 25 JRE base. README-only edits are excluded from change detection. The module POM also binds Jib publication to Maven’s `package` phase. [Image workflow](../.github/workflows/backend-images.yml) · [Jib configuration](pom.xml)

## Kubernetes

The `razorpay-core` deployment runs one replica, pulls `latest` with `imagePullPolicy: Always`, and probes `/actuator/health` on port 9040 for readiness. The cluster Service exposes port 80. The `k8s` profile disables Eureka and points clients to service DNS. The ConfigMap points `BANK_URL` to the host-side Mock Bank for Minikube. Kubernetes Secret references supply the database password, vault master key and bank credentials. [Vault deployment and Service](../k8-kubernetes/k8s/services/vault-service.yaml) · [Shared ConfigMap](../k8-kubernetes/k8s/infra/configmap.yaml) · [Payment deployment](../k8-kubernetes/k8s/services/payment-service.yaml)
