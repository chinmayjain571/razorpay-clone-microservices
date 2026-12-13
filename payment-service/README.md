# Razorpay Clone — Payment Service

[![Docker Hub image for Payment Service](https://img.shields.io/badge/Docker_Hub-Image-2496ED?logo=docker&logoColor=white)](https://hub.docker.com/r/chinmay189jain/razorpay-payment-service)

Payment Service manages orders, checkout access, payment attempts and full refunds. A single order can have several payment attempts, each with its own idempotency key and status history. Saving the bank session reference and redirect URL lets checkout resume an existing attempt when a customer retries.

The service uses Java 23, Spring Boot 4.1.2, Spring MVC, Spring Data JPA, PostgreSQL, Redis and Kafka. Spring Cloud 2025.1.4 provides configuration, discovery and OpenFeign integration. MapStruct builds API responses, Resilience4j isolates processor calls and ShedLock coordinates scheduled work. [Build definition](pom.xml) · [Shared library](../common-lib/README.md)

## Contents

[Architecture](#architecture) · [Orders and checkout](#orders-and-checkout) · [Payment lifecycle](#payment-lifecycle) · [Refunds and cancellation](#refunds-and-cancellation) · [Concurrency and idempotency](#concurrency-and-idempotency) · [Outbox and settlement](#outbox-and-settlement) · [Data model](#data-model) · [HTTP API](#http-api) · [Running locally and testing](#running-locally-and-testing) · [Container Image](#container-image) · [Kubernetes](#kubernetes)

## Architecture

![API Gateway and Operations call Payment Service, which uses Merchant, Vault, Mock Bank, PostgreSQL, Redis and Kafka](docs/diagrams/payment-architecture.svg)

The API Gateway authenticates merchants, resolves checkout codes and verifies bank callbacks. Payment Service consumes the forwarded merchant identity and scopes order, payment and refund queries to that merchant. Status reads also match the payment to its order. Operations Service uses a separate internal API to select settlement candidates and report completed payouts. [Gateway access rules](../api-gateway-service/README.md#routes-and-access) · [Merchant context](../common-lib/src/main/java/com/project/razorpay/common_lib/web/MerchantContextFilter.java) · [Settlement client](../operations-service/src/main/java/com/project/razorpay/operations_service/client/PaymentServiceClient.java)

## Orders and checkout

1. **Create the order.** The merchant supplies an amount in minor units and a currency, with an optional receipt, customer details, notes and expiry. Payment Service checks receipt uniqueness within the merchant account. When customer details are present, it asks Merchant Service to find or create the customer before opening the order transaction. This keeps the remote call outside the database transaction. [Order service](src/main/java/com/project/razorpay/payment_service/service/impl/OrderServiceImpl.java) · [Customer client](src/main/java/com/project/razorpay/payment_service/client/CustomerServiceClient.java)
2. **Issue checkout access.** Payment Service writes the `CREATED` order and its `ORDER_CREATED` outbox event in one PostgreSQL transaction. Before returning the order, checkout code and code expiry, it reserves a random code in Redis. Redis stores the merchant and order IDs under a SHA-256 hash of the code and manages the binding’s lifetime independently of PostgreSQL. [Order persistence](src/main/java/com/project/razorpay/payment_service/service/impl/OrderPersistenceService.java) · [Checkout store](../common-lib/src/main/java/com/project/razorpay/common_lib/checkout/CheckoutCodeStore.java)
3. **Resume checkout.** Orders expire after 30 minutes by default. For a `CREATED` or `ATTEMPTED` order, Payment Service caps each code’s lifetime at the shorter of 10 minutes and the time left on the order. The gateway resolves the binding without extending its expiry. Mock Merchant can request a fresh code while the order remains payable. [Code issuance](src/main/java/com/project/razorpay/payment_service/service/impl/CheckoutCodeServiceImpl.java) · [Mock Merchant](https://github.com/chinmayjain571/mock-merchant-service) · [Hosted checkout](../checkout-frontend/src/data/checkoutOrder.ts)

## Payment lifecycle

![Payment commits an attempt before bank registration, then saves the session and processes a verified callback in separate transactions](docs/diagrams/payment-attempt.svg)

### Record the attempt, then contact the bank

Payment first looks up an existing attempt by merchant and idempotency key. For a new attempt, it locks the merchant’s order for writing, verifies that the order is payable, increments its attempt count and sets it to `ATTEMPTED`. The service copies the amount from the order, creates the payment and records the transition to `AUTHORIZING`. That transaction commits before the processor call, releasing the order lock while the bank session opens. [Payment orchestration](src/main/java/com/project/razorpay/payment_service/service/impl/PaymentServiceImpl.java) · [Authorization recorder](src/main/java/com/project/razorpay/payment_service/saga/PaymentAuthorizationRecorder.java)

| Method | How the adapter opens a session |
|---|---|
| [Card](src/main/java/com/project/razorpay/payment_service/gateway/adapter/CardPaymentAdapter.java) | Hosted checkout tokenizes the card through Vault. The gateway checks that the token belongs to the checkout’s merchant and order. Payment passes the token to Vault over Feign. Vault decrypts the card and opens the bank session. |
| [UPI](src/main/java/com/project/razorpay/payment_service/processor/strategy/UpiPaymentProcessor.java) | The UPI processor opens a session through the shared Mock Bank client. The processor also supports a designated virtual payment address (VPA) for simulating rejection. |
| [Net banking](src/main/java/com/project/razorpay/payment_service/processor/strategy/NetBankingPaymentProcessor.java) | Checkout supplies the selected bank. The processor uses the shared session client and supports a designated bank code for simulating rejection. |

The router selects an adapter by payment method. Separate thread pools isolate UPI and net banking work, each with 5 core threads, a maximum of 10 and a queue of 20 tasks. The adapters wait for their processor results before returning. Vault isolates card processing in its own pool. The shared bank session client combines a circuit breaker with a 2-second connection timeout and a 3-second read timeout. [Router](src/main/java/com/project/razorpay/payment_service/gateway/PaymentGatewayRouter.java) · [Bank session client](../common-lib/src/main/java/com/project/razorpay/common_lib/mockbank/MockBankSessionClient.java) · [Vault card flow](../vault-service/README.md#card-authorization)

The Merchant and Vault Feign clients use 2-second connection and 5-second read timeouts. Resilience4j applies circuit breakers and retry policies of up to three attempts, 500 ms apart. The Merchant policy covers order creation, including persistence. The Vault policy covers card initiation. Adapters return business rejections as payment results, keeping them distinct from exceptions handled by the retry policy. [Service settings](https://github.com/chinmayjain571/razorpay-clone-config/blob/main/payment-service.yml) · [Adapter registration](src/main/java/com/project/razorpay/payment_service/config/PaymentAdapterConfig.java)

### Authorization and capture

![Payment moves from created to authorizing, then fails or proceeds through authorization and capture. Failed capture restores authorized status.](docs/diagrams/payment-states.svg)

- **Pending session.** A second transaction locks the payment and saves the bank session reference and redirect URL. Checkout saves the attempt before redirecting and checks its status when the customer returns. Payment stores method details as JSON. The response mapper removes the card token and includes the redirect URL only while the payment is `AUTHORIZING`. [Checkout client](../checkout-frontend/src/App.tsx) · [Response mapper](src/main/java/com/project/razorpay/payment_service/mapper/PaymentMapper.java)
- **Initiation failure.** A processor rejection moves the attempt to `FAILED` with the processor’s error details. If the router throws an exception, the authorization recorder locks the payment in a separate transaction, marks it failed and writes `PAYMENT_AUTHORIZATION_COMPENSATED` to the outbox. [Authorization recorder](src/main/java/com/project/razorpay/payment_service/saga/PaymentAuthorizationRecorder.java)
- **Bank result.** Mock Bank reports the customer’s authorization decision through the gateway, which verifies the callback credential, HMAC signature, timestamp and request ID. Payment locks the order before the payment and matches the session ID. Repeated callbacks for a resolved attempt return its saved status. Approval requires a bank reference. A decline or bank-page cancellation moves the attempt to `FAILED`. [Mock Bank](https://github.com/chinmayjain571/mock-bank-service) · [Callback authentication](../api-gateway-service/src/main/java/com/project/razorpay/api_gateway_service/auth_handler/BankCallbackAuthHandler.java) · [Callback controller](src/main/java/com/project/razorpay/payment_service/controller/MockBankCallbackController.java)
- **Capture.** Automatic capture on approval and manual capture of an `AUTHORIZED` payment both lock the order before the payment. Only one attempt can be captured per order. On success, the transaction records `CAPTURED`, marks the order `PAID` and writes the status event to the outbox. All three adapters simulate capture locally. [Capture implementation](src/main/java/com/project/razorpay/payment_service/service/impl/PaymentServiceImpl.java) · [Adapters](src/main/java/com/project/razorpay/payment_service/gateway/adapter)
- **Competing attempts.** If another attempt has already paid the order, a late approval retains the bank reference and authorization time. The service marks the local attempt `CANCELLED` with `ORDER_ALREADY_PAID` and publishes its status through the outbox. This does not reverse the bank authorization. A competing manual capture returns the same error code without calling the adapter.

The payment state machine validates each combination of current status and event before the transition service records it. For example, a failed capture returns the payment to `AUTHORIZED`, preserving the authorization for another capture attempt. [Payment state machine](src/main/java/com/project/razorpay/payment_service/statemachine/PaymentStateMachine.java)

## Refunds and cancellation

Payment Service handles a full refund in three stages. It reserves the captured amount, submits a signed registration request and applies the processor’s result through a callback. Each retry uses the original refund ID, so the processor can correlate repeated submissions. [Refund client](src/main/java/com/project/razorpay/payment_service/client/MockBankRefundClient.java)

![Unconfirmed refunds retry with the same ID. An accepted refund moves to processing. A bank result can also arrive before acceptance is saved.](docs/diagrams/refund-states.svg)

1. **Reserve the full amount.** The merchant supplies a reason and up to 20 notes. Payment Service locks the merchant’s payment, checks for `CAPTURED` or `SETTLED` status and verifies the amount, currency and original bank reference. It copies the full amount into a `PENDING` refund and writes `REFUND_CREATED` in the same transaction. A pending, processing or processed refund prevents a second reservation. After a failed refund, a merchant can submit a new request with a fresh key. [Request contract](src/main/java/com/project/razorpay/payment_service/dto/request/RefundRequest.java) · [Refund transaction executor](src/main/java/com/project/razorpay/payment_service/refund/RefundTransactionExecutor.java)
2. **Submit after commit.** For a direct refund request, Payment Service releases the payment lock before making the registration call. A valid processor reference moves the refund to `PROCESSING`. If registration remains unconfirmed, the service records `REFUND_INITIATION_UNCONFIRMED` and keeps the refund `PENDING`. A ShedLock-coordinated job retries up to 100 of the oldest pending refunds per run, with a two-second delay between runs. [Refund orchestration](src/main/java/com/project/razorpay/payment_service/service/impl/RefundServiceImpl.java) · [Retry job](src/main/java/com/project/razorpay/payment_service/refund/RefundInitiationRetryJob.java)
3. **Apply the result.** The callback handler verifies that the refund belongs to the payment, then locks the payment before the refund. A callback that arrives before registration is saved can establish the processor reference. Subsequent callbacks must match it. On success, one transaction marks the refund `PROCESSED` and the payment `REFUNDED`, stores the refund’s own bank reference and writes `REFUND_PROCESSED`. A negative result marks the refund `FAILED`. Matching repeats return the recorded terminal status. [Refund state machine](src/main/java/com/project/razorpay/payment_service/statemachine/RefundStateMachine.java) · [Callback transaction](src/main/java/com/project/razorpay/payment_service/refund/RefundTransactionExecutor.java)

**Order cancellation** uses the same reservation logic. Payment Service locks the order and checks for active attempts in `CREATED`, `AUTHORIZING`, `AUTHORIZED` or `CAPTURING`. Once those attempts resolve, cancellation can proceed. For captured or settled payments, the cancellation transaction creates or reuses full refund reservations and writes `ORDER_CANCELLED`. The scheduler submits pending refunds after commit. [Cancellation logic](src/main/java/com/project/razorpay/payment_service/service/impl/OrderServiceImpl.java)

## Concurrency and idempotency

| Boundary | What a repeat request observes |
|---|---|
| Redis response replay | The shared filter claims a supplied key for 30 seconds and returns HTTP 409 for an in-flight duplicate. It caches nonempty responses below HTTP 400 for 24 hours. A cache hit returns the original response. The payment status and refund endpoints return current state. |
| Checkout | The gateway scopes the required payment idempotency key to the checkout code and operation. The checkout-code endpoint bypasses response caching so a merchant can obtain fresh access when resuming an order. |
| PostgreSQL | Orders enforce receipt uniqueness per merchant. Payments and refunds each enforce uniqueness on the merchant and idempotency key. On a cache miss, the refund transaction also compares the payment ID, reason and notes before reusing a reservation. |
| Concurrent attempts | Pessimistic locks serialize updates to the order’s status and attempt count. An `ATTEMPTED` order remains payable, so checkout can use a new key for a distinct payment attempt. |

The shared idempotency store lets a write proceed if a Redis connection error interrupts the key claim. PostgreSQL still enforces the unique constraints. This fallback is specific to response replay. Checkout verification and scheduled locks require Redis. [Redis store](../common-lib/src/main/java/com/project/razorpay/common_lib/idempotency/RedisIdempotencyStore.java) · [Idempotency filter](../common-lib/src/main/java/com/project/razorpay/common_lib/idempotency/IdempotencyFilter.java) · [Checkout handler](../api-gateway-service/src/main/java/com/project/razorpay/api_gateway_service/auth_handler/CheckoutCodeAuthHandler.java) · [Order locks](src/main/java/com/project/razorpay/payment_service/repository/OrderRepository.java) · [Payment locks](src/main/java/com/project/razorpay/payment_service/repository/PaymentRepository.java)

## Outbox and settlement

![A scheduled poller publishes committed outbox rows to Kafka. Failures retry up to three attempts. Operations consumes events for webhooks and refund accounting.](docs/diagrams/outbox-delivery.svg)

The transactional outbox stores an event alongside the business change. Every five seconds by default, a Redis-backed ShedLock coordinates polling. The poller reads pending rows oldest first, tracks in-flight IDs locally and sends asynchronously with the merchant ID as the Kafka key. The envelope carries `eventType`, `aggregateType`, `aggregateId` and `data`. [Publisher](src/main/java/com/project/razorpay/payment_service/outbox/OutboxEventPublisher.java) · [Poller](src/main/java/com/project/razorpay/payment_service/outbox/OutboxPoller.java) · [Lock provider](src/main/java/com/project/razorpay/payment_service/config/SchedularLockConfig.java)

| Topic | Events emitted by Payment Service |
|---|---|
| `order.events` | `ORDER_CREATED`, `ORDER_CANCELLED` |
| `payment.events` | `PAYMENT_CREATED` after applying a processor result, `PAYMENT_AUTHORIZATION_COMPENSATED` on a router exception, `PAYMENT_STATUS_CHANGED` on callback resolution or explicit capture |
| `refund.events` | `REFUND_CREATED`, `REFUND_PROCESSING`, `REFUND_PROCESSED`, `REFUND_FAILED` |

The result handler marks an acknowledged event `PUBLISHED` in a separate transaction. Each failed send increments the attempt count and records the error. After three failures, the handler marks the event `FAILED` and the poller stops selecting it.

Kafka acknowledgement and the PostgreSQL update commit independently, so consumers can receive the same event more than once. Operations uses these topics for merchant webhooks. A separate consumer group handles `REFUND_PROCESSED` and uses the refund ID as the settlement adjustment’s primary key to prevent duplicate debits. [Result handler](src/main/java/com/project/razorpay/payment_service/outbox/OutboxResultHandler.java) · [Webhook consumer](../operations-service/src/main/java/com/project/razorpay/operations_service/webhook/WebhookKafkaConsumer.java) · [Refund accounting](../operations-service/src/main/java/com/project/razorpay/operations_service/settlement/refund/RefundSettlementKafkaConsumer.java)

**Settlement handoff.** Operations requests captured payments whose `settled_at` is null. Payment excludes rows with a `PENDING` or `PROCESSING` refund and locks the candidates for the duration of the lookup. When Operations reports a payout, Payment locks distinct payment IDs in sorted order and records `settled_at`. It moves `CAPTURED` payments to `SETTLED` and preserves `REFUNDED` for payments refunded while the payout was in progress. [Settlement lookup and update](src/main/java/com/project/razorpay/payment_service/service/impl/PaymentLookupServiceImpl.java) · [Adjustment accounting](../operations-service/src/main/java/com/project/razorpay/operations_service/settlement/refund/RefundSettlementAdjustmentService.java)

## Data model

![Order, payment, refund, transition histories and standalone outbox. Each pair of UK fields forms one composite unique key within its table.](docs/diagrams/payment-data-model.svg)

Each table has a UUID primary key. **The two UK fields in each business table form one composite unique constraint.** The four physical foreign keys connect payments to orders, refunds to payments and each transition log to its parent. Merchant and customer UUIDs refer to Merchant Service. The outbox uses a logical aggregate ID, so it has no foreign key to a specific business table.

The embedded `Money` value maps to integer `amount_units` and a currency string. All six tables inherit creation and modification audit fields. Each transition log captures the previous state, event, next state, actor and time. Payment transitions record `SYSTEM` as the actor. Refund transitions distinguish merchant requests from bank results. [Full PostgreSQL schema](docs/diagrams/payment-schema.svg) · [Entity mappings](src/main/java/com/project/razorpay/payment_service/entity) · [Audit fields](../common-lib/src/main/java/com/project/razorpay/common_lib/entity/BaseEntity.java) · [Payment transitions](src/main/java/com/project/razorpay/payment_service/statemachine/PaymentTransitionService.java) · [Refund transitions](src/main/java/com/project/razorpay/payment_service/statemachine/RefundTransitionService.java)

## HTTP API

Public and callback routes enter through API Gateway. The internal settlement endpoints are direct service calls and rely on trusted callers. [Gateway configuration](https://github.com/chinmayjain571/razorpay-clone-config/blob/main/api-gateway-service.yml) · [Controllers](src/main/java/com/project/razorpay/payment_service/controller)

| Access | Method and path | Result |
|---|---|---|
| Basic | `POST /v1/orders` | 201 with order, checkout code and code expiry |
| Basic or Checkout | `GET /v1/orders/{orderId}` | Checkout view with amount, receipt, status and expiry |
| Basic | `POST /v1/orders/{orderId}/checkout-code` | 201 with a fresh code |
| Basic | `POST /v1/orders/{orderId}/cancel` | Cancel the order and reserve eligible refunds |
| Checkout | `POST /v1/payments` | 201 with the attempt and redirect when available |
| Basic or Checkout | `GET /v1/payments/{paymentId}/status?orderId={orderId}` | Status for the matching payment and order |
| Basic | `POST /v1/payments/{paymentId}/capture` | Capture an authorized payment |
| Basic | `POST /v1/payments/{paymentId}/refunds` | 202 with refund state. Requires `X-Idempotency-Key` of 1–100 characters |
| Basic | `GET /v1/payments/{paymentId}/refunds` | Newest first, default page 0 and size 20, maximum size 100 |
| Basic | `GET /v1/payments/{paymentId}/refunds/{refundId}` | Read one refund |
| BankCallback | `POST /callbacks/bank/payments/{paymentId}/authorization-result` | Resolve authorization by session ID |
| BankCallback | `POST /callbacks/bank/payments/{paymentId}/refunds/{refundId}/result` | Resolve a refund by processor reference |
| Operations | `GET /internal/payments/unsettled-captured?merchantId={merchantId}` | Settlement candidates for one merchant |
| Operations | `POST /internal/payments/mark-settled` | Apply payout results to a list of payment UUIDs |

## Running locally and testing

1. Use JDK 23 and Maven. From the microservices repository root, install the shared library and enter the module.

   ```powershell
   mvn -f common-lib/pom.xml install
   cd payment-service
   ```

2. Start [Config Service](../config-service/README.md) on port 8888 and [Discovery Service](../discovery-service/README.md) on 8761. Create `razorpay-payment-db` in PostgreSQL on 5432 and grant the configured user permission to create and update tables. Hibernate uses `ddl-auto: update`. Run Redis on 6379 for checkout, response replay and scheduled locks, and Kafka on 29092 for event delivery. [Shared settings](https://github.com/chinmayjain571/razorpay-clone-config/blob/main/application.yml)
3. Supply `RAZORPAY_DB_PASSWORD`, `RAZORPAY_MOCK_BANK_API_KEY` and `RAZORPAY_MOCK_BANK_SIGNING_SECRET` through the environment or a private Java properties file. `RAZORPAY_ENV_FILE` defaults to `./.env`. Override `CONFIG_SERVER_URL` or `BANK_URL` for alternate hosts. Match the outbound bank credentials to Mock Bank and configure its callback credentials with the gateway. [Bootstrap](src/main/resources/application.yaml) · [Payment settings](https://github.com/chinmayjain571/razorpay-clone-config/blob/main/payment-service.yml) · [Mock Bank](https://github.com/chinmayjain571/mock-bank-service)
4. Run `mvn spring-boot:run`. Payment listens on port 9020. Check `http://localhost:9020/actuator/health`. Run `mvn test` with the configuration and database available for the [Spring context smoke test](src/test/java/com/project/razorpay/payment_service/PaymentServiceApplicationTests.java). To include the [capture regression tests](src/test/java/com/project/razorpay/payment_service/PaymentCaptureTests.java), set `PAYMENT_TEST_DB_URL` to the JDBC URL of a disposable PostgreSQL database accessible with the configured credentials. These tests commit data to exercise concurrent transactions.

For a manual checkout, start the gateway, Merchant Service, hosted checkout, Mock Bank and Mock Merchant. Add Vault for cards and Operations for webhook delivery. Create an order, follow the bank redirect and compare the returned payment status with the order. An approved auto-capture produces `CAPTURED` and `PAID`. A decline leaves the order available for another attempt while checkout access remains valid. [Checkout requests](../checkout-frontend/src/data/checkoutPayment.ts) · [Merchant Service](../merchant-service/README.md)

## Container Image

[chinmay189jain/razorpay-payment-service on Docker Hub](https://hub.docker.com/r/chinmay189jain/razorpay-payment-service)

```shell
docker pull chinmay189jain/razorpay-payment-service:latest
```

On `main`, GitHub Actions selects Payment for module or shared-library changes, installs `common-lib`, compiles with Java 23 and publishes the commit SHA and `latest` tags through Maven Jib 3.5.2 using an Eclipse Temurin 25 JRE base. Change detection excludes README files. The module POM also binds Jib publication to the Maven `package` phase. [Image workflow](../.github/workflows/backend-images.yml) · [Jib configuration](pom.xml)

## Kubernetes

The `razorpay-core` deployment runs one replica with `imagePullPolicy: Always`. Its Service maps port 80 to 9020, and readiness uses `/actuator/health`. The `k8s` profile disables Eureka. Merchant and Vault clients use service DNS, while the ConfigMap points Mock Bank to the Minikube host. Kubernetes Secrets provide the database password and bank credentials. [Deployment and Service](../k8-kubernetes/k8s/services/payment-service.yaml) · [ConfigMap](../k8-kubernetes/k8s/infra/configmap.yaml) · [PostgreSQL initialization](../k8-kubernetes/k8s/stateful/postgres.yaml)
