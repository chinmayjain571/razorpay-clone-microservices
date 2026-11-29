import type { ReactNode } from 'react';
import type { OrderDetails } from '../data/mockCheckoutData';
import CheckoutHeader from './CheckoutHeader';
import { LockIcon, SpinnerIcon } from './Icons';

export function CheckoutLayout({ order, title, children }: {
  order: OrderDetails; title: string; children: ReactNode;
}) {
  return (
    <main className="flex min-h-screen items-start justify-center p-3 sm:items-center sm:px-4 sm:py-6">
      <div className="w-full max-w-[860px] overflow-hidden rounded-xl border border-slate-200 bg-white shadow-[0_8px_24px_rgba(15,23,42,0.06)]">
        <CheckoutHeader
          merchantName={order.merchantName}
          amountInInr={order.amountInInr}
          orderRef={order.receipt?.trim() || order.orderId}
        />
        <div className="border-b border-slate-200 px-4 py-3.5 sm:px-6 sm:py-4">
          <h2 className="m-0 text-base font-semibold text-slate-900">{title}</h2>
        </div>
        {children}
        <footer className="flex justify-center border-t border-slate-200 bg-slate-50 px-6 py-3">
          <span className="inline-flex items-center gap-1.5 text-xs text-slate-500">
            <LockIcon />
            Demo checkout • No real payment processed
          </span>
        </footer>
      </div>
    </main>
  );
}

export function CheckoutNotice({ title, message, loading = false, retry = false }: {
  title: string; message: string; loading?: boolean; retry?: boolean;
}) {
  return (
    <main className="flex min-h-screen items-center justify-center p-4">
      <section
        className="w-full max-w-md rounded-xl border border-slate-200 bg-white px-6 py-8 text-center shadow-sm"
        role={loading ? 'status' : 'alert'}
      >
        {loading && <div className="mb-3 flex justify-center" aria-hidden="true"><SpinnerIcon /></div>}
        <h1 className="m-0 text-lg font-bold text-slate-900">{title}</h1>
        <p className="mt-2 mb-0 text-sm leading-relaxed text-slate-600">{message}</p>
        {retry && (
          <button
            type="button"
            className="mt-5 cursor-pointer rounded-md bg-blue-600 px-4 py-2.5 text-sm font-semibold text-white hover:bg-blue-700"
            onClick={() => window.location.reload()}
          >
            Try again
          </button>
        )}
      </section>
    </main>
  );
}
