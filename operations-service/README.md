# Razorpay Clone — Operations Service

[![Docker Hub image for Operations Service](https://img.shields.io/badge/Docker_Hub-Image-2496ED?logo=docker&logoColor=white)](https://hub.docker.com/r/chinmay189jain/razorpay-operations-service)

Operations Service delivers signed merchant webhooks, calculates payouts and recovers refunds from later settlements. Payment Service can finish checkout without waiting for a merchant’s webhook endpoint. Operations tracks each delivery and payout independently in PostgreSQL.

The module uses Java 23, Spring Boot 4.1.2, Spring MVC, Spring Data JPA, PostgreSQL, Spring Kafka and Redis. Spring Cloud 2025.1.4 provides Config, Eureka and OpenFeign integration. Resilience4j protects service lookups, and ShedLock 6.9.0 coordinates scheduled jobs. [Build definition](pom.xml) · [Application entry point](src/main/java/com/project/razorpay/operations_service/OperationsServiceApplication.java) · [Shared library](../common-lib/README.md)

## Contents

[Architecture](#architecture) · [Kafka consumers](#kafka-consumers) · [Webhook delivery](#webhook-delivery) · [Merchant settlements](#merchant-settlements) · [Refund accounting](#refund-accounting) · [Scheduled jobs](#scheduled-jobs) · [Data model](#data-model) · [HTTP contracts](#http-contracts) · [Running locally and testing](#running-locally-and-testing) · [Container Image](#container-image) · [Kubernetes](#kubernetes)

## Architecture

![Operations consumes Kafka events, coordinates scheduled jobs and bank callbacks, and uses PostgreSQL, Redis and the Merchant and Payment APIs](docs/diagrams/operations-architecture.svg)

[Payment Service](../payment-service/README.md) owns orders, captures and refunds. [Merchant Service](../merchant-service/README.md) owns subscriptions and payout destinations. Operations calls their internal APIs and keeps its own delivery attempts, settlement records and refund allocations in PostgreSQL. Redis holds due times and scheduling locks. This separation lets a merchant endpoint respond slowly without holding open a payment transaction.

## Kafka consumers

The [Payment outbox](../payment-service/src/main/java/com/project/razorpay/payment_service/outbox/OutboxPoller.java) publishes records keyed by merchant ID. Each envelope contains `eventType`, `aggregateType`, `aggregateId` and `data`. Operations uses the same format for settlement results. The shared configuration disables automatic offset commits and selects manual acknowledgement.

| Topic | Events | Consumer group |
| --- | --- | --- |
| `order.events` | `ORDER_CREATED`, `ORDER_CANCELLED` | `razorpay-monolith` |
| `payment.events` | `PAYMENT_CREATED`, `PAYMENT_AUTHORIZATION_COMPENSATED`, `PAYMENT_STATUS_CHANGED` | `razorpay-monolith` |
| `refund.events` | `REFUND_CREATED`, `REFUND_PROCESSED`, `REFUND_FAILED` | `razorpay-monolith` |
| `settlement.events` | `SETTLEMENT_PROCESSED`, `SETTLEMENT_FAILED` | `razorpay-monolith` |
| `refund.events` | Only `REFUND_PROCESSED` creates a debit | `operations-refund-accounting` |

The [webhook listener](src/main/java/com/project/razorpay/operations_service/webhook/WebhookKafkaConsumer.java) inherits the configured group name `razorpay-monolith`. The [accounting listener](src/main/java/com/project/razorpay/operations_service/settlement/refund/RefundSettlementKafkaConsumer.java) has its own offsets. A refund can therefore reduce a later payout even when the merchant has no webhook subscription.

**Acknowledgement and redelivery.** The webhook listener acknowledges after it has saved and scheduled the matching requests. It skips and acknowledges events with no merchant ID in `data` or no matching targets. A temporary target lookup failure or an open circuit triggers a negative acknowledgement with a 15-second delay. Data access or transaction creation errors are logged without an explicit acknowledgement. Other processing errors go through the [dead-letter recorder](src/main/java/com/project/razorpay/operations_service/webhook/WebhookDlqRecorder.java) before acknowledgement.

## Webhook delivery

![Operations resolves subscriptions, signs and schedules one request per target, then sends the stored request independently of Kafka acknowledgement](docs/diagrams/webhook-delivery.svg)

### Subscription and signature

1. Operations requests the merchant’s enabled targets for the event. Merchant Service matches comma-separated event names case-insensitively, treats a blank subscription or `ALL` as a wildcard and decrypts the matching signing secrets. [Target lookup](src/main/java/com/project/razorpay/operations_service/webhook/WebhookTargetLookup.java) · [Merchant lookup](../merchant-service/src/main/java/com/project/razorpay/merchant_service/service/impl/MerchantLookupServiceImpl.java) · [Subscription matching](../merchant-service/src/main/java/com/project/razorpay/merchant_service/entity/MerchantWebhookConfig.java)
2. The consumer serializes a JSON object with `event` set to the event type and `payload` set to the envelope’s `data`. For each target, [SignerUtil](../common-lib/src/main/java/com/project/razorpay/common_lib/util/SignerUtil.java) computes a hexadecimal HMAC-SHA256 signature over the exact UTF-8 body using that target’s secret.
3. Each `webhook_event` stores the target URL, JSONB payload, serialized request body and signature. The [delivery executor](src/main/java/com/project/razorpay/operations_service/webhook/WebhookDeliverExecutor.java) sends the saved body as `application/json` with `X-Razorpay-Signature`. Reusing the original bytes avoids changing the signature through JSON reserialization.

### Scheduling, retries and dead letters

![A successful response marks a webhook delivered. Failures one through six schedule retries. The seventh marks it dead.](docs/diagrams/webhook-states.svg)

The [Redis sorted set](src/main/java/com/project/razorpay/operations_service/webhook/WebhookRetryQueue.java) uses `webhook-retry` as its key, the webhook UUID as its member and the due time in epoch milliseconds as its score. The scheduler reads due IDs by score, removes them and dispatches work on virtual threads. Each poll takes the smaller of the configured batch size (100) and the available semaphore permits (50 per instance). If submission fails, it releases the permit and requeues the ID.

The [delivery state service](src/main/java/com/project/razorpay/operations_service/webhook/WebhookDeliveryStateService.java) records the attempt count and timestamp in one transaction. The HTTP request runs outside that transaction with a [3-second connect timeout and a 5-second read timeout](src/main/java/com/project/razorpay/operations_service/config/WebhookClientConfig.java). A separate transaction records the outcome.

| Outcome | Persisted result |
| --- | --- |
| HTTP 2xx | `DELIVERED`, response code and delivery time. Clear the retry time. |
| Non-2xx or REST client error, attempts 1–6 | `FAILED` with the error and next due time. Requeue after **1 min, 5 min, 30 min, 2 h, 8 h or 24 h**, respectively. |
| Seventh failure | `DEAD` and a linked `dlq_event` containing the payload, final error and move time. |

**Duplicate handling.** Scheduling the same UUID again updates one sorted-set member. Workers skip `DELIVERED` and `DEAD` rows. Reprocessing a Kafka record can create fresh webhook IDs, so receivers should tolerate repeated notifications. [Mock Merchant](https://github.com/chinmayjain571/mock-merchant-service) verifies the signature over the received bytes and correlates payment notices by order and payment ID.

## Merchant settlements

The [nightly engine](src/main/java/com/project/razorpay/operations_service/settlement/SettlementEngine.java) starts at 23:00 in the scheduler’s time zone. It requests active merchant IDs, submits one virtual-thread task per merchant and waits for the tasks to finish.

![Settlement transitions from CREATED through INITIATED and PENDING to PROCESSED, with FAIL transitions from each nonterminal state](docs/diagrams/settlement-states.svg)

### Payment selection and payout calculation

The [preparation transaction](src/main/java/com/project/razorpay/operations_service/settlement/SettlementTransactionExecutor.java) starts with two eligibility checks.

1. Payment Service selects the merchant’s `CAPTURED` payments with no settlement timestamp and no `PENDING` or `PROCESSING` refund. Its pessimistic locks last for the Payment Service lookup transaction. [Payment query](../payment-service/src/main/java/com/project/razorpay/payment_service/repository/PaymentRepository.java)
2. Operations excludes payment IDs already linked to a settlement in any state except `FAILED`. If no candidates remain, the task ends. Otherwise it creates the settlement, reserves refund offsets and records the payment links. [Settlement links](src/main/java/com/project/razorpay/operations_service/repository/SettlementPaymentRepository.java)

The service sums integer amount units, takes the currency from the first selected payment and rounds the fee and tax separately with `Math.round`. The tax applies to the rounded fee. The shared [Money](../common-lib/src/main/java/com/project/razorpay/common_lib/entity/Money.java) value checks currencies during subtraction.

| Component | Calculation | Example in amount units |
| --- | --- | ---: |
| Gross | Sum of selected captures | 100,000 |
| Fee | 2% of gross | 2,000 |
| GST | 18% of fee | 360 |
| Refund offset | Eligible outstanding amount, capped at gross less fee and GST | 5,000 |
| **Net transfer** | **Gross − fee − GST − refund offset** | **92,640** |

### Transfer registration and callback

![Operations commits the prepared settlement before bank registration. A successful callback updates Payment Service and commits the settlement result with its outbox event.](docs/diagrams/settlement-transfer.svg)

**Prepare and submit.** For a positive net payout, Operations loads the merchant’s bank details, stores an [HMAC destination fingerprint](src/main/java/com/project/razorpay/operations_service/settlement/SettlementDestinationFingerprint.java) and sets a retry time. The preparation transaction commits before the [transfer service](src/main/java/com/project/razorpay/operations_service/settlement/SettlementTransferService.java) submits the bank request. An accepted registration moves `INITIATED` to `PENDING` in a separate transaction and saves the bank reference.

**Retry an unconfirmed registration.** If submission throws, the settlement stays `INITIATED`. The retry worker locks a due row, rechecks its state and advances its deadline by 30 seconds. It reloads the bank details and resubmits with the original settlement ID only when the destination fingerprint matches. [Retry job](src/main/java/com/project/razorpay/operations_service/settlement/SettlementInitiationRetryJob.java) · [Locking queries](src/main/java/com/project/razorpay/operations_service/repository/SettlementRepository.java)

**Resolve the result.** The callback transaction locks the settlement and checks the registration reference after acceptance. Only `PENDING` can apply a result. Repeated callbacks with a matching reference return the terminal status without repeating the payout update. The [state machine](src/main/java/com/project/razorpay/operations_service/settlement/state/SettlementStateMachine.java) validates each transition, and the [transition service](src/main/java/com/project/razorpay/operations_service/settlement/state/SettlementTransitionService.java) records the previous and next states, event, actor and time.

- **Success** records `PROCESSED` and the processing time, locks the payment links, calls Payment Service to mark the IDs settled and writes `SETTLEMENT_PROCESSED` to the local outbox. Payment locks distinct IDs in sorted order and preserves `REFUNDED` when a refund completed during the payout. [Payment update](../payment-service/src/main/java/com/project/razorpay/payment_service/service/impl/PaymentLookupServiceImpl.java)
- **Bank failure** records `FAILED`, the failure reason and `SETTLEMENT_FAILED`. Preparation errors handled by `failInitiation` record a system failure separately.

**Transaction boundary.** The settlement changes and outbox insert share a PostgreSQL transaction. The HTTP update to Payment Service runs during resolution and commits independently in Payment’s database. Kafka publication happens after the local commit.

## Refund accounting

A refund that completes before payment selection removes that capture from the payout candidates. If the original payment was already paid out, Operations recovers the refund from later settlements for the same merchant and currency.

![A paid-out refund becomes eligible for deduction. Prior reservations reduce the outstanding amount, and the remaining payout caps the offset.](docs/diagrams/refund-allocation.svg)

1. **Record once per refund.** The accounting listener validates the event fields and calls the [adjustment service](src/main/java/com/project/razorpay/operations_service/settlement/refund/RefundSettlementAdjustmentService.java) before acknowledging. The service requires a positive amount and a currency, skips known refund IDs and uses `refund_id` as the primary key.
2. **Establish eligibility.** During settlement preparation, the [adjustment query](src/main/java/com/project/razorpay/operations_service/repository/RefundSettlementAdjustmentRepository.java) requires a link from the original payment to a `PROCESSED` settlement. It locks matching adjustments in creation time and refund ID order.
3. **Reserve the outstanding balance.** Operations subtracts [allocations on non-failed settlements](src/main/java/com/project/razorpay/operations_service/repository/RefundSettlementAllocationRepository.java) and reserves the smaller of the outstanding balance and remaining payout. One refund can span several payouts. A failed payout releases its reservation through the status filter.
4. **Handle a zero balance.** If offsets consume the full payout, the service records an internal offset reference and completes the settlement locally through `PENDING` and `PROCESSED`. It updates Payment Service and writes the result event without submitting a bank transfer.

## Scheduled jobs

The [Redis lock provider](src/main/java/com/project/razorpay/operations_service/config/SchedularLockConfig.java) coordinates annotated jobs across instances. The webhook poller hands work to virtual threads and the outbox poller publishes asynchronously. Their locks cover the scheduled methods, while the submitted work can continue after those methods return.

| Job | Schedule | Coordination and scope |
| --- | --- | --- |
| [Webhook dispatch](src/main/java/com/project/razorpay/operations_service/webhook/WebhookDeliveryScheduler.java) | 1-second fixed delay | ShedLock for 1–10 seconds. Local semaphore bounds concurrent deliveries. |
| [Webhook reconciliation](src/main/java/com/project/razorpay/operations_service/webhook/WebhookDeliveryScheduler.java) | 10-second fixed delay | Each instance adds overdue `PENDING` IDs only if absent from Redis. `FAILED` retries are enqueued by the delivery executor. |
| [Merchant settlement](src/main/java/com/project/razorpay/operations_service/settlement/SettlementEngine.java) | Daily at 23:00 | ShedLock for 1 minute to 2 hours. One task per active merchant. |
| [Transfer retry](src/main/java/com/project/razorpay/operations_service/settlement/SettlementInitiationRetryJob.java) | 5-second fixed delay | ShedLock for up to 5 minutes. Up to 25 due registrations per poll. |
| [Outbox publication](src/main/java/com/project/razorpay/operations_service/outbox/OutboxPoller.java) | 5-second fixed delay | ShedLock for 1–60 seconds. Read pending rows oldest first. |

The outbox poller tracks in-flight IDs within the process. A Kafka acknowledgement triggers a separate [result transaction](src/main/java/com/project/razorpay/operations_service/outbox/OutboxResultHandler.java) that marks the row `PUBLISHED`. Send failures increment the counter and the third failure marks it `FAILED`. The producer uses `acks=all` and idempotence. The separate database update means the same business event can still be published again.

## Data model

![Operations tables with physical relationships for settlement payments, transitions, refund allocations and webhook dead letters](docs/diagrams/operations-data-model.svg)

[Full PostgreSQL schema](docs/diagrams/operations-schema.svg) · [Entity mappings](src/main/java/com/project/razorpay/operations_service/entity) · [Inherited audit fields](../common-lib/src/main/java/com/project/razorpay/common_lib/entity/BaseEntity.java)

- `settlement_payment` has a composite primary key of `payment_id` and `settlement_id`. Only `settlement_id` references a local table.
- The two `UK` columns in `refund_settlement_allocation` form one unique pair. Each allocation references one local adjustment and one local settlement.
- `dlq_event.webhook_event_id` is nullable and unique. Exhausted deliveries reference the original webhook. Consumer errors can be recorded before a webhook exists.
- Merchant IDs, payment IDs and the adjustment’s refund ID identify records owned by other services. The outbox uses a logical `aggregate_id`. The diagram draws only database foreign keys.

## HTTP contracts

Operations exposes one business controller. The [API Gateway](../api-gateway-service/README.md#credential-verification) checks the bank callback credential, timestamp, request ID and HMAC signature before forwarding the request. Operations validates the [callback body](src/main/java/com/project/razorpay/operations_service/dto/BankSettlementResultRequest.java) and correlates it with the locked settlement.

| Direction | Endpoint | Purpose |
| --- | --- | --- |
| Gateway → Operations | `POST /callbacks/bank/settlements/{settlementId}/result` | Submit `registrationRef`, `success` and optional error details. Returns HTTP 409 while still `INITIATED` and HTTP 200 with a resolved status. |
| Operations → Merchant | `GET /internal/merchants/{merchantId}/webhook-targets?eventType=…` | Resolve enabled subscriptions. |
| Operations → Merchant | `GET /internal/merchants/active-ids` | Select merchants for the nightly run. |
| Operations → Merchant | `GET /internal/merchants/{merchantId}/settlement-bank-details` | Load the transfer destination. |
| Operations → Payment | `GET /internal/payments/unsettled-captured?merchantId=…` | Select settlement candidates. |
| Operations → Payment | `POST /internal/payments/mark-settled` | Send the list of paid payment IDs. |
| Operations → Bank | `POST /internal/settlements` | Register a transfer and receive a bank reference. |
| Operations → Merchant endpoint | `POST` to the configured target URL | Send the signed event body. |

[Callback controller](src/main/java/com/project/razorpay/operations_service/controller/BankSettlementCallbackController.java) · [Merchant client](src/main/java/com/project/razorpay/operations_service/client/MerchantServiceClient.java) · [Payment client](src/main/java/com/project/razorpay/operations_service/client/PaymentServiceClient.java) · [Bank client](src/main/java/com/project/razorpay/operations_service/client/MockBankSettlementClient.java)

**Request protection.** The [shared idempotency filter](../common-lib/src/main/java/com/project/razorpay/common_lib/idempotency/IdempotencyFilter.java) acts when `X-Idempotency-Key` is present. It claims the key for 30 seconds and caches eligible responses for 24 hours. The settlement state check also applies to callbacks without this header. Outbound bank calls use the [shared client](../common-lib/src/main/java/com/project/razorpay/common_lib/mockbank/MockBankRestClientFactory.java) with bearer authentication when configured and [request signing](../common-lib/src/main/java/com/project/razorpay/common_lib/mockbank/MockBankRequestSigner.java) over the method, path, timestamp, request ID and body. Registration requires a signing secret.

**Resilience settings.** Merchant and Payment Feign clients use 2-second connect and 5-second read timeouts. The [settlement gateway](src/main/java/com/project/razorpay/operations_service/settlement/SettlementIntegrationGateway.java) applies named circuit breakers and up to three attempts, 500 ms apart, to candidate lookup, payout destination lookup and payment updates. Webhook target lookup retries classified temporary failures once after 250 ms. The three circuits use a 10-call window, five-call minimum, 50% failure threshold and 15-second open interval. Bank registration uses 2-second connect and 3-second read timeouts.

## Running locally and testing

1. Use JDK 23 and Maven. Install `common-lib` from the microservices repository root.

   ```powershell
   mvn -f common-lib/pom.xml install
   cd operations-service
   ```

2. Start [Config Service](../config-service/README.md) on port 8888 and [Discovery Service](../discovery-service/README.md) on 8761. Create `razorpay-operations-db` in PostgreSQL on 5432 and grant the configured user permission to create and update tables. Hibernate uses `ddl-auto: update`. Start Redis on 6379 and Kafka on 29092 with the four topics listed above.
3. Supply `RAZORPAY_DB_PASSWORD`, `RAZORPAY_MOCK_BANK_API_KEY` and `RAZORPAY_MOCK_BANK_SIGNING_SECRET` through environment variables or a private Java properties file. `RAZORPAY_ENV_FILE` defaults to `./.env`. Override `CONFIG_SERVER_URL` and `BANK_URL` for alternate hosts. [Bootstrap](src/main/resources/application.yaml) · [Shared configuration](https://github.com/chinmayjain571/razorpay-clone-config/blob/main/application.yml) · [Operations settings](https://github.com/chinmayjain571/razorpay-clone-config/blob/main/operations-service.yml)
4. Start Merchant and Payment for the internal APIs. Run `mvn spring-boot:run` and check `http://localhost:9030/actuator/health`. Run `mvn test` with the configured infrastructure available for the [Spring context smoke test](src/test/java/com/project/razorpay/operations_service/OperationsServiceApplicationTests.java).

**Exercise webhook delivery.** With the checkout stack running on one host, subscribe a merchant to `PAYMENT_STATUS_CHANGED` at `http://localhost:8085/webhooks/razorpay`. Configure the matching signing secret in [Mock Merchant](https://github.com/chinmayjain571/mock-merchant-service), complete a checkout and compare the [receiver notification](https://github.com/chinmayjain571/mock-merchant-service/blob/main/src/main/java/com/project/mockmerchant/controller/RazorpayWebhookController.java) with the webhook’s status, attempt count and response code.

**Payout integration.** A positive payout requires a bank endpoint implementing the settlement registration contract and a matching signed callback through the gateway. The [Mock Bank demo](https://github.com/chinmayjain571/mock-bank-service) covers checkout authorization. A zero-net settlement skips the bank call and still updates Payment Service.

## Container Image

[chinmay189jain/razorpay-operations-service on Docker Hub](https://hub.docker.com/r/chinmay189jain/razorpay-operations-service)

```shell
docker pull chinmay189jain/razorpay-operations-service:latest
```

The [GitHub Actions workflow](../.github/workflows/backend-images.yml) on `main` selects Operations for module or shared-library changes, excluding README files. It installs `common-lib`, compiles with Java 23 and configures Jib 3.5.2 to publish the commit SHA and `latest` using an Eclipse Temurin 25 JRE base. The [module POM](pom.xml) also binds Jib publication to `package`.

## Kubernetes

The [Deployment](../k8-kubernetes/k8s/services/operations-service.yaml) runs one replica in `razorpay-core` and probes `/actuator/health` for readiness. The Service maps port 80 to 9030. The manifest requests `:latest` with `imagePullPolicy: Always`, so deployment depends on that tag being available in Docker Hub.

The `k8s` profile disables Eureka and uses cluster DNS for PostgreSQL, Kafka, Redis, Merchant and Payment. The [ConfigMap](../k8-kubernetes/k8s/infra/configmap.yaml) selects Config Service and points the bank client at the Minikube host. Kubernetes Secrets supply `OPERATIONS_DB_PASSWORD` and the bank credentials. [Database initialization](../k8-kubernetes/k8s/stateful/postgres.yaml)
