import { useEffect, useState } from 'react';
import { AlertCircle, ArrowLeft, Delete, KeyRound } from 'lucide-react';
import {
  MAX_PIN_LENGTH,
  MIN_PIN_LENGTH,
  adminAuthService,
  isValidPinFormat,
} from '../data/adminAuth';

interface ChangePinScreenProps {
  onBack: () => void;
  onPinChanged: () => void;
}

type Step = 'CURRENT' | 'NEW' | 'CONFIRM';

export function ChangePinScreen({ onBack, onPinChanged }: ChangePinScreenProps) {
  const [step, setStep] = useState<Step>('CURRENT');
  const [currentPin, setCurrentPin] = useState('');
  const [newPin, setNewPin] = useState('');
  const [input, setInput] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [lockoutSeconds, setLockoutSeconds] = useState(() =>
    Math.ceil(adminAuthService.getLockoutRemainingMs() / 1000),
  );
  const [busy, setBusy] = useState(false);

  const isLockedOut = lockoutSeconds > 0;

  useEffect(() => {
    if (lockoutSeconds <= 0) return;
    const timer = window.setInterval(() => {
      const remaining = Math.ceil(adminAuthService.getLockoutRemainingMs() / 1000);
      setLockoutSeconds(Math.max(0, remaining));
      if (remaining <= 0) setError(null);
    }, 500);
    return () => window.clearInterval(timer);
  }, [lockoutSeconds]);

  const handleDigit = (digit: string) => {
    if (isLockedOut || busy || input.length >= MAX_PIN_LENGTH) return;
    setInput((prev) => prev + digit);
    setError(null);
  };

  const handleBackspace = () => {
    if (isLockedOut || busy || input.length === 0) return;
    setInput((prev) => prev.slice(0, -1));
    setError(null);
  };

  const handleClear = () => {
    if (isLockedOut || busy) return;
    setInput('');
    setError(null);
  };

  const handleSubmit = async () => {
    if (isLockedOut || busy) return;
    if (!isValidPinFormat(input)) {
      setError(`PIN must be ${MIN_PIN_LENGTH}–${MAX_PIN_LENGTH} digits.`);
      return;
    }

    if (step === 'CURRENT') {
      setCurrentPin(input);
      setInput('');
      setError(null);
      setStep('NEW');
      return;
    }

    if (step === 'NEW') {
      if (input === currentPin) {
        setInput('');
        setError('New PIN must be different from your current PIN.');
        return;
      }
      setNewPin(input);
      setInput('');
      setError(null);
      setStep('CONFIRM');
      return;
    }

    setBusy(true);
    try {
      const result = await adminAuthService.changePin(currentPin, newPin, input);
      if (result.status === 'SUCCESS') {
        onPinChanged();
        return;
      }
      if (result.status === 'LOCKED_OUT') {
        setCurrentPin('');
        setNewPin('');
        setInput('');
        setStep('CURRENT');
        setLockoutSeconds(Math.ceil(result.remainingMs / 1000));
        setError('Too many wrong attempts. Temporarily locked out.');
        return;
      }
      if (result.status === 'INVALID_CURRENT_PIN') {
        setCurrentPin('');
        setNewPin('');
        setInput('');
        setStep('CURRENT');
        setError(result.message);
        return;
      }
      if (result.status === 'MISMATCH' || result.status === 'INVALID_NEW_FORMAT') {
        setNewPin('');
        setInput('');
        setStep('NEW');
        setError(result.message);
        return;
      }
      setError(result.message);
    } finally {
      setBusy(false);
    }
  };

  const copy =
    step === 'CURRENT'
      ? {
          stepLabel: 'Step 1 of 3',
          title: 'Enter Current PIN',
          subtitle: 'Verify your existing 4–6 digit administrator PIN.',
          cta: 'Continue',
        }
      : step === 'NEW'
        ? {
            stepLabel: 'Step 2 of 3',
            title: 'Enter New PIN',
            subtitle: 'Choose a new 4–6 digit PIN for administrator access.',
            cta: 'Next',
          }
        : {
            stepLabel: 'Step 3 of 3',
            title: 'Confirm New PIN',
            subtitle: 'Re-enter your new PIN to save changes.',
            cta: 'Update PIN',
          };

  return (
    <div className="h-full flex flex-col bg-light-surface dark:bg-dark-surface">
      <header className="shrink-0 z-20 bg-light-primary dark:bg-dark-primary-container text-light-on-primary dark:text-dark-on-primary-container shadow-sm">
        <div className="px-2 h-14 flex items-center gap-1">
          <button
            type="button"
            onClick={onBack}
            aria-label="Back to client list"
            className="w-12 h-12 rounded-full inline-flex items-center justify-center hover:bg-white/15 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-white/80 transition-colors shrink-0"
          >
            <ArrowLeft className="w-5 h-5" aria-hidden="true" />
          </button>
          <h1 className="text-base font-bold tracking-tight truncate">Change Admin PIN</h1>
        </div>
      </header>

      <main className="flex-1 overflow-y-auto px-5 py-6 flex flex-col items-center gap-5">
        <div className="w-14 h-14 rounded-full bg-light-primary-container dark:bg-dark-primary-container text-light-on-primary-container dark:text-dark-on-primary-container flex items-center justify-center shrink-0">
          <KeyRound className="w-6 h-6" aria-hidden="true" />
        </div>

        <div className="text-center flex flex-col gap-1">
          <span className="text-xs font-semibold text-light-primary dark:text-dark-primary uppercase tracking-wider">
            {copy.stepLabel}
          </span>
          <h2 className="text-xl font-bold text-light-on-surface dark:text-dark-on-surface">
            {copy.title}
          </h2>
          <p className="text-xs text-light-on-surface-variant dark:text-dark-on-surface-variant max-w-[280px]">
            {copy.subtitle}
          </p>
        </div>

        {isLockedOut ? (
          <div
            role="alert"
            className="w-full rounded-xl bg-light-error-container dark:bg-dark-error-container text-light-on-error-container dark:text-dark-on-error-container px-3.5 py-2.5 flex items-center gap-2.5 text-xs font-semibold"
          >
            <AlertCircle className="w-4 h-4 shrink-0" aria-hidden="true" />
            <span>Locked out for {lockoutSeconds}s due to repeated wrong attempts.</span>
          </div>
        ) : (
          error && (
            <div
              role="alert"
              className="w-full rounded-xl bg-light-error-container dark:bg-dark-error-container text-light-on-error-container dark:text-dark-on-error-container px-3.5 py-2.5 flex items-center gap-2.5 text-xs font-semibold"
            >
              <AlertCircle className="w-4 h-4 shrink-0" aria-hidden="true" />
              <span>{error}</span>
            </div>
          )
        )}

        {/* PIN Dots */}
        <div
          aria-label={`${input.length} of ${MAX_PIN_LENGTH} digits entered`}
          className="flex items-center justify-center gap-3 py-1"
        >
          {Array.from({ length: MAX_PIN_LENGTH }).map((_, i) => (
            <span
              key={i}
              className={`w-3.5 h-3.5 rounded-full transition-colors ${
                i < input.length
                  ? 'bg-light-primary dark:bg-dark-primary'
                  : 'border-2 border-light-outline dark:border-dark-outline bg-transparent'
              }`}
            />
          ))}
        </div>

        {/* Numeric Keypad (48px+ touch targets) */}
        <div className="w-full grid grid-cols-3 gap-2.5">
          {['1', '2', '3', '4', '5', '6', '7', '8', '9'].map((digit) => (
            <button
              key={digit}
              type="button"
              disabled={isLockedOut || busy}
              onClick={() => handleDigit(digit)}
              className="min-h-[54px] rounded-xl bg-light-surface-container-lowest dark:bg-dark-surface-container-low border border-light-outline-variant dark:border-dark-outline-variant text-xl font-bold text-light-on-surface dark:text-dark-on-surface hover:bg-light-surface-container-low dark:hover:bg-dark-surface-container active:scale-95 disabled:opacity-40 transition-all font-mono"
            >
              {digit}
            </button>
          ))}

          <button
            type="button"
            disabled={isLockedOut || busy || input.length === 0}
            onClick={handleClear}
            className="min-h-[54px] rounded-xl bg-light-surface-container-high dark:bg-dark-surface-container-high text-xs font-semibold text-light-on-surface dark:text-dark-on-surface hover:opacity-90 active:scale-95 disabled:opacity-40 transition-all"
          >
            Clear
          </button>

          <button
            type="button"
            disabled={isLockedOut || busy}
            onClick={() => handleDigit('0')}
            className="min-h-[54px] rounded-xl bg-light-surface-container-lowest dark:bg-dark-surface-container-low border border-light-outline-variant dark:border-dark-outline-variant text-xl font-bold text-light-on-surface dark:text-dark-on-surface hover:bg-light-surface-container-low dark:hover:bg-dark-surface-container active:scale-95 disabled:opacity-40 transition-all font-mono"
          >
            0
          </button>

          <button
            type="button"
            aria-label="Delete last digit"
            disabled={isLockedOut || busy || input.length === 0}
            onClick={handleBackspace}
            className="min-h-[54px] rounded-xl bg-light-surface-container-high dark:bg-dark-surface-container-high text-light-on-surface dark:text-dark-on-surface inline-flex items-center justify-center hover:opacity-90 active:scale-95 disabled:opacity-40 transition-all"
          >
            <Delete className="w-5 h-5" aria-hidden="true" />
          </button>
        </div>

        <button
          type="button"
          disabled={isLockedOut || busy || !isValidPinFormat(input)}
          onClick={handleSubmit}
          className="w-full min-h-[50px] rounded-xl bg-light-primary dark:bg-dark-primary text-light-on-primary dark:text-dark-on-primary text-sm font-semibold disabled:opacity-40 hover:opacity-95 active:scale-[0.99] transition-all"
        >
          {copy.cta}
        </button>
      </main>
    </div>
  );
}
