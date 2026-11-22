interface PaymentInitRequest {
  orderId: string;
  method: 'UPI' | 'NETBANKING';
  methodDetails: Record<string, string>;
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

export async function initiatePayment(code: string, attempt: PaymentAttempt): Promise<PaymentResult> {
  let response: Response;
  try {
    response = await fetch('/v1/payments', {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Checkout ${code}`,
        'X-Idempotency-Key': attempt.idempotencyKey,
      },
      body: JSON.stringify(attempt.request),
      cache: 'no-store',
    });
  } catch {
    throw new CheckoutPaymentError('Checkout could not reach the service. Please try again.', true);
  }
  if (response.status === 401 || response.status === 403) {
    throw new CheckoutPaymentError('Checkout authorization failed. Open a fresh link from the store.');
  }
  if (response.status === 409 || response.status >= 500) {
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
