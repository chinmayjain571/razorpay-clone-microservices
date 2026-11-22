import type { NetBankingBank, PaymentMethodId } from '../data/mockCheckoutData';
import { ChevronRightIcon, QrCodeIcon } from './Icons';

interface UpiPanelProps {
  orderId: string;
  onContinue: (orderId: string, method: PaymentMethodId, bank?: NetBankingBank | null) => void;
}

export default function UpiPanel({ orderId, onContinue }: UpiPanelProps) {

  return (
    <section
      id="panel-upi"
      role="tabpanel"
      aria-labelledby="tab-upi"
      className="flex flex-col"
    >
      <h2 className="mt-0 mb-4 text-base font-semibold text-slate-900">Pay by any UPI App</h2>

      <button
        type="button"
        onClick={() => onContinue(orderId, 'upi', null)}
        className="flex w-full cursor-pointer items-center justify-between gap-4 rounded-lg border border-slate-200 bg-white px-[18px] py-4 text-left transition-colors duration-150 hover:border-slate-300 hover:bg-slate-50 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-blue-600"
      >
        <div className="flex items-start gap-3.5">
          <span className="mt-0.5 shrink-0 text-slate-900">
            <QrCodeIcon />
          </span>
          <span className="text-[0.94rem] font-semibold text-slate-900">Continue with UPI</span>
        </div>
        <span className="shrink-0 text-slate-600">
          <ChevronRightIcon />
        </span>
      </button>
    </section>
  );
}
