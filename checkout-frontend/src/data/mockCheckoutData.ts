export type PaymentMethodId = 'upi' | 'netbanking' | 'card';

export type PaymentResultStatus = 'processing' | 'success' | 'failed' | 'refunded';

export interface PaymentResultState {
  status: PaymentResultStatus;
  paymentId?: string;
  failureReason?: string | null;
  isDemoPreview?: boolean;
}

export interface OrderDetails {
  orderId: string;
  receipt: string | null;
  merchantName: string;
  amountInInr: number;
  currency: 'INR';
  returnUrl: string | null;
}

export interface PaymentMethodOption {
  id: PaymentMethodId;
  label: string;
}

export interface NetBankingBank {
  id: string;
  name: string;
  initials: string;
  badgeClassName: string;
}

export const DEFAULT_ORDER: OrderDetails = {
  orderId: 'ORD-DEMO-99801',
  receipt: null,
  merchantName: 'Demo Store',
  amountInInr: 998.0,
  currency: 'INR',
  returnUrl: null,
};

export const PAYMENT_METHODS: PaymentMethodOption[] = [
  {
    id: 'upi',
    label: 'Pay by any UPI App',
  },
  {
    id: 'netbanking',
    label: 'Net Banking',
  },
  {
    id: 'card',
    label: 'Debit/Credit Card',
  },
];

export const NET_BANKING_BANKS: NetBankingBank[] = [
  {
    id: 'indian_bank',
    name: 'Indian Bank',
    initials: 'IB',
    badgeClassName: 'bg-sky-100 text-sky-700',
  },
  {
    id: 'sbi',
    name: 'SBI',
    initials: 'SBI',
    badgeClassName: 'bg-blue-100 text-blue-700',
  },
  {
    id: 'hdfc',
    name: 'HDFC Bank',
    initials: 'HDFC',
    badgeClassName: 'bg-indigo-100 text-indigo-800',
  },
  {
    id: 'icici',
    name: 'ICICI Bank',
    initials: 'ICICI',
    badgeClassName: 'bg-amber-100 text-amber-800',
  },
];

function sanitizeReturnUrl(rawUrl: string | null): string | null {
  if (!rawUrl) {
    return null;
  }

  const trimmed = rawUrl.trim();
  if (!trimmed) {
    return null;
  }

  if (trimmed.startsWith('/')) {
    return trimmed;
  }

  try {
    const parsed = new URL(trimmed);
    if (parsed.protocol === 'http:' || parsed.protocol === 'https:') {
      return parsed.toString();
    }
  } catch {
    return null;
  }

  return null;
}

export function getOrderFromUrl(searchString: string): OrderDetails {
  const params = new URLSearchParams(searchString);
  const urlOrderId = params.get('orderId')?.trim();
  const urlReturnUrl = sanitizeReturnUrl(params.get('returnUrl'));

  return {
    ...DEFAULT_ORDER,
    orderId: urlOrderId || DEFAULT_ORDER.orderId,
    returnUrl: urlReturnUrl ?? DEFAULT_ORDER.returnUrl,
  };
}

export function getDemoStatusFromUrl(searchString: string): PaymentResultState | null {
  const params = new URLSearchParams(searchString);
  const rawStatus = params.get('demoStatus')?.trim().toLowerCase();

  if (rawStatus === 'processing') {
    return {
      status: 'processing',
      isDemoPreview: true,
    };
  }

  if (rawStatus === 'success') {
    return {
      status: 'success',
      isDemoPreview: true,
    };
  }

  if (rawStatus === 'failed') {
    const reasonParam = params.get('reason')?.trim();
    return {
      status: 'failed',
      failureReason:
        reasonParam || 'Bank authorization was declined. No amount has been debited.',
      isDemoPreview: true,
    };
  }

  return null;
}

export function formatInr(amount: number): string {
  return new Intl.NumberFormat('en-IN', {
    style: 'currency',
    currency: 'INR',
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  }).format(amount);
}
