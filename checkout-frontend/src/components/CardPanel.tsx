import { EyeOffIcon } from './Icons';

export default function CardPanel() {
  return (
    <section
      id="panel-card"
      role="tabpanel"
      aria-labelledby="tab-card"
      className="flex flex-col"
    >
      <h2 className="mt-0 mb-4 text-base font-semibold text-slate-900">Debit/Credit Card</h2>
      <p id="card-unavailable" className="mt-0 mb-4 text-sm text-slate-600">
        Card payments are currently unavailable.
      </p>

      <form
        autoComplete="off"
        aria-describedby="card-unavailable"
        onSubmit={(event) => event.preventDefault()}
      >
        <fieldset disabled className="m-0 min-w-0 border-0 p-0">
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
                type="text"
                inputMode="numeric"
                placeholder="1234 5678 9012 3456"
                pattern="[0-9](?: ?[0-9]){12,18}"
                title="Enter 13 to 19 digits, with optional spaces."
                maxLength={23}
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
                  type="text"
                  inputMode="numeric"
                  placeholder="MM/YY"
                  pattern="(?:0[1-9]|1[0-2])/?[0-9]{2}"
                  title="Enter MM/YY or MMYY."
                  maxLength={5}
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
                    type="password"
                    inputMode="numeric"
                    placeholder="•••"
                    pattern="[0-9]{3,4}"
                    title="Enter 3 or 4 digits."
                    maxLength={4}
                    required
                    className="w-full border-0 border-b border-slate-300 bg-transparent pt-1.5 pb-2 pr-7 font-mono text-[0.95rem] font-medium text-slate-900 tabular-nums focus:border-blue-600 focus:outline-none"
                  />
                  <span
                    className="pointer-events-none absolute right-0.5 inline-flex text-slate-400"
                    aria-hidden="true"
                  >
                    <EyeOffIcon />
                  </span>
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
                type="text"
                placeholder="Name on card"
                required
                className="w-full border-0 border-b border-slate-300 bg-transparent pt-1.5 pb-2 text-[0.95rem] font-medium text-slate-900 focus:border-blue-600 focus:outline-none"
              />
            </div>
          </div>

          <div className="mt-5">
            <button
              type="button"
              disabled
              className="inline-flex min-h-[44px] w-full cursor-not-allowed items-center justify-center whitespace-nowrap rounded-md bg-slate-300 px-5 py-2.5 text-[0.92rem] font-semibold text-slate-500 sm:w-auto"
            >
              Pay
            </button>
          </div>
        </fieldset>
      </form>
    </section>
  );
}
