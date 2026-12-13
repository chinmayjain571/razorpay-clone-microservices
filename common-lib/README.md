# Razorpay Clone — Common Library

`common-lib` is the Java library shared by the API gateway and the merchant, payment, operations and vault services. It puts contracts that must agree across processes in one Maven artifact. For example, Payment Service issues a checkout code and the gateway validates it. Both use the same Redis key format and order-to-merchant binding, while Payment Service owns the rules for which orders can enter checkout.

## Shared components

| Packages | How services use them |
|---|---|
| `entity`, `dto`, `enums` | `Money` represents amounts in integer minor units and checks currency when adding or subtracting. Shared DTOs cover customer lookup, vault charges and settlement data. The sealed `PaymentProcessorResponse` uses a JSON status discriminator for pending, successful and failed attempts. [Money](src/main/java/com/project/razorpay/common_lib/entity/Money.java) · [Processor response](src/main/java/com/project/razorpay/common_lib/dto/PaymentProcessorResponse.java) |
| `context`, `web`, `audit` | Downstream services populate a request-scoped `MerchantContext` from forwarded merchant and key IDs. The gateway disables this inbound-header filter and authenticates requests itself. JPA services enable auditing and use the shared provider to record the key ID, merchant ID or `SYSTEM` on entities extending `BaseEntity`. [Web filter registration](src/main/java/com/project/razorpay/common_lib/web/SharedWebFilterAutoConfiguration.java) · [Auditor selection](src/main/java/com/project/razorpay/common_lib/audit/AuditorAwareImpl.java) |
| `cache`, `checkout` | The gateway caches API-key lookup results in Redis for five minutes. Merchant Service evicts entries on key rotation or revocation. The checkout store separately binds short-lived codes to an order and merchant. [API-key cache](src/main/java/com/project/razorpay/common_lib/cache/RedisApiKeyCache.java) · [Checkout code store](src/main/java/com/project/razorpay/common_lib/checkout/CheckoutCodeStore.java) |
| `idempotency`, `ratelimit`, `exception` | The library provides a Redis-backed response replay filter, a common rate-limiter interface and MVC error responses with machine-readable codes. The gateway selects the fixed-window limiter. The library also supplies sliding-window, Lua sliding-window and token-bucket implementations. [Redis bean configuration](src/main/java/com/project/razorpay/common_lib/idempotency/SharedResilienceAutoConfiguration.java) · [HTTP error mapping](src/main/java/com/project/razorpay/common_lib/exception/GlobalExceptionHandler.java) |
| `mockbank` | Payment Service uses the shared session client for UPI and net banking, and Vault Service uses it for cards. The client applies timeouts and a Resilience4j circuit breaker, validates the returned redirect URL and maps the response to a processor result. Refund and settlement clients reuse its HTTP client factory. [Bank session client](src/main/java/com/project/razorpay/common_lib/mockbank/MockBankSessionClient.java) |
| `config`, `util` | Payment and Operations outbox publishers use `KafkaProperties.topicFor` to look up a topic from `app.kafka.topics`. Operations signs webhook payloads with HMAC-SHA256. Separate key properties enable AES-GCM encryptors for vault data and merchant webhook secrets. [Topic mapping](src/main/java/com/project/razorpay/common_lib/config/KafkaProperties.java) · [Signing and encryption beans](src/main/java/com/project/razorpay/common_lib/util/SharedSecurityAutoConfiguration.java) |

## How consumers use it

Spring Boot loads the library’s bean definitions through its auto-configuration imports. Some beans depend on configuration. For example, `app.rate-limit.method` selects one of `fixed`, `sliding`, `sliding-lua` or `bucket`. The consuming applications supply runtime settings such as Redis connectivity, `BANK_URL` and topic names. [Auto-configuration imports](src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports) · [Centralized configuration](https://github.com/chinmayjain571/razorpay-clone-config)

**Checkout codes across services.** Payment Service generates a code and passes its order ID, merchant ID and lifetime to `CheckoutCodeStore.saveIfAbsent`. It caps the lifetime at ten minutes or the remaining order lifetime, whichever is shorter. The store derives the Redis key from a SHA-256 hash of the code. The gateway calls `find` to read the same binding without consuming the code or extending its expiry. [Payment-side issuance](../payment-service/src/main/java/com/project/razorpay/payment_service/service/impl/CheckoutCodeServiceImpl.java) · [Gateway-side lookup](../api-gateway-service/src/main/java/com/project/razorpay/api_gateway_service/auth_handler/CheckoutCodeAuthHandler.java)

**Retries on write requests.** For eligible `POST`, `PUT` and `PATCH` requests carrying `X-Idempotency-Key`, the filter claims the key for 30 seconds, scoping it to the merchant when available. A duplicate in progress receives HTTP 409. A completed request can replay the stored status and body for 24 hours if its status was below 400 and its body was nonempty. Redis access failures allow a request to proceed without replay protection. The gateway disables its copy of the filter so downstream services handle retries. [Idempotency filter](src/main/java/com/project/razorpay/common_lib/idempotency/IdempotencyFilter.java) · [Gateway registration](../api-gateway-service/src/main/java/com/project/razorpay/api_gateway_service/security/WebSecurityConfig.java)

## Build and dependency integration

Use JDK 23 and the included Maven Wrapper. From the `common-lib` directory in PowerShell, install the snapshot into the local Maven repository before building a consumer.

```powershell
.\mvnw.cmd install
```

The library uses the Spring Boot 4.0.8 parent, pins Resilience4j CircuitBreaker to 2.3.0 and marks the JPA starter and Lombok optional. Boot repackaging is skipped, producing a plain JAR with the shared classes, auto-configuration metadata and Redis Lua scripts. Each consumer declares the same coordinates. [Library POM](pom.xml) · [Payment Service POM](../payment-service/pom.xml)

```xml
<dependency>
    <groupId>com.project.razorpay</groupId>
    <artifactId>common-lib</artifactId>
    <version>1.0.0-SNAPSHOT</version>
</dependency>
```

Run `.\mvnw.cmd test` for the Maven test phase. The module currently contains no test sources. The backend CI workflow installs the library before compiling each dependent service and selects all five consumers when library code changes. [CI workflow](../.github/workflows/backend-images.yml)
