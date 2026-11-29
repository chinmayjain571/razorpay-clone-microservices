import { useEffect, useRef, useState } from 'react';
import CardPanel from './components/CardPanel';
import { CheckoutLayout, CheckoutNotice } from './components/CheckoutLayout';
import { SpinnerIcon } from './components/Icons';
import NetBankingPanel from './components/NetBankingPanel';
import PaymentMethodMenu from './components/PaymentMethodMenu';
import PaymentResultView from './components/PaymentResultView';
import PaymentReturnPage from './components/PaymentReturnPage';
import UpiPanel from './components/UpiPanel';
import {
  fetchCheckoutOrder,
  readCheckoutLink,
  type CheckoutLink,
  type CheckoutOrderResult,
} from './data/checkoutOrder';
import {
  CheckoutPaymentError,
  getPaymentResultStatus,
  initiatePayment,
  tokenizeCard,
  type CardDetails,
  type PaymentAttempt,
} from './data/checkoutPayment';
import {
  CHECKOUT_RETURN_PATH,
  PAYMENT_OPTIONS_PATH,
  clearCheckoutReturn,
  readCheckoutReturn,
  readReturnPaymentId,
  saveCheckoutReturn,
} from './data/checkoutReturn';
import {
  NET_BANKING_BANKS,
  PAYMENT_METHODS,
  getDemoStatusFromUrl,
  getOrderFromUrl,
  type NetBankingBank,
  type OrderDetails,
  type PaymentMethodId,
  type PaymentResultState,
} from './data/mockCheckoutData';

const METHOD_LABELS: Record<PaymentMethodId, string> = {
  upi: 'Pay by any UPI App',
  netbanking: 'Net Banking',
  card: 'Debit/Credit Card',
};

const API_METHODS = { upi: 'UPI', netbanking: 'NETBANKING' } as const;

interface DemoConfirmation {
  orderId: string;
  selectedMethod: PaymentMethodId;
  selectedBank: string | null;
}

export default function App() {
  const { pathname, search, hash } = window.location;
  const params = new URLSearchParams(search);
  const isPreview = pathname === '/' && (params.get('demo') === '1' || params.has('demoStatus'));
  const [checkoutLink] = useState(() => readCheckoutLink(pathname, hash));

  if (pathname === CHECKOUT_RETURN_PATH) {
    return <PaymentReturnPage paymentId={readReturnPaymentId(search)} />;
  }
  if (pathname === PAYMENT_OPTIONS_PATH) {
    return <ResumeCheckout paymentId={readReturnPaymentId(search)} />;
  }

  if (isPreview) {
    return <Checkout order={getOrderFromUrl(search)} initialPaymentResult={getDemoStatusFromUrl(search)} />;
  }

  if (!checkoutLink) {
    return <CheckoutNotice title="Checkout link required" message="Open checkout from your store’s order page." />;
  }

  return <LiveCheckout link={checkoutLink} />;
}

function ResumeCheckout({ paymentId }: { paymentId: string | null }) {
  const [link] = useState<CheckoutLink | null>(() => {
    const session = paymentId ? readCheckoutReturn(paymentId) : null;
    return session ? { orderId: session.order.orderId, checkoutCode: session.checkoutCode } : null;
  });

  useEffect(() => {
    if (!paymentId || !link) return;
    // Restore the original Checkout link so refreshing keeps this order open.
    const fragment = new URLSearchParams({ code: link.checkoutCode });
    window.history.replaceState(null, '', `/checkout/${link.orderId}#${fragment}`);
    clearCheckoutReturn(paymentId);
  }, [paymentId, link]);

  return link
    ? <LiveCheckout link={link} />
    : <CheckoutNotice title="Checkout session unavailable" message="Open Checkout again from your store’s order page." />;
}

