# Razorpay Clone — Checkout Frontend

A hosted React checkout for the Razorpay Clone demo. Customers review an order, choose UPI, Net Banking or a card, and authorize the payment on Mock Bank. When the browser returns, checkout asks Payment Service for the result before handing control back to the store.

[Checkout experience](#checkout-experience) · [Hosted checkout flow](#hosted-checkout-flow) · [Frontend architecture](#frontend-architecture) · [Payment requests](#payment-requests) · [Bank return and recovery](#bank-return-and-recovery) · [Running locally](#running-locally) · [Build and verification](#build-and-verification)

## Checkout experience

### UPI

Checkout opens with UPI selected. The customer can continue to the bank step or switch methods while the order reference and INR total stay visible.

![Demo Store checkout with the order summary, payment method menu and Continue with UPI action](docs/screenshots/checkout-frontend-1.png)

### Net Banking

Selecting a bank enables **Continue with Net Banking**. The highlighted row and check mark confirm the selection.

![Net Banking panel listing Indian Bank, SBI, HDFC Bank and ICICI Bank with HDFC Bank selected](docs/screenshots/checkout-frontend-2.png)

### Debit or credit card

The card panel formats the number and expiry as the customer types. The CVV is masked by default. Use test card details only.

![Empty test card form with card number, expiry, CVV visibility control, cardholder name and Pay button](docs/screenshots/checkout-frontend-3.png)

## Hosted checkout flow

![Successful checkout from the merchant order link through optional card tokenization, bank authorization, payment status verification and return to the merchant](docs/diagrams/checkout-flow.svg)

[Mock Merchant](https://github.com/chinmayjain571/mock-merchant-service) creates an order and opens `/checkout/{orderId}#code={checkoutCode}`. The code travels in the URL fragment, which the browser leaves out of the initial HTTP request. Checkout reads the fragment and sends `Authorization: Checkout <code>` on its API calls. Merchant API credentials stay on the merchant server.

- **Access.** [Payment Service](../payment-service/src/main/java/com/project/razorpay/payment_service/service/impl/CheckoutCodeServiceImpl.java) issues a code valid for up to ten minutes, capped by the order’s remaining lifetime. The [API Gateway](../api-gateway-service/src/main/java/com/project/razorpay/api_gateway_service/auth_handler/CheckoutCodeAuthHandler.java) resolves the Redis binding and enforces the merchant and order scope.
- **Order validation.** The [order client](src/data/checkoutOrder.ts) checks the UUID-shaped path and code, matches the returned order ID and requires a safe integer amount in INR. It converts paise to rupees for display. The header uses the receipt when available and falls back to the order ID.
- **Order state.** `CREATED` and `ATTEMPTED` show payment options. `PAID` opens the success view. `CANCELLED` directs the customer back to the store. Invalid or expired links and temporary loading failures have separate notices.

## Frontend architecture

The [entry point](src/main.tsx) mounts the React 19 application. [App.tsx](src/App.tsx) selects the page from the browser location and keeps the selected method, bank, submission state, retry request and result in local React state. Typed Fetch clients in [src/data](src/data) handle the API contracts. Vite 8 bundles the TypeScript 7 application and compiles Tailwind CSS 4 through the [Vite plugin](vite.config.ts).

[CheckoutLayout](src/components/CheckoutLayout.tsx) and [CheckoutHeader](src/components/CheckoutHeader.tsx) keep the order summary consistent across method and result views. The [method tabs](src/components/PaymentMethodMenu.tsx) sit beside the active panel on desktop and stack above it on small screens. Arrow keys move selection and focus across tabs and bank choices. Loading indicators, alerts and live regions communicate progress. [Shared styles](src/index.css) · [Result view](src/components/PaymentResultView.tsx)

## Payment requests

The browser uses relative paths through the [API Gateway](../api-gateway-service/README.md#routes-and-access). The [payment client](src/data/checkoutPayment.ts) uses `cache: 'no-store'` and sends JSON with a separate `X-Idempotency-Key` for tokenization and payment initiation.

| Request | Responsibility |
| --- | --- |
| `GET /v1/orders/{orderId}` | Payment Service returns the order summary and state. |
| `POST /v1/vault/tokenize` | [Vault Service](../vault-service/README.md#tokenization-and-encryption) exchanges test card details for a token. |
| `POST /v1/payments` | Payment Service starts the attempt and can return a bank redirect URL. |
| `GET /v1/payments/{paymentId}/status?orderId={orderId}` | Payment Service checks the payment against the order and merchant. |
| `GET /v1/merchants/webhooks/checkout-return-url` | [Merchant Service](../merchant-service/README.md) resolves the configured browser return destination. |

**Method details.** [UPI](src/components/UpiPanel.tsx) sends an empty `methodDetails` object. [Net Banking](src/components/NetBankingPanel.tsx) sends the selected bank ID and name. [CardPanel](src/components/CardPanel.tsx) uses browser validation for a 13–19 digit number, month and year format, 3–4 digit CVV and a required cardholder name. Tokenization rejects HTTP redirects. Once a token is returned, checkout resets the form and sends only the token in the card payment’s `methodDetails`.

**Retrying the same request.** A ref blocks overlapping submissions. Unchanged card input reuses its tokenization key until the form is edited or cleared. Payment initiation gets a separate UUID. For retryable initiation errors, **Retry payment request** resends the same in-memory payload and key, including the existing card token for card payments. A new attempt receives a new key.

## Bank return and recovery

For an `AUTHORIZING` or `PENDING` initiation response, checkout accepts an HTTP(S) bank URL without embedded credentials. Before navigating to [Mock Bank](https://github.com/chinmayjain571/mock-bank-service), checkout saves the order ID, receipt, merchant display name, amount and checkout code in [the tab’s `sessionStorage`](src/data/checkoutReturn.ts) under `checkout:return:{paymentId}`. Each attempt has its own entry. Card fields and tokens stay out of this record. If storage is unavailable, checkout offers to retry the original request before leaving the page.

| Browser route | Behavior |
| --- | --- |
| `/checkout/return?paymentId={id}` | Restore the attempt in the same tab and check its status through the gateway. A missing or unreadable entry produces a session notice. |
| `/checkout/payment-options?paymentId={id}` | When the customer cancels at the bank and can retry, restore the original checkout link with `history.replaceState`, clear the old entry and reload the order. |

[PaymentReturnPage](src/components/PaymentReturnPage.tsx) checks the payment immediately, verifies both returned IDs and waits three seconds after each nonterminal response before checking again. It makes up to eight checks. Each status request has a ten-second timeout. Cleanup aborts the active request and clears the timer when the page unmounts.

| Payment status | Customer experience on return |
| --- | --- |
| `CREATED`, `AUTHORIZING`, `AUTHORIZED`, `CAPTURING` | Show progress. If the payment is still pending after eight checks, offer to check the same payment again. |
| `CAPTURED`, `SETTLED` | Show payment success. |
| `FAILED`, `CANCELLED`, `AUTH_EXPIRED` | Show that the attempt failed. |
| `REFUNDED` | Show the refunded result and clear the saved attempt. |

For success and failure, checkout looks up the merchant return URL and clears the saved attempt when the lookup finishes. A valid HTTP(S) destination without embedded credentials receives a same-tab form POST containing only `orderId` and `paymentId`. Mock Merchant verifies the result independently. If the URL is unavailable, the result stays on screen. [Operations Service](../operations-service/README.md#webhook-delivery) delivers signed webhooks separately.

## Running locally

Use npm with Node.js 20.19+ on the 20.x line or Node.js 22.12+ as required by the [locked Vite release](package-lock.json). Run these commands from `checkout-frontend`.

```shell
npm ci
npm run dev
```

**Preview without backend services.** Open [the payment options](http://localhost:3000/?demo=1) or preview [processing](http://localhost:3000/?demoStatus=processing), [success](http://localhost:3000/?demoStatus=success) and [failure](http://localhost:3000/?demoStatus=failed). Preview submissions show a local confirmation. Opening `/` without a demo parameter shows the checkout link notice. [Demo data and query parameters](src/data/mockCheckoutData.ts)

**Run the integrated demo.** Start the [gateway](../api-gateway-service/README.md#running-locally-and-testing), [Payment](../payment-service/README.md#running-locally-and-testing), Merchant and their dependencies. Include Vault for card payments. Start Mock Merchant and Mock Bank with their respective checkout settings.

| Where to configure | Local setting |
| --- | --- |
| [Vite](vite.config.ts) | `CHECKOUT_GATEWAY_URL` defaults to `http://localhost:8080`. Set it in the shell before starting Vite to change the proxy target. |
| Mock Merchant | Set `RAZORPAY_CHECKOUT_URL` to `http://localhost:3000`. |
| Mock Bank | Set `CHECKOUT_RETURN_URL` to `http://localhost:3000/checkout/return`. |
| Merchant webhook configuration | Use `http://localhost:8085/payments/return` as the checkout return URL for Mock Merchant. |

Create an order at [Mock Merchant](http://localhost:8085/) and follow the redirect in the same tab. Keep the checkout origin consistent across both applications so the tab can recover its session.

## Build and verification

| Command | Purpose |
| --- | --- |
| `npm run lint` | Type-check with `tsc --noEmit` using [tsconfig.json](tsconfig.json). |
| `npm run build` | Generate the production bundle in `dist/`. |
| `npm run preview` | Serve the built bundle locally at the URL printed by Vite. |

**Manual smoke test.** After running the [npm scripts](package.json), switch methods with the arrow keys, confirm Net Banking requires a selection and check the card form with incomplete test details. In the integrated demo, approve a payment and verify the store result. On a separate order, cancel at the bank and confirm checkout reopens the payment options.
