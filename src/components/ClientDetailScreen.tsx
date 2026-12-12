import { useCallback, useEffect, useRef, useState } from 'react';
import {
  AlertCircle,
  ArrowLeft,
  Check,
  FileEdit,
  Minus,
  Moon,
  Pencil,
  Plus,
  Sun,
  Trash2,
  X,
} from 'lucide-react';
import { ClientMutationResult } from '../domain/clientUseCases';
import {
  DebouncedDeltaAccumulator,
  LotUpdateResult,
  computeLotMetrics,
  validateLotsProcessed,
} from '../domain/lotRules';
import { AuditLog, Client } from '../types/models';
import {
  formatAuditSummary,
  formatCompactDateTime,
  formatShortDate,
} from '../utils/format';
import { DeleteClientDialog } from './DeleteClientDialog';
import { ClientStatusBadge, getStatusStrokeClass } from './StatusIndicator';
import { UpdateLotsSheet } from './UpdateLotsSheet';

interface ClientDetailScreenProps {
  client: Client;
  auditLogs: AuditLog[];
  isAdmin: boolean;
  isDark: boolean;
  onToggleTheme: () => void;
  onBack: () => void;
  onEdit: () => void;
  onDelete: () => ClientMutationResult<void>;
  onSetLotsProcessed: (newValue: number, note?: string | null) => LotUpdateResult;
  onAdjustLotsProcessed: (delta: number, note?: string | null) => LotUpdateResult;
  onSetLotsSent: (newValue: number, note?: string | null) => LotUpdateResult;
}

const CIRCLE_RADIUS = 50;
const CIRCLE_CIRCUMFERENCE = 2 * Math.PI * CIRCLE_RADIUS;
const DEBOUNCE_WINDOW_MS = 1500;

