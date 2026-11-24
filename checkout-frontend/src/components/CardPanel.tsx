import { useRef, useState, type FormEvent, type KeyboardEvent } from 'react';
import type { CardDetails } from '../data/checkoutPayment';
import { EyeIcon, EyeOffIcon } from './Icons';

interface CardPanelProps {
  onPay: (details: CardDetails, idempotencyKey: string, clearCardDetails: () => void) => void;
}

function formatNumericInput(
  event: FormEvent<HTMLInputElement>,
  maxDigits: number,
  format: (digits: string) => string,
) {
  const input = event.currentTarget;
  const formatted = format(input.value.replace(/\D/g, '').slice(0, maxDigits));
  if (input.value === formatted) return;

  // Preserve the caret relative to the digits when separators move.
  let digitsBeforeCaret = input.value.slice(0, input.selectionStart ?? input.value.length).replace(/\D/g, '').length;
  let caret = 0;
  while (caret < formatted.length && digitsBeforeCaret > 0) {
    if (/\d/.test(formatted.charAt(caret))) digitsBeforeCaret--;
    caret++;
  }
  const inputType = (event.nativeEvent as InputEvent).inputType ?? '';
  if (!inputType.startsWith('delete') && /[ /]/.test(formatted.charAt(caret))) caret++;

  input.value = formatted;
  input.setSelectionRange(caret, caret);
}

function skipSeparatorWhenDeleting(event: KeyboardEvent<HTMLInputElement>) {
  const input = event.currentTarget;
  const { selectionStart, selectionEnd, value } = input;
  if (event.ctrlKey || event.metaKey || event.altKey || selectionStart === null || selectionStart !== selectionEnd) return;

  // Let Backspace and Delete reach the adjacent digit in one keystroke.
  if (event.key === 'Backspace' && /[ /]/.test(value.charAt(selectionStart - 1))) {
    input.setSelectionRange(selectionStart - 1, selectionStart - 1);
  } else if (event.key === 'Delete' && /[ /]/.test(value.charAt(selectionStart))) {
    input.setSelectionRange(selectionStart + 1, selectionStart + 1);
  }
}

