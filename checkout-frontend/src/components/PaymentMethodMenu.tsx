import type { ComponentType, KeyboardEvent } from 'react';
import type { PaymentMethodId, PaymentMethodOption } from '../data/mockCheckoutData';
import { CardIcon, NetBankingIcon, UpiIcon } from './Icons';

const METHOD_ICONS: Record<PaymentMethodId, ComponentType> = {
  upi: UpiIcon,
  netbanking: NetBankingIcon,
  card: CardIcon,
};

interface PaymentMethodMenuProps {
  methods: PaymentMethodOption[];
  selectedMethod: PaymentMethodId;
  onSelectMethod: (methodId: PaymentMethodId) => void;
}

export default function PaymentMethodMenu({
  methods,
  selectedMethod,
  onSelectMethod,
}: PaymentMethodMenuProps) {
  const handleKeyDown = (event: KeyboardEvent<HTMLButtonElement>, index: number) => {
    if (event.key === 'ArrowDown' || event.key === 'ArrowRight') {
      event.preventDefault();
      const next = methods[(index + 1) % methods.length];
      onSelectMethod(next.id);
      document.getElementById(`tab-${next.id}`)?.focus();
    } else if (event.key === 'ArrowUp' || event.key === 'ArrowLeft') {
      event.preventDefault();
      const prev = methods[(index - 1 + methods.length) % methods.length];
      onSelectMethod(prev.id);
      document.getElementById(`tab-${prev.id}`)?.focus();
    }
  };

  return (
    <nav
      className="border-b border-slate-200 bg-slate-50/40 md:border-r md:border-b-0"
      aria-label="Payment methods"
    >
      <div className="flex flex-col" role="tablist" aria-orientation="vertical">
        {methods.map((method, index) => {
          const IconComponent = METHOD_ICONS[method.id];
          const isSelected = selectedMethod === method.id;

          return (
            <button
              key={method.id}
              type="button"
              role="tab"
              id={`tab-${method.id}`}
              aria-selected={isSelected}
              aria-controls={`panel-${method.id}`}
              tabIndex={isSelected ? 0 : -1}
              onKeyDown={(e) => handleKeyDown(e, index)}
              onClick={() => onSelectMethod(method.id)}
              className={`flex min-h-[52px] w-full cursor-pointer items-center gap-3.5 border-b border-slate-200 px-4 py-3.5 text-left text-[0.94rem] transition-colors duration-150 focus-visible:z-10 focus-visible:outline-2 focus-visible:outline-offset-[-2px] focus-visible:outline-blue-600 md:min-h-[58px] md:px-5 md:py-4 ${
                isSelected
                  ? 'bg-blue-50 font-semibold text-blue-600 ring-1 ring-inset ring-blue-200'
                  : 'bg-transparent font-medium text-slate-600 hover:bg-slate-50 hover:text-slate-900'
              }`}
            >
              <span className="inline-flex shrink-0 items-center justify-center">
                <IconComponent />
              </span>
              <span className="leading-snug">{method.label}</span>
            </button>
          );
        })}
      </div>
    </nav>
  );
}
