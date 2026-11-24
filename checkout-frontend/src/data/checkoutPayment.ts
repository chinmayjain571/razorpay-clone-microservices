interface PaymentInitRequest {
  orderId: string;
  method: 'UPI' | 'NETBANKING' | 'CARD';
  methodDetails: Record<string, string>;
}

export interface CardDetails {
  pan: string;
  cvv: string;
  expiryMonth: number;
  expiryYear: number;
  cardHolderName: string;
}

export interface PaymentAttempt {
  request: PaymentInitRequest;
  idempotencyKey: string;
}

export interface PaymentResult {
  id: string;
  orderId: string;
  status: string;
  redirectUrl?: string;
}

export class CheckoutPaymentError extends Error {
  constructor(message: string, public readonly retryable = false) {
    super(message);
  }
}

async function postCheckout(
  path: string,
  code: string,
  idempotencyKey: string,
  request: CardDetails | PaymentInitRequest,
): Promise<Response> {
  let response: Response;
  try {
    response = await fetch(path, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Checkout ${code}`,
        'X-Idempotency-Key': idempotencyKey,
      },
      body: JSON.stringify(request),
      cache: 'no-store',
      // Keep card details on the tokenization endpoint even if it returns a redirect.
      redirect: path === '/v1/vault/tokenize' ? 'error' : 'follow',
    });
  } catch {
    throw new CheckoutPaymentError('Checkout could not reach the service. Please try again.', true);
  }
  if (response.status === 401 || response.status === 403) {
    throw new CheckoutPaymentError('Checkout authorization failed. Open a fresh link from the store.');
  }
  return response;
}

export async function tokenizeCard(code: string, details: CardDetails, idempotencyKey: string): Promise<string> {
  const response = await postCheckout('/v1/vault/tokenize', code, idempotencyKey, details);
  if (response.status === 409 || response.status === 429 || response.status >= 500) {
    throw new CheckoutPaymentError('Card tokenization could not be confirmed. Try again in a moment.', true);
  }
  if (!response.ok) {
    throw new CheckoutPaymentError('The test card was rejected. Check the card details and try again.');
  }

  try {
    const { token } = await response.json();
    if (typeof token !== 'string' || !token.trim()) {
      throw new Error('Invalid card token');
    }
    return token;
  } catch {
    throw new CheckoutPaymentError('Card tokenization could not be confirmed. Try again.', true);
  }
}

export async function initiatePayment(code: string, attempt: PaymentAttempt): Promise<PaymentResult> {
  const response = await postCheckout('/v1/payments', code, attempt.idempotencyKey, attempt.request);
  const cardRateLimited = response.status === 429 && attempt.request.method === 'CARD';
  if (response.status === 409 || response.status >= 500 || cardRateLimited) {
    throw new CheckoutPaymentError('The request could not be confirmed. Try again in a moment.', true);
  }
  if (!response.ok) {
    throw new CheckoutPaymentError('The payment request was rejected. Check your selection and try again.');
  }

  try {
    const { id, orderId, status, redirectUrl } = await response.json();
    if (typeof id !== 'string' || !id || orderId !== attempt.request.orderId || typeof status !== 'string' || !status) {
      throw new Error('Invalid payment response');
    }

    return {
      id,
      orderId,
      status,
      // The bank page is only a next step while authorization is pending.
      redirectUrl: status === 'AUTHORIZING' || status === 'PENDING' ? readBankRedirectUrl(redirectUrl) : undefined,
    };
  } catch {
    throw new CheckoutPaymentError('Payment status could not be confirmed. Retry the same request.', true);
  }
}

function readBankRedirectUrl(value: unknown): string | undefined {
  if (value == null) return undefined;
  if (typeof value !== 'string') throw new Error('Invalid bank redirect URL');

  const target = value.trim();
  if (!target) return undefined;
  const url = new URL(target);
  if ((url.protocol !== 'https:' && url.protocol !== 'http:') || url.username || url.password) {
    throw new Error('Invalid bank redirect URL');
  }
  return url.href;
}