function LiveCheckout({ link }: { link: CheckoutLink }) {
  const [result, setResult] = useState<CheckoutOrderResult | null>(null);

  useEffect(() => {
    const controller = new AbortController();
    fetchCheckoutOrder(link, controller.signal)
      .then((order) => {
        if (!controller.signal.aborted) {
          setResult(order);
        }
      })
      .catch(() => {
        if (!controller.signal.aborted) {
          setResult({ error: 'unavailable' });
        }
      });
    return () => controller.abort();
  }, [link]);

  if (!result) {
    return <CheckoutNotice title="Loading your order" message="We’re verifying your checkout link." loading />;
  }

  if ('error' in result) {
    return result.error === 'invalid'
      ? <CheckoutNotice title="Checkout link is invalid or expired" message="Return to the store to open a new checkout link." />
      : <CheckoutNotice title="Checkout is temporarily unavailable" message="We couldn’t load your order. Please try again." retry />;
  }

  if (result.status === 'CANCELLED') {
    return <CheckoutNotice title="Order cancelled" message="Return to the store to start a new order." />;
  }

  return (
    <Checkout
      order={result.order}
      checkoutCode={link.checkoutCode}
      initialPaymentResult={result.status === 'PAID' ? { status: 'success' } : null}
    />
  );
}