export default function CardPanel({ onPay }: CardPanelProps) {
  const tokenizationKey = useRef<string | null>(null);
  const [cvvVisible, setCvvVisible] = useState(false);

  const handleSubmit = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const form = event.currentTarget;
    const fields = new FormData(form);
    const expiry = String(fields.get('expiry')).replace('/', '');

    // Resubmitting unchanged fields retries the same tokenization request.
    tokenizationKey.current ??= crypto.randomUUID();
    const details: CardDetails = {
      pan: String(fields.get('pan')).replaceAll(' ', ''),
      cvv: String(fields.get('cvv')),
      expiryMonth: Number(expiry.slice(0, 2)),
      expiryYear: 2000 + Number(expiry.slice(2)),
      cardHolderName: String(fields.get('cardHolderName')).trim(),
    };
    setCvvVisible(false);
    onPay(details, tokenizationKey.current, () => {
      form.reset();
      tokenizationKey.current = null;
    });
  };

  return (
    <section
      id="panel-card"
      role="tabpanel"
      aria-labelledby="tab-card"
      className="flex flex-col"
    >
      <h2 className="mt-0 mb-4 text-base font-semibold text-slate-900">Debit/Credit Card</h2>
      <p id="card-demo-note" className="mt-0 mb-4 text-sm text-slate-600">
        Use a test card for this demo checkout.
      </p>

      <form
        method="post"
        autoComplete="off"
        aria-describedby="card-demo-note"
        onInput={() => { tokenizationKey.current = null; }}
        onSubmit={handleSubmit}
      >
        <fieldset className="m-0 min-w-0 border-0 p-0">
          <div className="flex flex-col gap-[18px] rounded-lg border border-slate-200 bg-white p-5">
            <div className="flex flex-col gap-1.5">
              <label
                htmlFor="demo-card-number"
                className="text-xs font-semibold tracking-wide text-slate-500"
              >
                Card Number
              </label>
              <input
                id="demo-card-number"
                name="pan"
                type="text"
                inputMode="numeric"
                placeholder="1234 5678 9012 3456"
                pattern="[0-9](?: ?[0-9]){12,18} ?"
                title="Enter 13 to 19 digits, with optional spaces."
                onInput={(event) => formatNumericInput(event, 19, (digits) => digits.replace(/[0-9]{4}/g, '$& '))}
                onKeyDown={skipSeparatorWhenDeleting}
                required
                className="w-full border-0 border-b border-slate-300 bg-transparent pt-1.5 pb-2 font-mono text-[0.95rem] font-medium text-slate-900 tabular-nums focus:border-blue-600 focus:outline-none"
              />
            </div>

            <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 sm:gap-6">
              <div className="flex flex-col gap-1.5">
                <label
                  htmlFor="demo-card-expiry"
                  className="text-xs font-semibold tracking-wide text-slate-500"
                >
                  Expiry (MM/YY)
                </label>
                <input
                  id="demo-card-expiry"
                  name="expiry"
                  type="text"
                  inputMode="numeric"
                  placeholder="MM/YY"
                  pattern="(?:0[1-9]|1[0-2])/?[0-9]{2}"
                  title="Enter MM/YY or MMYY."
                  onInput={(event) => formatNumericInput(event, 4, (digits) => digits.replace(/^[0-9]{2}/, '$&/'))}
                  onKeyDown={skipSeparatorWhenDeleting}
                  required
                  className="w-full border-0 border-b border-slate-300 bg-transparent pt-1.5 pb-2 font-mono text-[0.95rem] font-medium text-slate-900 tabular-nums focus:border-blue-600 focus:outline-none"
                />
              </div>

              <div className="flex flex-col gap-1.5">
                <label
                  htmlFor="demo-card-cvv"
                  className="text-xs font-semibold tracking-wide text-slate-500"
                >
                  CVV
                </label>
                <div className="relative flex items-center">
                  <input
                    id="demo-card-cvv"
                    name="cvv"
                    type={cvvVisible ? 'text' : 'password'}
                    inputMode="numeric"
                    placeholder="•••"
                    pattern="[0-9]{3,4}"
                    title="Enter 3 or 4 digits."
                    maxLength={4}
                    required
                    className="w-full border-0 border-b border-slate-300 bg-transparent pt-1.5 pb-2 pr-10 font-mono text-[0.95rem] font-medium text-slate-900 tabular-nums focus:border-blue-600 focus:outline-none"
                  />
                  <button
                    type="button"
                    aria-label={cvvVisible ? 'Hide CVV' : 'Show CVV'}
                    aria-controls="demo-card-cvv"
                    onClick={() => setCvvVisible((visible) => !visible)}
                    className="absolute right-0 inline-flex size-8 cursor-pointer items-center justify-center rounded text-slate-500 hover:text-slate-900 focus-visible:outline-2 focus-visible:outline-blue-600 disabled:cursor-not-allowed"
                  >
                    {cvvVisible ? <EyeOffIcon /> : <EyeIcon />}
                  </button>
                </div>
              </div>
            </div>

            <div className="flex flex-col gap-1.5">
              <label
                htmlFor="demo-card-holder"
                className="text-xs font-semibold tracking-wide text-slate-500"
              >
                Card Holder Name
              </label>
              <input
                id="demo-card-holder"
                name="cardHolderName"
                type="text"
                placeholder="Name on card"
                minLength={3}
                required
                className="w-full border-0 border-b border-slate-300 bg-transparent pt-1.5 pb-2 text-[0.95rem] font-medium text-slate-900 focus:border-blue-600 focus:outline-none"
              />
            </div>
          </div>

          <div className="mt-5">
            <button
              type="submit"
              className="inline-flex min-h-[44px] w-full cursor-pointer items-center justify-center whitespace-nowrap rounded-md bg-blue-600 px-5 py-2.5 text-[0.92rem] font-semibold text-white transition-colors hover:bg-blue-700 disabled:cursor-not-allowed disabled:bg-slate-300 disabled:text-slate-500 sm:w-auto"
            >
              Pay
            </button>
          </div>
        </fieldset>
      </form>
    </section>
  );
}