export function ClientDetailScreen({
  client,
  auditLogs,
  isAdmin,
  isDark,
  onToggleTheme,
  onBack,
  onEdit,
  onDelete,
  onSetLotsProcessed,
  onAdjustLotsProcessed,
  onSetLotsSent,
}: ClientDetailScreenProps) {
  const [deleteOpen, setDeleteOpen] = useState(false);
  const [sheetOpen, setSheetOpen] = useState(false);
  const [sheetInitialField, setSheetInitialField] = useState<'processed' | 'sent'>('processed');
  const [actionError, setActionError] = useState<string | null>(null);

  // Optimistic pending delta for 1.5s debounced rapid +/- taps
  const [pendingDelta, setPendingDelta] = useState(0);
  const pendingDeltaRef = useRef(0);
  const clientRef = useRef(client);
  clientRef.current = client;

  const adjustHandlerRef = useRef(onAdjustLotsProcessed);
  adjustHandlerRef.current = onAdjustLotsProcessed;

  // Tap-to-type exact processed value state
  const [isEditingInline, setIsEditingInline] = useState(false);
  const [inlineInput, setInlineInput] = useState('');
  const [inlineError, setInlineError] = useState<string | null>(null);

  // Long-press repeat refs
  const holdDelayRef = useRef<ReturnType<typeof setTimeout> | null>(null);
  const holdIntervalRef = useRef<ReturnType<typeof setInterval> | null>(null);

  const stopHoldRepeat = useCallback(() => {
    if (holdDelayRef.current !== null) {
      clearTimeout(holdDelayRef.current);
      holdDelayRef.current = null;
    }
    if (holdIntervalRef.current !== null) {
      clearInterval(holdIntervalRef.current);
      holdIntervalRef.current = null;
    }
  }, []);

  const accumulatorRef = useRef<DebouncedDeltaAccumulator | null>(null);
  if (accumulatorRef.current === null) {
    accumulatorRef.current = new DebouncedDeltaAccumulator(
      DEBOUNCE_WINDOW_MS,
      (delta) => {
        pendingDeltaRef.current = 0;
        setPendingDelta(0);
        const result = adjustHandlerRef.current(delta, null);
        if (!result.ok) {
          setActionError(result.message);
        } else {
          setActionError(null);
        }
      },
    );
  }

  // Flush any pending rapid taps if user navigates away or client switches
  useEffect(() => {
    return () => {
      stopHoldRepeat();
      accumulatorRef.current?.flush();
    };
  }, [client.id, stopHoldRepeat]);

  const displayedProcessed = Math.max(
    0,
    Math.min(client.lotsSent, client.lotsProcessed + pendingDelta),
  );
  const { pending, percent, status } = computeLotMetrics(
    client.lotsSent,
    displayedProcessed,
  );
  const strokeDashoffset = CIRCLE_CIRCUMFERENCE * (1 - percent / 100);

  const stepProcessed = useCallback(
    (delta: number) => {
      if (!isAdmin) {
        setActionError('Admin login is required to update lots.');
        return;
      }
      const liveClient = clientRef.current;
      const current = Math.max(
        0,
        Math.min(liveClient.lotsSent, liveClient.lotsProcessed + pendingDeltaRef.current),
      );
      const next = current + delta;
      if (validateLotsProcessed(next, liveClient.lotsSent) !== null) {
        stopHoldRepeat();
        return;
      }
      setActionError(null);
      setIsEditingInline(false);
      setInlineError(null);

      pendingDeltaRef.current = next - liveClient.lotsProcessed;
      setPendingDelta(pendingDeltaRef.current);
      accumulatorRef.current?.add(delta);
    },
    [isAdmin, stopHoldRepeat],
  );

  const startHoldRepeat = useCallback(
    (delta: number) => {
      stopHoldRepeat();
      stepProcessed(delta);
      holdDelayRef.current = setTimeout(() => {
        holdIntervalRef.current = setInterval(() => {
          stepProcessed(delta);
        }, 120);
      }, 400);
    },
    [stepProcessed, stopHoldRepeat],
  );

  const handleStartInlineEdit = () => {
    if (!isAdmin) return;
    accumulatorRef.current?.pauseTimer();
    setInlineInput(String(displayedProcessed));
    setInlineError(null);
    setIsEditingInline(true);
  };

  const handleInlineInputChange = (raw: string) => {
    setInlineInput(raw);
    const trimmed = raw.trim();
    if (!/^-?\d+$/.test(trimmed)) {
      setInlineError('Enter a valid whole number.');
      return;
    }
    const err = validateLotsProcessed(Number(trimmed), client.lotsSent);
    setInlineError(err?.message ?? null);
  };

  const handleCommitInlineEdit = () => {
    if (!isAdmin) return;
    const trimmed = inlineInput.trim();
    if (!/^-?\d+$/.test(trimmed)) {
      setInlineError('Enter a valid whole number.');
      return;
    }
    const parsed = Number(trimmed);
    const err = validateLotsProcessed(parsed, client.lotsSent);
    if (err) {
      setInlineError(err.message);
      return;
    }

    accumulatorRef.current?.clearWithoutCommit();
    pendingDeltaRef.current = 0;
    setPendingDelta(0);
    setIsEditingInline(false);
    setInlineError(null);

    const result = onSetLotsProcessed(parsed, null);
    if (!result.ok) {
      setActionError(result.message);
    } else {
      setActionError(null);
    }
  };

  const handleCancelInlineEdit = () => {
    setIsEditingInline(false);
    setInlineError(null);
    if (pendingDeltaRef.current !== 0) {
      accumulatorRef.current?.flush();
    }
  };

  const handleOpenSheet = (initialField: 'processed' | 'sent' = 'processed') => {
    if (!isAdmin) return;
    accumulatorRef.current?.pauseTimer();
    setIsEditingInline(false);
    setInlineError(null);
    setSheetInitialField(initialField);
    setSheetOpen(true);
  };

  const handleCancelSheet = () => {
    setSheetOpen(false);
    if (pendingDeltaRef.current !== 0) {
      accumulatorRef.current?.flush();
    }
  };

  const handleConfirmSheet = (payload: {
    field: 'processed' | 'sent';
    newValue: number;
    note: string;
  }): LotUpdateResult => {
    const queuedDelta = pendingDeltaRef.current;
    accumulatorRef.current?.clearWithoutCommit();
    pendingDeltaRef.current = 0;
    setPendingDelta(0);

    // If changing lotsSent while rapid processed taps were queued, commit those first
    if (payload.field === 'sent' && queuedDelta !== 0) {
      onAdjustLotsProcessed(queuedDelta, null);
    }

    const result =
      payload.field === 'processed'
        ? onSetLotsProcessed(payload.newValue, payload.note || null)
        : onSetLotsSent(payload.newValue, payload.note || null);

    if (result.ok) {
      setSheetOpen(false);
      setActionError(null);
    }
    return result;
  };

  const handleConfirmDelete = () => {
    accumulatorRef.current?.clearWithoutCommit();
    pendingDeltaRef.current = 0;
    setPendingDelta(0);
    setDeleteOpen(false);
    const result = onDelete();
    if (!result.ok) {
      setActionError(
        result.reason === 'VALIDATION'
          ? 'Unable to delete client.'
          : result.message,
      );
    }
  };

  const handleNavigateBack = () => {
    accumulatorRef.current?.flush();
    onBack();
  };

  const handleNavigateEdit = () => {
    accumulatorRef.current?.flush();
    onEdit();
  };

  const canDecrement = displayedProcessed > 0;
  const canIncrement = displayedProcessed < client.lotsSent;

  return (
    <div className="relative h-full flex flex-col bg-light-surface dark:bg-dark-surface">
      {/* Android Top App Bar */}
      <header className="shrink-0 z-20 bg-light-primary dark:bg-dark-primary-container text-light-on-primary dark:text-dark-on-primary-container px-1.5 h-14 flex items-center justify-between gap-1 shadow-sm">
        <div className="flex items-center gap-1 min-w-0">
          <button
            type="button"
            onClick={handleNavigateBack}
            aria-label="Back to client list"
            className="w-11 h-11 rounded-full inline-flex items-center justify-center hover:bg-white/15 transition-colors shrink-0"
          >
            <ArrowLeft className="w-5 h-5" aria-hidden="true" />
          </button>
          <h1 className="text-[17px] font-bold tracking-tight truncate">Client Detail</h1>
          {isAdmin && (
            <span className="ml-1 px-2 py-0.5 rounded-full bg-light-warning-container text-light-on-warning-container text-[11px] font-semibold shrink-0">
              Admin
            </span>
          )}
        </div>

        <div className="flex items-center gap-0.5 shrink-0 pr-1">
          <button
            type="button"
            onClick={onToggleTheme}
            aria-label={isDark ? 'Switch to light theme' : 'Switch to dark theme'}
            className="w-10 h-10 rounded-full inline-flex items-center justify-center hover:bg-white/15 transition-colors"
          >
            {isDark ? <Sun className="w-[18px] h-[18px]" aria-hidden="true" /> : <Moon className="w-[18px] h-[18px]" aria-hidden="true" />}
          </button>

          {isAdmin && (
            <>
              <button
                type="button"
                onClick={handleNavigateEdit}
                aria-label="Edit client"
                className="w-10 h-10 rounded-full inline-flex items-center justify-center hover:bg-white/15 transition-colors"
              >
                <Pencil className="w-[18px] h-[18px]" aria-hidden="true" />
              </button>
              <button
                type="button"
                onClick={() => setDeleteOpen(true)}
                aria-label="Delete client"
                className="w-10 h-10 rounded-full inline-flex items-center justify-center hover:bg-light-error/30 transition-colors"
              >
                <Trash2 className="w-[18px] h-[18px]" aria-hidden="true" />
              </button>
            </>
          )}
        </div>
      </header>

      <main className="flex-1 overflow-y-auto px-4 py-4 flex flex-col gap-4">
        {actionError && (
          <div
            role="alert"
            className="rounded-xl bg-light-error-container dark:bg-dark-error-container text-light-on-error-container dark:text-dark-on-error-container px-3.5 py-2.5 text-xs font-semibold flex items-center gap-2"
          >
            <AlertCircle className="w-4 h-4 shrink-0" aria-hidden="true" />
            <span>{actionError}</span>
          </div>
        )}

        {/* Client Header Card */}
        <section className="rounded-xl bg-light-surface-container-lowest dark:bg-dark-surface-container-low border border-light-outline-variant dark:border-dark-outline-variant p-4 flex flex-col gap-2">
          <div className="flex items-start justify-between gap-2">
            <div className="flex flex-col gap-0.5 min-w-0">
              <h2 className="text-xl font-bold text-light-on-surface dark:text-dark-on-surface">
                {client.firmName}
              </h2>
              <p className="text-sm text-light-on-surface-variant dark:text-dark-on-surface-variant">
                {client.personName} · Created{' '}
                <span className="tabular-nums">{formatShortDate(client.createdAt)}</span>
              </p>
            </div>
            <ClientStatusBadge status={status} />
          </div>
        </section>

        {/* Circular Progress Ring + 3 Stat Blocks (All Users) */}
        <section className="rounded-xl bg-light-surface-container-lowest dark:bg-dark-surface-container-low border border-light-outline-variant dark:border-dark-outline-variant p-5 flex flex-col items-center gap-4">
          <div className="relative w-36 h-36 flex items-center justify-center">
            <svg className="w-full h-full -rotate-90" viewBox="0 0 120 120" aria-hidden="true">
              <circle
                cx="60"
                cy="60"
                r={CIRCLE_RADIUS}
                fill="none"
                stroke="currentColor"
                strokeWidth="10"
                className="text-light-surface-container-high dark:text-dark-surface-container-highest"
              />
              <circle
                cx="60"
                cy="60"
                r={CIRCLE_RADIUS}
                fill="none"
                stroke="currentColor"
                strokeWidth="10"
                strokeLinecap="round"
                strokeDasharray={CIRCLE_CIRCUMFERENCE}
                strokeDashoffset={strokeDashoffset}
                className={`transition-all duration-200 ${getStatusStrokeClass(status)}`}
              />
            </svg>
            <div className="absolute inset-0 flex flex-col items-center justify-center text-center px-2">
              <span className="text-xl font-bold font-mono tabular-nums text-light-on-surface dark:text-dark-on-surface">
                {displayedProcessed} / {client.lotsSent}
              </span>
              <span className="text-xs font-semibold text-light-on-surface-variant dark:text-dark-on-surface-variant tabular-nums">
                {percent}% processed
              </span>
            </div>
          </div>

          <div className="grid grid-cols-3 gap-2 w-full pt-3.5 border-t border-light-outline-variant dark:border-dark-outline-variant">
            {isAdmin ? (
              <button
                type="button"
                onClick={() => handleOpenSheet('sent')}
                aria-label={`Lots sent: ${client.lotsSent}. Tap to update lots sent`}
                className="flex flex-col items-center gap-0.5 p-2.5 rounded-xl bg-light-surface-container-low dark:bg-dark-surface-container hover:ring-2 hover:ring-light-primary/40 dark:hover:ring-dark-primary/40 transition-all"
              >
                <span className="text-[11px] font-semibold text-light-on-surface-variant dark:text-dark-on-surface-variant">
                  Sent
                </span>
                <span className="text-lg font-bold font-mono tabular-nums text-light-primary dark:text-dark-primary">
                  {client.lotsSent}
                </span>
              </button>
            ) : (
              <div className="flex flex-col items-center gap-0.5 p-2.5 rounded-xl bg-light-surface-container-low dark:bg-dark-surface-container">
                <span className="text-[11px] font-semibold text-light-on-surface-variant dark:text-dark-on-surface-variant">
                  Sent
                </span>
                <span className="text-lg font-bold font-mono tabular-nums text-light-primary dark:text-dark-primary">
                  {client.lotsSent}
                </span>
              </div>
            )}
            <div className="flex flex-col items-center gap-0.5 p-2.5 rounded-xl bg-light-surface-container-low dark:bg-dark-surface-container">
              <span className="text-[11px] font-semibold text-light-on-surface-variant dark:text-dark-on-surface-variant">
                Processed
              </span>
              <span className="text-lg font-bold font-mono tabular-nums text-light-success dark:text-dark-success">
                {displayedProcessed}
              </span>
            </div>
            <div className="flex flex-col items-center gap-0.5 p-2.5 rounded-xl bg-light-surface-container-low dark:bg-dark-surface-container">
              <span className="text-[11px] font-semibold text-light-on-surface-variant dark:text-dark-on-surface-variant">
                Pending
              </span>
              <span className="text-lg font-bold font-mono tabular-nums text-light-warning dark:text-dark-warning">
                {pending}
              </span>
            </div>
          </div>
        </section>

        {/* Admin-Only Dynamic Lots Processed Stepper + Update Lots CTA */}
        {isAdmin && (
          <section className="rounded-xl bg-light-surface-container-lowest dark:bg-dark-surface-container-low border border-light-outline-variant dark:border-dark-outline-variant p-4 flex flex-col gap-3">
            <div className="flex items-center justify-between">
              <h3 className="text-sm font-semibold text-light-on-surface dark:text-dark-on-surface">
                Lots processed
              </h3>
              <span className="text-xs font-semibold text-light-on-surface-variant dark:text-dark-on-surface-variant font-mono tabular-nums">
                Max {client.lotsSent}
              </span>
            </div>

            {isEditingInline ? (
              <div className="flex flex-col gap-2">
                <div className="flex items-center gap-2">
                  <input
                    type="number"
                    inputMode="numeric"
                    autoFocus
                    value={inlineInput}
                    onChange={(e) => handleInlineInputChange(e.target.value)}
                    onKeyDown={(e) => {
                      if (e.key === 'Enter') handleCommitInlineEdit();
                      if (e.key === 'Escape') handleCancelInlineEdit();
                    }}
                    aria-label="Exact lots processed"
                    className={`min-h-[52px] flex-1 min-w-0 text-center rounded-xl bg-light-surface-container-low dark:bg-dark-surface-container text-2xl font-bold font-mono tabular-nums text-light-on-surface dark:text-dark-on-surface focus:outline-none focus:ring-2 ${
                      inlineError
                        ? 'border-2 border-light-error dark:border-dark-error focus:ring-light-error-container'
                        : 'border border-light-primary dark:border-dark-primary focus:ring-light-primary-container dark:focus:ring-dark-primary-container'
                    }`}
                  />
                  <button
                    type="button"
                    disabled={Boolean(inlineError)}
                    onClick={handleCommitInlineEdit}
                    aria-label="Apply processed count"
                    className="w-12 h-13 rounded-xl bg-light-primary dark:bg-dark-primary text-light-on-primary dark:text-dark-on-primary inline-flex items-center justify-center disabled:opacity-40"
                  >
                    <Check className="w-5 h-5" aria-hidden="true" />
                  </button>
                  <button
                    type="button"
                    onClick={handleCancelInlineEdit}
                    aria-label="Cancel edit"
                    className="w-12 h-13 rounded-xl bg-light-surface-container-high dark:bg-dark-surface-container-high text-light-on-surface dark:text-dark-on-surface inline-flex items-center justify-center"
                  >
                    <X className="w-5 h-5" aria-hidden="true" />
                  </button>
                </div>
                {inlineError && (
                  <span
                    role="alert"
                    className="text-xs font-medium text-light-error dark:text-dark-error flex items-center gap-1.5"
                  >
                    <AlertCircle className="w-3.5 h-3.5 shrink-0" aria-hidden="true" />
                    <span>{inlineError}</span>
                  </span>
                )}
              </div>
            ) : (
              <div className="flex items-center justify-between gap-3">
                <button
                  type="button"
                  disabled={!canDecrement}
                  onPointerDown={(e) => {
                    e.preventDefault();
                    startHoldRepeat(-1);
                  }}
                  onPointerUp={stopHoldRepeat}
                  onPointerLeave={stopHoldRepeat}
                  onPointerCancel={stopHoldRepeat}
                  onKeyDown={(e) => {
                    if (e.key === 'Enter' || e.key === ' ') {
                      e.preventDefault();
                      stepProcessed(-1);
                    }
                  }}
                  aria-label="Decrease lots processed by 1"
                  className="w-14 h-14 rounded-xl bg-light-surface-container-high dark:bg-dark-surface-container-high text-light-on-surface dark:text-dark-on-surface inline-flex items-center justify-center active:scale-95 disabled:opacity-35 disabled:pointer-events-none select-none touch-none transition-transform"
                >
                  <Minus className="w-6 h-6" aria-hidden="true" />
                </button>

                <button
                  type="button"
                  onClick={handleStartInlineEdit}
                  aria-label={`Lots processed: ${displayedProcessed}. Tap to type exact value`}
                  className="min-h-[56px] flex-1 rounded-xl bg-light-surface-container-low dark:bg-dark-surface-container border border-light-outline dark:border-dark-outline text-2xl font-bold font-mono tabular-nums text-light-on-surface dark:text-dark-on-surface hover:border-light-primary dark:hover:border-dark-primary transition-colors"
                >
                  {displayedProcessed}
                </button>

                <button
                  type="button"
                  disabled={!canIncrement}
                  onPointerDown={(e) => {
                    e.preventDefault();
                    startHoldRepeat(1);
                  }}
                  onPointerUp={stopHoldRepeat}
                  onPointerLeave={stopHoldRepeat}
                  onPointerCancel={stopHoldRepeat}
                  onKeyDown={(e) => {
                    if (e.key === 'Enter' || e.key === ' ') {
                      e.preventDefault();
                      stepProcessed(1);
                    }
                  }}
                  aria-label="Increase lots processed by 1"
                  className="w-14 h-14 rounded-xl bg-light-primary-container dark:bg-dark-primary-container text-light-on-primary-container dark:text-dark-on-primary-container inline-flex items-center justify-center active:scale-95 disabled:opacity-35 disabled:pointer-events-none select-none touch-none transition-transform"
                >
                  <Plus className="w-6 h-6" aria-hidden="true" />
                </button>
              </div>
            )}

            <button
              type="button"
              onClick={() => handleOpenSheet('processed')}
              className="min-h-[46px] w-full px-5 py-2.5 rounded-full bg-light-primary dark:bg-dark-primary text-light-on-primary dark:text-dark-on-primary text-sm font-semibold inline-flex items-center justify-center gap-2 hover:opacity-95 active:scale-[0.99] transition-all"
            >
              <FileEdit className="w-4 h-4" aria-hidden="true" />
              <span>Update lots</span>
            </button>
          </section>
        )}

        {/* Recent Lot Changes (Last 10 Entries) */}
        <section className="flex flex-col gap-2 pb-4">
          <h3 className="text-sm font-semibold text-light-on-surface dark:text-dark-on-surface">
            Recent lot changes
          </h3>

          {auditLogs.length === 0 ? (
            <div className="rounded-xl bg-light-surface-container-lowest dark:bg-dark-surface-container-low border border-light-outline-variant dark:border-dark-outline-variant p-4 text-xs text-light-on-surface-variant dark:text-dark-on-surface-variant">
              No changes logged for this client yet.
            </div>
          ) : (
            <div className="rounded-xl bg-light-surface-container-lowest dark:bg-dark-surface-container-low border border-light-outline-variant dark:border-dark-outline-variant divide-y divide-light-outline-variant dark:divide-dark-outline-variant">
              {auditLogs.slice(0, 10).map((log) => (
                <div key={log.id} className="p-3.5 flex flex-col gap-0.5">
                  <p className="text-sm font-semibold text-light-on-surface dark:text-dark-on-surface font-mono tabular-nums">
                    {formatAuditSummary(log)}
                  </p>
                  <p className="text-xs text-light-on-surface-variant dark:text-dark-on-surface-variant tabular-nums">
                    {log.note ? `${log.note} · ` : ''}
                    {formatCompactDateTime(log.timestamp)}
                  </p>
                </div>
              ))}
            </div>
          )}
        </section>
      </main>

      {isAdmin && sheetOpen && (
        <UpdateLotsSheet
          client={client}
          initialField={sheetInitialField}
          initialProcessedDraft={displayedProcessed}
          onCancel={handleCancelSheet}
          onConfirm={handleConfirmSheet}
        />
      )}

      {deleteOpen && (
        <DeleteClientDialog
          client={client}
          onCancel={() => setDeleteOpen(false)}
          onConfirm={handleConfirmDelete}
        />
      )}
    </div>
  );
}
