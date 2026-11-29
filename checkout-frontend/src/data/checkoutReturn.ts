import type { OrderDetails } from './mockCheckoutData';

export const CHECKOUT_RETURN_PATH = '/checkout/return';
export const PAYMENT_OPTIONS_PATH = '/checkout/payment-options';

const UUID = /^[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}$/i;

interface StoredCheckoutReturn extends Pick<OrderDetails, 'orderId' | 'merchantName' | 'receipt' | 'amountInInr'> {
  checkoutCode: string;
}

export async function fetchCheckoutReturnUrl(checkoutCode: string, signal: AbortSignal): Promise<string | null> {
  try {
    const response = await fetch('/v1/merchants/webhooks/checkout-return-url', {
      headers: { Authorization: `Checkout ${checkoutCode}` },
      cache: 'no-store',
      redirect: 'error',
      signal: AbortSignal.any([signal, AbortSignal.timeout(10_000)]),
    });
    if (!response.ok) return null;

    const data = await response.json();
    if (typeof data?.checkoutReturnUrl !== 'string') return null;

    const url = new URL(data.checkoutReturnUrl);
    return (url.protocol === 'https:' || url.protocol === 'http:') && !url.username && !url.password
      ? url.href
      : null;
  } catch {
    return null;
  }
}

export function readReturnPaymentId(search: string): string | null {
  const ids = new URLSearchParams(search).getAll('paymentId');
  return ids.length === 1 && UUID.test(ids[0]) ? ids[0].toLowerCase() : null;
}

function storageKey(paymentId: string): string {
  return 'checkout:return:' + paymentId.toLowerCase();
}

function isValidEntry(entry: Partial<StoredCheckoutReturn> | null): entry is StoredCheckoutReturn {
  return !!entry && typeof entry.orderId === 'string' && UUID.test(entry.orderId)
    && typeof entry.checkoutCode === 'string' && /^\S+$/.test(entry.checkoutCode)
    && typeof entry.merchantName === 'string' && !!entry.merchantName.trim()
    && (entry.receipt === null || typeof entry.receipt === 'string')
    && typeof entry.amountInInr === 'number' && Number.isFinite(entry.amountInInr) && entry.amountInInr >= 0;
}

// Each bank attempt gets its own entry, even when two attempts belong to the same order.
export function saveCheckoutReturn(paymentId: string, order: OrderDetails, checkoutCode: string): boolean {
  const { orderId, merchantName, receipt, amountInInr } = order;
  const entry = { orderId, merchantName, receipt, amountInInr, checkoutCode };
  if (!UUID.test(paymentId) || !isValidEntry(entry)) return false;
  try {
    window.sessionStorage.setItem(storageKey(paymentId), JSON.stringify(entry));
    return true;
  } catch {
    return false;
  }
}

export function readCheckoutReturn(paymentId: string): { order: OrderDetails; checkoutCode: string } | null {
  if (!UUID.test(paymentId)) return null;
  try {
    const raw = window.sessionStorage.getItem(storageKey(paymentId));
    if (!raw) return null;
    const entry: Partial<StoredCheckoutReturn> | null = JSON.parse(raw);
    if (!isValidEntry(entry)) return null;
    const { orderId, merchantName, receipt, amountInInr, checkoutCode } = entry;
    return {
      order: { orderId, merchantName, receipt, amountInInr, currency: 'INR', returnUrl: null },
      checkoutCode,
    };
  } catch {
    // The tab may have storage disabled or an unreadable entry.
  }
  return null;
}

export function clearCheckoutReturn(paymentId: string): void {
  try {
    window.sessionStorage.removeItem(storageKey(paymentId));
  } catch {
    // Storage can be unavailable. The server still enforces checkout code expiry.
  }
}