function Checkout({
  order,
  checkoutCode,
  initialPaymentResult,
}: { order: OrderDetails; checkoutCode?: string; initialPaymentResult: PaymentResultState | null }) {

  const [selectedMethod, setSelectedMethod] = useState<PaymentMethodId>('upi');
  const [selectedBank, setSelectedBank] = useState<NetBankingBank | null>(null);
  const [demoConfirmation, setDemoConfirmation] = useState<DemoConfirmation | null>(null);
  const [isSubmitting, setIsSubmitting] = useState(false);
  const [paymentError, setPaymentError] = useState<string | null>(null);
  const [retryAttempt, setRetryAttempt] = useState<PaymentAttempt | null>(null);
  const submitting = useRef(false);

  const [paymentResult, setPaymentResult] = useState(initialPaymentResult);

  const handleSelectMethod = (methodId: PaymentMethodId) => {
    setSelectedMethod(methodId);
    setDemoConfirmation(null);
  };

  const handleSelectBank = (bank: NetBankingBank) => {
    setSelectedBank(bank);
    setDemoConfirmation(null);
  };

  const handleTryAnotherMethod = () => {
    setPaymentResult(null);
    setDemoConfirmation(null);

    const url = new URL(window.location.href);
    if (url.searchParams.has('demoStatus') || url.searchParams.has('reason')) {
      url.searchParams.delete('demoStatus');
      url.searchParams.delete('reason');
      window.history.replaceState({}, '', url.toString());
    }
  };

  const handleContinue = (
    orderId: string,
    method: PaymentMethodId,
    bank: NetBankingBank | null = null,
  ) => {
    if (method === 'card') return;

    if (!checkoutCode) {
      setDemoConfirmation({ orderId, selectedMethod: method, selectedBank: bank?.name ?? null });
      return;
    }

    void submitPayment(() => {
      let methodDetails: Record<string, string> = {};
      if (method === 'netbanking') {
        if (!bank) throw new CheckoutPaymentError('Select a bank to continue.');
        methodDetails = { bank: bank.id, bankName: bank.name };
      }
      return {
        request: { orderId, method: API_METHODS[method], methodDetails },
        idempotencyKey: crypto.randomUUID(),
      };
    });
  };

  const handleCardSubmit = (details: CardDetails, tokenizationKey: string, clearCardDetails: () => void) => {
    if (!checkoutCode) {
      clearCardDetails();
      setDemoConfirmation({ orderId: order.orderId, selectedMethod: 'card', selectedBank: null });
      return;
    }

    void submitPayment(async () => {
      const token = await tokenizeCard(checkoutCode, details, tokenizationKey);
      clearCardDetails();
      return {
        request: { orderId: order.orderId, method: 'CARD', methodDetails: { token } },
        idempotencyKey: crypto.randomUUID(),
      };
    });
  };

  async function submitPayment(buildAttempt: () => PaymentAttempt | Promise<PaymentAttempt>) {
    if (!checkoutCode || submitting.current) return;

    submitting.current = true;
    setIsSubmitting(true);
    setPaymentError(null);
    let attempt: PaymentAttempt | undefined;

    try {
      attempt = await buildAttempt();
      const payment = await initiatePayment(checkoutCode, attempt);
      // Save this attempt before leaving Checkout so the same tab can check its status on return.
      if (payment.redirectUrl && !saveCheckoutReturn(payment.id, order, checkoutCode)) {
        throw new CheckoutPaymentError('Payment was started. Allow session storage in this tab, then retry the same request to open the bank.', true);
      }
      setRetryAttempt(null);
      setPaymentResult({
        status: getPaymentResultStatus(payment.status),
        paymentId: payment.id,
      });
      if (payment.redirectUrl) {
        window.location.assign(payment.redirectUrl);
      }
    } catch (error) {
      setRetryAttempt(attempt && (!(error instanceof CheckoutPaymentError) || error.retryable) ? attempt : null);
      setPaymentError(error instanceof CheckoutPaymentError ? error.message : 'We could not start the payment.');
    } finally {
      submitting.current = false;
      setIsSubmitting(false);
    }
  }

  return (
    <CheckoutLayout order={order} title={paymentResult ? 'Payment status' : 'Payment options'}>
      {paymentResult ? (
        <PaymentResultView
          order={order}
          result={paymentResult}
          onTryAnotherMethod={handleTryAnotherMethod}
        />
      ) : (
        <div className="grid grid-cols-1 md:min-h-[390px] md:grid-cols-[270px_1fr]">
          <PaymentMethodMenu
            methods={PAYMENT_METHODS}
            selectedMethod={selectedMethod}
            onSelectMethod={handleSelectMethod}
          />

          <div className="flex flex-col justify-between p-4 sm:px-7 sm:py-6">
            <fieldset disabled={isSubmitting || retryAttempt !== null} className="m-0 min-w-0 border-0 p-0">
              {selectedMethod === 'upi' && (
                <UpiPanel orderId={order.orderId} onContinue={handleContinue} />
              )}

              {selectedMethod === 'netbanking' && (
                <NetBankingPanel
                  orderId={order.orderId}
                  banks={NET_BANKING_BANKS}
                  selectedBank={selectedBank}
                  onSelectBank={handleSelectBank}
                  onContinue={handleContinue}
                />
              )}

              {selectedMethod === 'card' && (
                <CardPanel onPay={handleCardSubmit} />
              )}
            </fieldset>

            {isSubmitting && (
              <div role="status" className="mt-5 flex items-center gap-2 text-sm text-slate-600">
                <SpinnerIcon /> Starting payment…
              </div>
            )}

            {paymentError && (
              <div className="mt-5 rounded-lg border border-rose-200 bg-rose-50 px-3.5 py-3 text-sm text-rose-800">
                <p role="alert" className="m-0">{paymentError}</p>
                {retryAttempt && (
                  <button
                    type="button"
                    className="mt-2 cursor-pointer font-semibold underline"
                    onClick={() => void submitPayment(() => retryAttempt)}
                  >
                    Retry payment request
                  </button>
                )}
              </div>
            )}

            {demoConfirmation && (
              <div
                className="mt-5 rounded-lg border border-blue-200 bg-blue-50 px-3.5 py-3 text-blue-950"
                role="status"
                aria-live="polite"
              >
                <div className="mb-1 text-[0.85rem] font-bold">
                  Demo mode: selection ready for backend initiation
                </div>
                <p className="m-0 text-[0.82rem] leading-relaxed">
                  Order <strong className="font-mono">{demoConfirmation.orderId}</strong> • Method:{' '}
                  <strong>{METHOD_LABELS[demoConfirmation.selectedMethod]}</strong>
                  {demoConfirmation.selectedBank ? (
                    <>
                      {' '}
                      • Bank: <strong>{demoConfirmation.selectedBank}</strong>
                    </>
                  ) : null}
                </p>
              </div>
            )}
          </div>
        </div>
      )}
    </CheckoutLayout>
  );
}
