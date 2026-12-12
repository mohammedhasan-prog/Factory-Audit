import { useCallback, useEffect, useState } from 'react';
import {
  AlertCircle,
  ArrowLeft,
  Delete,
  Lock,
  Moon,
  ShieldCheck,
  Sun,
} from 'lucide-react';
import {
  AdminAuthSnapshot,
  MAX_PIN_LENGTH,
  MIN_PIN_LENGTH,
  adminAuthService,
} from '../data/adminAuth';

interface AdminLoginScreenProps {
  auth: AdminAuthSnapshot;
  isDark: boolean;
  onToggleTheme: () => void;
  onBack: () => void;
  onAuthenticated: () => void;
}

type SetupStep = 'CREATE' | 'CONFIRM';

export function AdminLoginScreen({
  auth,
  isDark,
  onToggleTheme,
  onBack,
  onAuthenticated,
}: AdminLoginScreenProps) {
  const isSetMode = !auth.isPinConfigured;

  const [pin, setPin] = useState('');
  const [firstPin, setFirstPin] = useState('');
  const [setupStep, setSetupStep] = useState<SetupStep>('CREATE');
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [isSubmitting, setIsSubmitting] = useState(false);
  const [lockoutSeconds, setLockoutSeconds] = useState<number>(() =>
    Math.ceil(adminAuthService.getLockoutRemainingMs() / 1000),
  );

  // Live countdown while locked out
  useEffect(() => {
    const syncCountdown = () => {
      const remaining = Math.ceil(adminAuthService.getLockoutRemainingMs() / 1000);
      setLockoutSeconds(remaining);
    };
    syncCountdown();
    if (auth.lockedUntil <= Date.now()) return;

    const timer = window.setInterval(syncCountdown, 250);
    return () => window.clearInterval(timer);
  }, [auth.lockedUntil]);

  const isLockedOut = !isSetMode && lockoutSeconds > 0;
  const canSubmit = pin.length >= MIN_PIN_LENGTH && pin.length <= MAX_PIN_LENGTH && !isSubmitting && !isLockedOut;

  const handleDigit = useCallback(
    (digit: string) => {
      if (isLockedOut || isSubmitting) return;
      setErrorMessage(null);
      setPin((prev) => (prev.length < MAX_PIN_LENGTH ? prev + digit : prev));
    },
    [isLockedOut, isSubmitting],
  );

  const handleBackspace = useCallback(() => {
    if (isLockedOut || isSubmitting) return;
    setErrorMessage(null);
    setPin((prev) => prev.slice(0, -1));
  }, [isLockedOut, isSubmitting]);

  const handleClear = useCallback(() => {
    if (isLockedOut || isSubmitting) return;
    setErrorMessage(null);
    setPin('');
  }, [isLockedOut, isSubmitting]);

  const handleSubmit = useCallback(async () => {
    if (!canSubmit) return;

    if (isSetMode) {
      if (setupStep === 'CREATE') {
        setFirstPin(pin);
        setPin('');
        setSetupStep('CONFIRM');
        setErrorMessage(null);
        return;
      }

      setIsSubmitting(true);
      const result = await adminAuthService.setInitialPin(firstPin, pin);
      setIsSubmitting(false);

      if (result.status === 'SUCCESS') {
        setPin('');
        setFirstPin('');
        onAuthenticated();
        return;
      }

      setErrorMessage(result.message);
      setPin('');
      if (result.status === 'MISMATCH') {
        setFirstPin('');
        setSetupStep('CREATE');
      }
      return;
    }

    setIsSubmitting(true);
    const result = await adminAuthService.verifyPin(pin);
    setIsSubmitting(false);

    if (result.status === 'SUCCESS') {
      setPin('');
      onAuthenticated();
      return;
    }

    setPin('');
    if (result.status === 'LOCKED_OUT') {
      const secs = Math.ceil(result.remainingMs / 1000);
      setLockoutSeconds(secs);
      setErrorMessage(`Too many wrong attempts. Admin access is locked for ${secs} seconds.`);
    } else if (result.status === 'INVALID_PIN') {
      const word = result.attemptsRemaining === 1 ? 'attempt' : 'attempts';
      setErrorMessage(`Incorrect PIN. ${result.attemptsRemaining} ${word} remaining.`);
    }
  }, [canSubmit, firstPin, isSetMode, onAuthenticated, pin, setupStep]);

  // Support physical keyboard entry for desktop operators
  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key >= '0' && e.key <= '9') {
        e.preventDefault();
        handleDigit(e.key);
      } else if (e.key === 'Backspace') {
        e.preventDefault();
        handleBackspace();
      } else if (e.key === 'Enter') {
        e.preventDefault();
        void handleSubmit();
      } else if (e.key === 'Escape') {
        e.preventDefault();
        onBack();
      }
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [handleBackspace, handleDigit, handleSubmit, onBack]);

  const title = isSetMode
    ? setupStep === 'CREATE'
      ? 'Set your Admin PIN'
      : 'Confirm your PIN'
    : 'Enter Admin PIN';

  const subtitle = isSetMode
    ? setupStep === 'CREATE'
      ? 'Choose a 4 to 6 digit numeric PIN to protect factory lot edits.'
      : 'Re-enter your PIN once more to verify.'
    : 'Enter your 4 to 6 digit admin PIN to unlock client and lot editing.';

  const submitLabel = isSetMode
    ? setupStep === 'CREATE'
      ? 'Continue'
      : isSubmitting
        ? 'Saving PIN...'
        : 'Confirm & Unlock'
    : isSubmitting
      ? 'Verifying...'
      : 'Unlock Admin';

  return (
    <div className="h-full flex flex-col bg-light-surface dark:bg-dark-surface">
      {/* Top App Bar */}
      <header className="shrink-0 z-20 bg-light-primary dark:bg-dark-primary-container text-light-on-primary dark:text-dark-on-primary-container shadow-sm">
        <div className="px-2 h-14 flex items-center justify-between">
          <div className="flex items-center gap-1 min-w-0">
            <button
              type="button"
              onClick={onBack}
              aria-label="Back to client list"
              className="w-11 h-11 rounded-full inline-flex items-center justify-center hover:bg-white/15 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-white/80 transition-colors shrink-0"
            >
              <ArrowLeft className="w-5 h-5" aria-hidden="true" />
            </button>
            <h1 className="text-base font-bold tracking-tight truncate">Admin Access</h1>
          </div>

          <button
            type="button"
            onClick={onToggleTheme}
            aria-label={isDark ? 'Switch to light theme' : 'Switch to dark theme'}
            className="w-11 h-11 rounded-full inline-flex items-center justify-center hover:bg-white/15 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-white/80 transition-colors shrink-0"
          >
            {isDark ? <Sun className="w-5 h-5" aria-hidden="true" /> : <Moon className="w-5 h-5" aria-hidden="true" />}
          </button>
        </div>
      </header>

      <main className="flex-1 overflow-y-auto px-5 py-5 flex flex-col justify-between gap-5">
        {/* Lock Icon + Heading + PIN Progress */}
        <section className="flex flex-col items-center text-center gap-2.5 pt-2">
          <div className="w-12 h-12 rounded-full bg-light-primary-container dark:bg-dark-primary-container text-light-on-primary-container dark:text-dark-on-primary-container flex items-center justify-center">
            {isSetMode && setupStep === 'CONFIRM' ? (
              <ShieldCheck className="w-6 h-6" aria-hidden="true" />
            ) : (
              <Lock className="w-6 h-6" aria-hidden="true" />
            )}
          </div>

          <div className="flex flex-col gap-1">
            <h2 className="text-lg font-bold text-light-on-surface dark:text-dark-on-surface text-balance">
              {title}
            </h2>
            <p className="text-xs leading-relaxed text-light-on-surface-variant dark:text-dark-on-surface-variant max-w-[300px]">
              {subtitle}
            </p>
          </div>

          {/* 4–6 Digit PIN Dot Indicator */}
          <div
            className="flex items-center justify-center gap-3.5 py-2"
            role="status"
            aria-label={`${pin.length} of ${MIN_PIN_LENGTH} to ${MAX_PIN_LENGTH} digits entered`}
          >
            {Array.from({ length: MAX_PIN_LENGTH }).map((_, index) => {
              const filled = index < pin.length;
              const isOptionalSlot = index >= MIN_PIN_LENGTH;
              return (
                <span
                  key={index}
                  className={`w-3.5 h-3.5 rounded-full transition-all duration-150 ${
                    filled
                      ? 'bg-light-primary dark:bg-dark-primary scale-110'
                      : isOptionalSlot
                        ? 'border-2 border-dashed border-light-outline-variant dark:border-dark-outline-variant'
                        : 'border-2 border-light-outline dark:border-dark-outline'
                  }`}
                />
              );
            })}
          </div>

          {/* Setup Step Banner */}
          {isSetMode && setupStep === 'CONFIRM' && !errorMessage && (
            <div className="w-full rounded-xl bg-light-primary-container dark:bg-dark-primary-container text-light-on-primary-container dark:text-dark-on-primary-container px-3.5 py-2.5 flex items-center justify-between gap-2 text-left">
              <div className="flex items-center gap-2 text-xs font-semibold">
                <ShieldCheck className="w-4 h-4 shrink-0" aria-hidden="true" />
                <span>Step 2 of 2: Re-enter PIN to confirm</span>
              </div>
              <button
                type="button"
                onClick={() => {
                  setSetupStep('CREATE');
                  setFirstPin('');
                  setPin('');
                  setErrorMessage(null);
                }}
                className="text-xs font-semibold underline shrink-0"
              >
                Reset
              </button>
            </div>
          )}

          {/* Lockout Banner */}
          {isLockedOut && (
            <div
              role="alert"
              className="w-full rounded-xl bg-light-error-container dark:bg-dark-error-container text-light-on-error-container dark:text-dark-on-error-container px-3.5 py-2.5 flex items-start gap-2.5 text-left"
            >
              <AlertCircle className="w-4 h-4 shrink-0 mt-0.5" aria-hidden="true" />
              <div className="flex flex-col gap-0.5">
                <span className="text-xs font-semibold">
                  Admin access locked (<span className="font-mono tabular-nums">{lockoutSeconds}s</span>)
                </span>
                <span className="text-xs">
                  Too many wrong PIN attempts. Wait for the timer to expire before trying again.
                </span>
              </div>
            </div>
          )}

          {/* Error Banner */}
          {!isLockedOut && errorMessage && (
            <div
              role="alert"
              className="w-full rounded-xl bg-light-error-container dark:bg-dark-error-container text-light-on-error-container dark:text-dark-on-error-container px-3.5 py-2.5 flex items-start gap-2.5 text-left"
            >
              <AlertCircle className="w-4 h-4 shrink-0 mt-0.5" aria-hidden="true" />
              <div className="flex flex-col gap-0.5">
                <span className="text-xs font-semibold">{errorMessage}</span>
                {!isSetMode && (
                  <span className="text-xs opacity-90">
                    5 failed attempts will lock admin access for 30 seconds.
                  </span>
                )}
              </div>
            </div>
          )}
        </section>

        {/* Numeric Keypad + Submit */}
        <div className="flex flex-col gap-4 pb-1">
          <section aria-label="PIN keypad" className="grid grid-cols-3 gap-2.5">
            {['1', '2', '3', '4', '5', '6', '7', '8', '9'].map((digit) => (
              <button
                key={digit}
                type="button"
                disabled={isLockedOut || isSubmitting}
                onClick={() => handleDigit(digit)}
                className="min-h-[52px] rounded-2xl bg-light-surface-container-low dark:bg-dark-surface-container border border-light-outline-variant dark:border-dark-outline-variant text-xl font-bold font-mono text-light-on-surface dark:text-dark-on-surface hover:bg-light-surface-container dark:hover:bg-dark-surface-container-high active:scale-95 disabled:opacity-40 disabled:pointer-events-none focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-light-primary dark:focus-visible:ring-dark-primary transition-all duration-100"
              >
                {digit}
              </button>
            ))}

            <button
              type="button"
              disabled={isLockedOut || isSubmitting || pin.length === 0}
              onClick={handleClear}
              className="min-h-[52px] rounded-2xl bg-light-surface-container-high dark:bg-dark-surface-container-high text-xs font-semibold text-light-on-surface-variant dark:text-dark-on-surface-variant hover:opacity-90 active:scale-95 disabled:opacity-40 disabled:pointer-events-none transition-all duration-100"
            >
              Clear
            </button>

            <button
              type="button"
              disabled={isLockedOut || isSubmitting}
              onClick={() => handleDigit('0')}
              className="min-h-[52px] rounded-2xl bg-light-surface-container-low dark:bg-dark-surface-container border border-light-outline-variant dark:border-dark-outline-variant text-xl font-bold font-mono text-light-on-surface dark:text-dark-on-surface hover:bg-light-surface-container dark:hover:bg-dark-surface-container-high active:scale-95 disabled:opacity-40 disabled:pointer-events-none focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-light-primary dark:focus-visible:ring-dark-primary transition-all duration-100"
            >
              0
            </button>

            <button
              type="button"
              aria-label="Backspace"
              disabled={isLockedOut || isSubmitting || pin.length === 0}
              onClick={handleBackspace}
              className="min-h-[52px] rounded-2xl bg-light-surface-container-high dark:bg-dark-surface-container-high text-light-on-surface dark:text-dark-on-surface inline-flex items-center justify-center hover:opacity-90 active:scale-95 disabled:opacity-40 disabled:pointer-events-none transition-all duration-100"
            >
              <Delete className="w-5 h-5" aria-hidden="true" />
            </button>
          </section>

          {/* Primary Submit CTA */}
          <button
            type="button"
            disabled={!canSubmit}
            onClick={() => void handleSubmit()}
            className="min-h-[48px] w-full px-6 py-3 rounded-full bg-light-primary dark:bg-dark-primary text-light-on-primary dark:text-dark-on-primary text-sm font-semibold hover:opacity-95 active:scale-[0.99] disabled:opacity-40 disabled:pointer-events-none focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-offset-2 focus-visible:ring-light-primary dark:focus-visible:ring-dark-primary transition-all duration-150"
          >
            {submitLabel}
          </button>
        </div>
      </main>
    </div>
  );
}
