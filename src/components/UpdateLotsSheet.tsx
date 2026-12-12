import { useState } from 'react';
import { AlertCircle, Minus, Plus } from 'lucide-react';
import {
  LotUpdateResult,
  computeLotMetrics,
  validateLotsProcessed,
  validateLotsSent,
} from '../domain/lotRules';
import { Client, ClientStatus, QualityLot } from '../types/models';

interface UpdateLotsSheetProps {
  client: Client;
  qualityLot?: QualityLot;
  initialField?: 'processed' | 'sent';
  initialProcessedDraft?: number;
  onCancel: () => void;
  onConfirm: (payload: {
    field: 'processed' | 'sent';
    newValue: number;
    note: string;
  }) => LotUpdateResult;
}

function statusText(status: ClientStatus): string {
  switch (status) {
    case ClientStatus.COMPLETED:
      return 'Completed';
    case ClientStatus.IN_PROGRESS:
      return 'In progress';
    case ClientStatus.NOT_STARTED:
      return 'Not started';
  }
}

export function UpdateLotsSheet({
  client,
  qualityLot,
  initialField = 'processed',
  initialProcessedDraft,
  onCancel,
  onConfirm,
}: UpdateLotsSheetProps) {
  const baseSent = qualityLot ? qualityLot.lotsSent : client.lotsSent;
  const baseProcessed = qualityLot ? qualityLot.lotsProcessed : client.lotsProcessed;
  const effectiveProcessedBaseline = initialProcessedDraft ?? baseProcessed;

  const [field, setField] = useState<'processed' | 'sent'>(initialField);
  const [qtyStr, setQtyStr] = useState<string>(() =>
    initialField === 'processed'
      ? String(effectiveProcessedBaseline)
      : String(baseSent),
  );
  const [note, setNote] = useState('');
  const [submitError, setSubmitError] = useState<string | null>(null);

  const trimmed = qtyStr.trim();
  const isValidIntStr = /^-?\d+$/.test(trimmed);
  const parsedVal = isValidIntStr ? Number(trimmed) : NaN;

  const validationError = (() => {
    if (!isValidIntStr || !Number.isInteger(parsedVal)) {
      return 'Enter a valid whole number.';
    }
    if (field === 'processed') {
      return validateLotsProcessed(parsedVal, baseSent)?.message ?? null;
    }
    return validateLotsSent(parsedVal, effectiveProcessedBaseline)?.message ?? null;
  })();

  const effectiveSent =
    field === 'sent'
      ? Number.isInteger(parsedVal)
        ? Math.max(0, parsedVal)
        : baseSent
      : baseSent;
  const effectiveProcessed =
    field === 'processed'
      ? Number.isInteger(parsedVal)
        ? Math.max(0, parsedVal)
        : effectiveProcessedBaseline
      : effectiveProcessedBaseline;

  const { pending: pendingAfter, status: nextStatus } = computeLotMetrics(
    effectiveSent,
    effectiveProcessed,
  );

  const canDecrement =
    field === 'processed'
      ? (Number.isInteger(parsedVal) ? parsedVal : effectiveProcessedBaseline) > 0
      : (Number.isInteger(parsedVal) ? parsedVal : baseSent) > effectiveProcessedBaseline;
  const canIncrement =
    field === 'processed'
      ? (Number.isInteger(parsedVal) ? parsedVal : effectiveProcessedBaseline) < baseSent
      : true;

  const switchField = (next: 'processed' | 'sent') => {
    setField(next);
    setSubmitError(null);
    setQtyStr(
      next === 'processed'
        ? String(effectiveProcessedBaseline)
        : String(baseSent),
    );
  };

  const adjust = (delta: number) => {
    setSubmitError(null);
    const current = Number.isInteger(parsedVal)
      ? parsedVal
      : field === 'processed'
        ? effectiveProcessedBaseline
        : baseSent;
    const next =
      field === 'processed'
        ? Math.max(0, Math.min(baseSent, current + delta))
        : Math.max(effectiveProcessedBaseline, current + delta);
    setQtyStr(String(next));
  };

  const handleConfirm = () => {
    if (validationError || !Number.isInteger(parsedVal)) return;
    const result = onConfirm({ field, newValue: parsedVal, note: note.trim() });
    if (!result.ok) {
      setSubmitError(result.message);
    }
  };

  const displayedError = submitError ?? validationError;

  return (
    <div className="absolute inset-0 z-40 flex items-end justify-center">
      {/* Backdrop Scrim */}
      <div
        className="absolute inset-0 bg-black/55 backdrop-blur-[2px]"
        onClick={onCancel}
        aria-hidden="true"
      />

      {/* Material 3 Modal Bottom Sheet */}
      <section
        role="dialog"
        aria-modal="true"
        aria-labelledby="update-lots-title"
        className="relative z-10 w-full rounded-t-[24px] bg-light-surface-container-lowest dark:bg-dark-surface-container-low border-t border-light-outline-variant dark:border-dark-outline-variant px-5 pt-3 pb-6 shadow-2xl flex flex-col gap-3.5"
      >
        {/* Drag Handle */}
        <div
          className="w-10 h-1 rounded-full bg-light-outline-variant dark:bg-dark-outline-variant mx-auto"
          aria-hidden="true"
        />

        <div className="flex items-center justify-between gap-2">
          <div className="flex flex-col min-w-0">
            <h2
              id="update-lots-title"
              className="text-lg font-bold text-light-on-surface dark:text-dark-on-surface truncate"
            >
              {qualityLot ? `Update ${qualityLot.qualityName}` : 'Update Lots'}
            </h2>
            <span className="text-xs font-medium text-light-on-surface-variant dark:text-dark-on-surface-variant truncate">
              {client.firmName}
            </span>
          </div>
          <span className="text-xs font-semibold font-mono tabular-nums text-light-primary dark:text-dark-primary shrink-0">
            {effectiveProcessedBaseline}/{baseSent}
          </span>
        </div>

        {/* Segmented Control */}
        <div className="grid grid-cols-2 gap-1 p-1 rounded-full bg-light-surface-container-high dark:bg-dark-surface-container-high">
          <button
            type="button"
            onClick={() => switchField('processed')}
            className={`min-h-[40px] rounded-full text-xs font-semibold transition-colors duration-150 ${
              field === 'processed'
                ? 'bg-light-primary dark:bg-dark-primary text-light-on-primary dark:text-dark-on-primary shadow-sm'
                : 'text-light-on-surface-variant dark:text-dark-on-surface-variant hover:text-light-on-surface dark:hover:text-dark-on-surface'
            }`}
          >
            Lots processed
          </button>
          <button
            type="button"
            onClick={() => switchField('sent')}
            className={`min-h-[40px] rounded-full text-xs font-semibold transition-colors duration-150 ${
              field === 'sent'
                ? 'bg-light-primary dark:bg-dark-primary text-light-on-primary dark:text-dark-on-primary shadow-sm'
                : 'text-light-on-surface-variant dark:text-dark-on-surface-variant hover:text-light-on-surface dark:hover:text-dark-on-surface'
            }`}
          >
            Lots sent
          </button>
        </div>

        {/* Stepper & Numeric Input */}
        <div className="flex items-center gap-2">
          <button
            type="button"
            disabled={!canDecrement}
            onClick={() => adjust(-5)}
            aria-label="Decrease by 5"
            className="w-11 h-13 rounded-xl bg-light-surface-container-high dark:bg-dark-surface-container-high text-light-on-surface dark:text-dark-on-surface font-mono text-xs font-bold inline-flex items-center justify-center active:scale-95 disabled:opacity-35 disabled:pointer-events-none transition-transform"
          >
            -5
          </button>
          <button
            type="button"
            disabled={!canDecrement}
            onClick={() => adjust(-1)}
            aria-label="Decrease by 1"
            className="w-10 h-13 rounded-xl bg-light-surface-container-high dark:bg-dark-surface-container-high text-light-on-surface dark:text-dark-on-surface inline-flex items-center justify-center active:scale-95 disabled:opacity-35 disabled:pointer-events-none transition-transform"
          >
            <Minus className="w-4 h-4" aria-hidden="true" />
          </button>

          <input
            type="number"
            inputMode="numeric"
            value={qtyStr}
            onChange={(e) => {
              setSubmitError(null);
              setQtyStr(e.target.value);
            }}
            aria-label={field === 'processed' ? 'Lots processed count' : 'Lots sent count'}
            className={`min-h-[52px] flex-1 min-w-0 text-center rounded-xl bg-light-surface-container-low dark:bg-dark-surface-container text-xl font-bold font-mono tabular-nums text-light-on-surface dark:text-dark-on-surface focus:outline-none focus:ring-2 ${
              displayedError
                ? 'border-2 border-light-error dark:border-dark-error focus:ring-light-error-container'
                : 'border border-light-outline dark:border-dark-outline focus:border-light-primary dark:focus:border-dark-primary focus:ring-light-primary-container dark:focus:ring-dark-primary-container'
            }`}
          />

          <button
            type="button"
            disabled={!canIncrement}
            onClick={() => adjust(1)}
            aria-label="Increase by 1"
            className="w-10 h-13 rounded-xl bg-light-primary-container dark:bg-dark-primary-container text-light-on-primary-container dark:text-dark-on-primary-container inline-flex items-center justify-center active:scale-95 disabled:opacity-35 disabled:pointer-events-none transition-transform"
          >
            <Plus className="w-4 h-4" aria-hidden="true" />
          </button>
          <button
            type="button"
            disabled={!canIncrement}
            onClick={() => adjust(5)}
            aria-label="Increase by 5"
            className="w-11 h-13 rounded-xl bg-light-primary-container dark:bg-dark-primary-container text-light-on-primary-container dark:text-dark-on-primary-container font-mono text-xs font-bold inline-flex items-center justify-center active:scale-95 disabled:opacity-35 disabled:pointer-events-none transition-transform"
          >
            +5
          </button>
        </div>

        {/* Live Preview */}
        <div className="rounded-xl bg-light-surface-container-low dark:bg-dark-surface-container px-3.5 py-2.5 text-xs font-semibold text-light-on-surface dark:text-dark-on-surface font-mono tabular-nums">
          Pending after change: {pendingAfter} · Status: {statusText(nextStatus)}
        </div>

        {/* Inline Rule Violation Error */}
        {displayedError && (
          <div
            role="alert"
            className="rounded-xl bg-light-error-container dark:bg-dark-error-container text-light-on-error-container dark:text-dark-on-error-container px-3.5 py-2.5 flex items-center gap-2 text-xs font-semibold"
          >
            <AlertCircle className="w-4 h-4 shrink-0" aria-hidden="true" />
            <span>{displayedError}</span>
          </div>
        )}

        {/* Optional Note */}
        <label className="flex flex-col gap-1">
          <span className="text-xs font-semibold text-light-on-surface dark:text-dark-on-surface">
            Note (optional)
          </span>
          <input
            type="text"
            value={note}
            onChange={(e) => setNote(e.target.value)}
            placeholder="e.g. Batch 4 checked and packed"
            className="min-h-[44px] w-full rounded-xl bg-light-surface-container-lowest dark:bg-dark-surface-container border border-light-outline dark:border-dark-outline px-3.5 py-2 text-sm text-light-on-surface dark:text-dark-on-surface focus:border-light-primary dark:focus:border-dark-primary focus:ring-2 focus:ring-light-primary-container dark:focus:ring-dark-primary-container focus:outline-none"
          />
        </label>

        {/* Actions */}
        <div className="grid grid-cols-2 gap-3 pt-1">
          <button
            type="button"
            onClick={onCancel}
            className="min-h-[44px] px-4 py-2.5 rounded-full bg-light-surface-container-lowest dark:bg-dark-surface-container-high border border-light-outline-variant dark:border-dark-outline-variant text-light-primary dark:text-dark-primary text-sm font-semibold hover:bg-light-surface-container-low dark:hover:bg-dark-surface-container transition-colors"
          >
            Cancel
          </button>
          <button
            type="button"
            disabled={Boolean(validationError)}
            onClick={handleConfirm}
            className="min-h-[44px] px-4 py-2.5 rounded-full bg-light-primary dark:bg-dark-primary text-light-on-primary dark:text-dark-on-primary text-sm font-semibold hover:opacity-95 disabled:opacity-40 disabled:pointer-events-none transition-opacity"
          >
            Confirm
          </button>
        </div>
      </section>
    </div>
  );
}
