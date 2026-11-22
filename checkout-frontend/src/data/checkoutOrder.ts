import type { OrderDetails } from './mockCheckoutData';

export interface CheckoutLink {
  orderId: string;
  checkoutCode: string;
}

interface CheckoutOrderResponse {
  orderId: string;
  receipt: string | null;
  amount: { amountUnits: number; currency: string };
  status: 'CREATED' | 'ATTEMPTED' | 'PAID' | 'CANCELLED';
}

export type CheckoutOrderResult =
  | { order: OrderDetails; status: CheckoutOrderResponse['status'] }
  | { error: 'invalid' | 'unavailable' };

export function readCheckoutLink(pathname: string, hash: string): CheckoutLink | null {
  const orderId = /^\/checkout\/([a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12})\/?$/i.exec(pathname)?.[1];
  const checkoutCode = new URLSearchParams(hash.slice(1)).get('code');
  if (!orderId || !checkoutCode) {
    return null;
  }
  return { orderId, checkoutCode };
}

export async function fetchCheckoutOrder(
  { orderId, checkoutCode }: CheckoutLink,
  signal: AbortSignal,
): Promise<CheckoutOrderResult> {
  const response = await fetch(`/v1/orders/${orderId}`, {
    headers: { Authorization: `Checkout ${checkoutCode}` },
    cache: 'no-store',
    signal,
  });
  if (!response.ok) {
    return { error: [400, 401, 403, 404].includes(response.status) ? 'invalid' : 'unavailable' };
  }

  const order: CheckoutOrderResponse = await response.json();
  if (order.orderId?.toLowerCase() !== orderId.toLowerCase()
      || !Number.isSafeInteger(order.amount?.amountUnits)
      || order.amount.currency !== 'INR') {
    return { error: 'unavailable' };
  }

  return {
    order: {
      orderId: order.orderId,
      receipt: order.receipt,
      merchantName: 'Demo Store',
      amountInInr: order.amount.amountUnits / 100,
      currency: 'INR',
      returnUrl: null,
    },
    status: order.status,
  };
}
