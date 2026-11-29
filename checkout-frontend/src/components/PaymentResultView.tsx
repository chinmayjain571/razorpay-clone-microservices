import {
  formatInr,
  type OrderDetails,
  type PaymentResultState,
} from '../data/mockCheckoutData';
import { FailedCrossIcon, SpinnerIcon, SuccessCheckIcon } from './Icons';

interface PaymentResultViewProps {
  order: OrderDetails;
  result: PaymentResultState;
  onTryAnotherMethod?: () => void;
  checkingStatus?: boolean;
}

export default function PaymentResultView({
  order,
  result,
  onTryAnotherMethod,
  checkingStatus = false,
}: PaymentResultViewProps) {
  const { status, failureReason, paymentId } = result;
  const formattedAmount = formatInr(order.amountInInr);

  return (
    <section
      className="flex min-h-[340px] flex-col items-center justify-center px-4 py-8 sm:min-h-[390px] sm:px-8 sm:py-10"
      role={status === 'failed' ? 'alert' : 'status'}
      aria-live="polite"
    >
      <div className="flex w-full max-w-[440px] flex-col items-center text-center">

        {status === 'processing' && (
          <>
            <div className="mb-4 flex h-14 w-14 items-center justify-center rounded-full bg-blue-50 ring-1 ring-blue-100">
              <SpinnerIcon />
            </div>
            <h3 className="mt-0 mb-2 text-lg font-bold text-slate-900">
              {paymentId && !checkingStatus ? 'Payment initiation accepted' : 'Checking your payment'}
            </h3>
            <p className="mt-0 mb-6 text-sm leading-relaxed text-slate-500">
              {checkingStatus ? 'Please wait while we confirm the result with the payment service.'
                : paymentId ? 'Authorization is pending.'
                : 'Please wait while we confirm your payment status. Do not close or refresh this window.'}
            </p>
          </>
        )}

        {status === 'success' && (
          <>
            <div className="mb-4 flex h-14 w-14 items-center justify-center rounded-full bg-emerald-50 ring-1 ring-emerald-200">
              <SuccessCheckIcon />
            </div>
            <h3 className="mt-0 mb-2 text-lg font-bold text-slate-900">
              Payment successful
            </h3>
            <p className="mt-0 mb-6 text-sm leading-relaxed text-slate-500">
              Your payment to {order.merchantName} has been confirmed.
            </p>
          </>
        )}

        {status === 'failed' && (
          <>
            <div className="mb-4 flex h-14 w-14 items-center justify-center rounded-full bg-rose-50 ring-1 ring-rose-200">
              <FailedCrossIcon />
            </div>
            <h3 className="mt-0 mb-2 text-lg font-bold text-slate-900">
              Payment failed
            </h3>
            {failureReason ? (
              <p className="mt-0 mb-6 text-sm leading-relaxed text-rose-700">
                {failureReason}
              </p>
            ) : (
              <p className="mt-0 mb-6 text-sm leading-relaxed text-slate-500">
                {onTryAnotherMethod
                  ? 'We could not complete your payment. Please try another payment method.'
                  : 'This payment attempt could not be completed.'}
              </p>
            )}
          </>
        )}

        {status === 'refunded' && (
          <h3 className="mt-0 mb-6 text-lg font-bold text-slate-900">Payment refunded</h3>
        )}

        <dl className="m-0 w-full divide-y divide-slate-200 rounded-lg border border-slate-200 bg-slate-50/70 text-left">
          <div className="flex items-center justify-between gap-4 px-4 py-3">
            <dt className="text-xs font-medium text-slate-500">
              {status === 'success' ? 'Amount paid' : 'Amount'}
            </dt>
            <dd className="m-0 text-sm font-bold text-slate-900 tabular-nums">
              {formattedAmount}
            </dd>
          </div>
          <div className="flex items-center justify-between gap-4 px-4 py-3">
            <dt className="text-xs font-medium text-slate-500">Order ID</dt>
            <dd className="m-0 break-all font-mono text-xs font-semibold text-slate-800">
              {order.orderId}
            </dd>
          </div>
          {paymentId && (
            <div className="flex items-center justify-between gap-4 px-4 py-3">
              <dt className="text-xs font-medium text-slate-500">Payment ID</dt>
              <dd className="m-0 break-all font-mono text-xs font-semibold text-slate-800">{paymentId}</dd>
            </div>
          )}
        </dl>

        {status === 'success' && order.returnUrl && (
          <div className="mt-6 w-full sm:w-auto">
            <a
              href={order.returnUrl}
              className="inline-flex min-h-[44px] w-full items-center justify-center whitespace-nowrap rounded-md bg-blue-600 px-6 py-2.5 text-[0.92rem] font-semibold text-white no-underline transition-colors duration-150 hover:bg-blue-700 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-blue-600 focus-visible:ring-4 focus-visible:ring-blue-600/25 sm:w-auto"
            >
              Back to store
            </a>
          </div>
        )}

        {status === 'failed' && onTryAnotherMethod && (
          <div className="mt-6 w-full sm:w-auto">
            <button
              type="button"
              onClick={onTryAnotherMethod}
              className="inline-flex min-h-[44px] w-full cursor-pointer items-center justify-center whitespace-nowrap rounded-md bg-blue-600 px-6 py-2.5 text-[0.92rem] font-semibold text-white transition-colors duration-150 hover:bg-blue-700 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-blue-600 focus-visible:ring-4 focus-visible:ring-blue-600/25 sm:w-auto"
            >
              Try another payment method
            </button>
          </div>
        )}
      </div>
    </section>
  );
}
