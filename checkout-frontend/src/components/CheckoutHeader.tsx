import { StoreIcon } from './Icons';
import { formatInr } from '../data/mockCheckoutData';

interface CheckoutHeaderProps {
  merchantName: string;
  amountInInr: number;
  orderRef: string;
}

export default function CheckoutHeader({
  merchantName,
  amountInInr,
  orderRef,
}: CheckoutHeaderProps) {
  return (
    <header className="flex flex-col items-start justify-between gap-4 border-b border-slate-200 bg-gradient-to-b from-white to-slate-50/80 px-4 py-4 sm:px-6 sm:py-5 md:flex-row md:items-center">
      <div className="flex min-w-0 items-center gap-3.5">
        <div
          className="flex h-11 w-11 shrink-0 items-center justify-center rounded-[10px] border border-blue-200 bg-blue-50 text-blue-600"
          aria-hidden="true"
        >
          <StoreIcon />
        </div>
        <div className="min-w-0">
          <div className="flex flex-wrap items-center gap-2">
            <h1 className="m-0 text-[1.05rem] font-bold text-slate-900">{merchantName}</h1>
            <span className="text-slate-300" aria-hidden="true">
              ·
            </span>
            <span className="text-xs font-semibold text-blue-600">Demo checkout</span>
          </div>
          <p className="mt-1 mb-0 break-all text-[0.8rem] text-slate-500">
            Order ref:{' '}
            <span className="font-mono font-medium text-slate-700">{orderRef}</span>
          </p>
        </div>
      </div>

      <div className="flex w-full shrink-0 items-baseline justify-between border-t border-slate-200 pt-2.5 text-left md:block md:w-auto md:border-t-0 md:pt-0 md:text-right">
        <span className="mb-0.5 block text-xs font-medium text-slate-500">Total payable</span>
        <div className="text-2xl font-bold tracking-tight text-slate-900 tabular-nums">
          {formatInr(amountInInr)}
        </div>
      </div>
    </header>
  );
}
