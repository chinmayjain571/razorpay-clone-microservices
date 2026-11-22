import type { KeyboardEvent } from 'react';
import type { NetBankingBank, PaymentMethodId } from '../data/mockCheckoutData';
import { CheckCircleIcon, ChevronRightIcon } from './Icons';

interface NetBankingPanelProps {
  orderId: string;
  banks: NetBankingBank[];
  selectedBank: NetBankingBank | null;
  onSelectBank: (bank: NetBankingBank) => void;
  onContinue: (orderId: string, method: PaymentMethodId, bank?: NetBankingBank | null) => void;
}

export default function NetBankingPanel({
  orderId,
  banks,
  selectedBank,
  onSelectBank,
  onContinue,
}: NetBankingPanelProps) {
  const handleKeyDown = (event: KeyboardEvent<HTMLButtonElement>, index: number) => {
    if (event.key === 'ArrowDown' || event.key === 'ArrowRight') {
      event.preventDefault();
      const next = banks[(index + 1) % banks.length];
      onSelectBank(next);
      document.getElementById(`bank-${next.id}`)?.focus();
    } else if (event.key === 'ArrowUp' || event.key === 'ArrowLeft') {
      event.preventDefault();
      const prev = banks[(index - 1 + banks.length) % banks.length];
      onSelectBank(prev);
      document.getElementById(`bank-${prev.id}`)?.focus();
    }
  };

  return (
    <section
      id="panel-netbanking"
      role="tabpanel"
      aria-labelledby="tab-netbanking"
      className="flex flex-col"
    >
      <h2 className="mt-0 mb-1 text-base font-semibold text-slate-900">Net Banking</h2>
      <p className="mt-0 mb-3.5 text-[0.85rem] text-slate-500">Select your bank</p>

      <div className="flex flex-col gap-2.5" role="radiogroup" aria-label="Supported banks">
        {banks.map((bank, index) => {
          const isSelected = selectedBank?.id === bank.id;

          return (
            <button
              key={bank.id}
              id={`bank-${bank.id}`}
              type="button"
              role="radio"
              aria-checked={isSelected}
              onKeyDown={(e) => handleKeyDown(e, index)}
              onClick={() => onSelectBank(bank)}
              className={`flex min-h-[52px] w-full cursor-pointer items-center justify-between gap-3 rounded-lg border px-4 py-2.5 text-left transition-colors duration-150 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-blue-600 ${
                isSelected
                  ? 'border-blue-600 bg-blue-50 ring-1 ring-blue-600'
                  : 'border-slate-200 bg-white hover:border-slate-300 hover:bg-slate-50'
              }`}
            >
              <div className="flex items-center gap-3">
                <span
                  className={`inline-flex h-[30px] min-w-[40px] items-center justify-center rounded-md px-1.5 text-[0.72rem] font-bold tracking-wide ${bank.badgeClassName}`}
                  aria-hidden="true"
                >
                  {bank.initials}
                </span>
                <span
                  className={`text-[0.93rem] ${
                    isSelected ? 'font-semibold text-blue-900' : 'font-medium text-slate-900'
                  }`}
                >
                  {bank.name}
                </span>
              </div>
              <span className="inline-flex items-center text-slate-400">
                {isSelected ? <CheckCircleIcon /> : <ChevronRightIcon />}
              </span>
            </button>
          );
        })}
      </div>

      <div className="mt-5">
        <button
          type="button"
          disabled={!selectedBank}
          onClick={() => onContinue(orderId, 'netbanking', selectedBank)}
          className="inline-flex min-h-[44px] w-full cursor-pointer items-center justify-center whitespace-nowrap rounded-md bg-blue-600 px-5 py-2.5 text-[0.92rem] font-semibold text-white transition-colors duration-150 hover:bg-blue-700 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-blue-600 focus-visible:ring-4 focus-visible:ring-blue-600/25 disabled:cursor-not-allowed disabled:bg-slate-300 disabled:text-slate-500 sm:w-auto"
        >
          Continue with Net Banking
        </button>
      </div>
    </section>
  );
}
