import { useEffect, useState } from 'react';
import { fetchPaymentStatus, getPaymentResultStatus, type PaymentStatusResult } from '../data/checkoutPayment';
import { clearCheckoutReturn, fetchCheckoutReturnUrl, readCheckoutReturn } from '../data/checkoutReturn';
import type { PaymentResultStatus } from '../data/mockCheckoutData';
import { CheckoutLayout, CheckoutNotice } from './CheckoutLayout';
import PaymentResultView from './PaymentResultView';

const MAX_STATUS_CHECKS = 8;
const POLL_INTERVAL_MS = 3_000;

function postToMerchant(returnUrl: string, orderId: string, paymentId: string) {
  // Submit the payment identifiers as a same-tab browser navigation.
  const form = document.createElement('form');
  form.method = 'post';
  form.action = returnUrl;
  form.hidden = true;
  for (const [name, value] of Object.entries({ orderId, paymentId })) {
    const input = document.createElement('input');
    input.type = 'hidden';
    input.name = name;
    input.value = value;
    form.append(input);
  }
  document.body.append(form);
  form.submit();
}

type StatusIssue = Extract<PaymentStatusResult, { error: string }>['error'] | 'pending';
const notices: Record<StatusIssue, { title: string; message: string; retry?: boolean }> = {
  expired: { title: 'Checkout session expired', message: 'Contact the store to confirm the status of this payment.' },
  forbidden: { title: 'Payment status unavailable', message: 'This checkout cannot access this payment.' },
  'not-found': { title: 'Payment not found', message: 'We couldn’t find this payment for your order.' },
  unavailable: { title: 'Couldn’t check payment status', message: 'Try again to check the same payment.', retry: true },
  pending: { title: 'Payment is still processing', message: 'The bank has not confirmed a final result yet. You can check again in a moment.', retry: true },
};

export default function PaymentReturnPage({ paymentId }: { paymentId: string | null }) {
  const [session] = useState(() => paymentId ? readCheckoutReturn(paymentId) : null);
  const [result, setResult] = useState<{ status: PaymentResultStatus } | { error: StatusIssue }>({ status: 'processing' });

  useEffect(() => {
    if (!paymentId || !session) return;

    const controller = new AbortController();
    let timer: number;
    let checks = 0;
    const link = { orderId: session.order.orderId, checkoutCode: session.checkoutCode };

    const checkStatus = async () => {
      const response = await fetchPaymentStatus(paymentId, link, controller.signal);
      if (controller.signal.aborted) return;
      if ('error' in response) {
        if (response.error === 'expired') clearCheckoutReturn(paymentId);
        setResult(response);
        return;
      }

      const status = getPaymentResultStatus(response.status);
      if (status !== 'processing') {
        if (status === 'refunded') clearCheckoutReturn(paymentId);
        setResult({ status });
        return;
      }

      // Wait for this check to finish before scheduling another one.
      checks += 1;
      if (checks < MAX_STATUS_CHECKS) {
        timer = window.setTimeout(checkStatus, POLL_INTERVAL_MS);
      } else {
        setResult({ error: 'pending' });
      }
    };

    void checkStatus();
    return () => {
      controller.abort();
      window.clearTimeout(timer);
    };
  }, [paymentId, session]);

  const canReturnToMerchant = 'status' in result && (result.status === 'success' || result.status === 'failed');

  useEffect(() => {
    if (!canReturnToMerchant || !paymentId || !session) return;

    // Keep the checkout code until the URL lookup finishes, after the result has rendered.
    const controller = new AbortController();
    void fetchCheckoutReturnUrl(session.checkoutCode, controller.signal).then((returnUrl) => {
      if (controller.signal.aborted) return;
      clearCheckoutReturn(paymentId);
      if (returnUrl) postToMerchant(returnUrl, session.order.orderId, paymentId);
    });
    return () => controller.abort();
  }, [canReturnToMerchant, paymentId, session]);

  if (!paymentId || !session) {
    return (
      <CheckoutNotice
        title="Checkout session unavailable"
        message="This tab has no active checkout session for this payment. Contact the store if you need its status."
      />
    );
  }
  if ('error' in result) return <CheckoutNotice {...notices[result.error]} />;

  return (
    <CheckoutLayout order={session.order} title="Payment status">
      <PaymentResultView order={session.order} result={{ status: result.status, paymentId }} checkingStatus />
    </CheckoutLayout>
  );
}
