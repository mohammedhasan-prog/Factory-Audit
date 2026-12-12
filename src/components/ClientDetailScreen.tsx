import { FormEvent, useCallback, useEffect, useMemo, useRef, useState } from 'react';
import {
  AlertCircle,
  ArrowDownLeft,
  ArrowLeft,
  ArrowUpRight,
  BookOpen,
  Check,
  FileDown,
  FileEdit,
  Layers,
  Minus,
  Moon,
  Pencil,
  Plus,
  Sun,
  Trash2,
  Truck,
  X,
} from 'lucide-react';
import { ClientMutationResult, PdfExportResult } from '../domain/clientUseCases';
import {
  DebouncedDeltaAccumulator,
  LotUpdateResult,
  computeLotMetrics,
  validateLotsProcessed,
} from '../domain/lotRules';
import { AuditLog, Client, LedgerEntryType, QualityLot } from '../types/models';
import { downloadPdfFile } from '../utils/clientConfirmationPdf';
import {
  formatAuditSummary,
  formatCompactDateTime,
  formatNumber,
  formatShortDate,
  fromDateInputValue,
  toDateInputValue,
} from '../utils/format';
import { DeleteClientDialog } from './DeleteClientDialog';
import {
  ClientStatusBadge,
  getStatusBarClass,
  getStatusStrokeClass,
} from './StatusIndicator';
import { UpdateLotsSheet } from './UpdateLotsSheet';

function formatRegisterDate(epochMillis: number): string {
  const d = new Date(epochMillis);
  const day = d.getDate();
  const month = d.getMonth() + 1;
  const year = String(d.getFullYear()).slice(-2);
  return `${day}.${month}.${year}`;
}

interface ClientDetailScreenProps {
  client: Client;
  auditLogs: AuditLog[];
  isAdmin: boolean;
  isDark: boolean;
  onToggleTheme: () => void;
  onBack: () => void;
  onEdit: () => void;
  onDelete: () => ClientMutationResult<void>;
  onSetQualityLotsProcessed: (
    qualityLotId: string,
    newValue: number,
    note?: string | null,
  ) => LotUpdateResult;
  onAdjustQualityLotsProcessed: (
    qualityLotId: string,
    delta: number,
    note?: string | null,
  ) => LotUpdateResult;
  onSetQualityLotsSent: (
    qualityLotId: string,
    newValue: number,
    note?: string | null,
  ) => LotUpdateResult;
  onAddQualityLot: (
    qualityName: string,
    lotsSent: number,
    note?: string | null,
  ) => LotUpdateResult;
  onRecordInwardEntry: (params: {
    entryDate: number;
    lrNumber: string;
    marka: string;
    than: number;
    note?: string | null;
  }) => LotUpdateResult;
  onRecordOutwardEntry: (params: {
    entryDate: number;
    challanNumber: string;
    marka: string;
    than: number;
    note?: string | null;
  }) => LotUpdateResult;
  onExportConfirmationPdf: () => PdfExportResult;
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
  onSetQualityLotsProcessed,
  onAdjustQualityLotsProcessed,
  onSetQualityLotsSent,
  onAddQualityLot,
  onRecordInwardEntry,
  onRecordOutwardEntry,
  onExportConfirmationPdf,
}: ClientDetailScreenProps) {
  const [deleteOpen, setDeleteOpen] = useState(false);
  const [sheetQualityId, setSheetQualityId] = useState<string | null>(null);
  const [sheetInitialField, setSheetInitialField] = useState<'processed' | 'sent'>('processed');
  const [addQualityOpen, setAddQualityOpen] = useState(false);
  const [newQualityName, setNewQualityName] = useState('');
  const [newQualityLots, setNewQualityLots] = useState('');
  const [newQualityNote, setNewQualityNote] = useState('');
  const [addQualityError, setAddQualityError] = useState<string | null>(null);

  // Party Register state
  const [selectedMarkaFilter, setSelectedMarkaFilter] = useState<string | null>(null);

  // Inward (LR) modal state
  const [inwardOpen, setInwardOpen] = useState(false);
  const [inwardDateStr, setInwardDateStr] = useState(() => toDateInputValue(Date.now()));
  const [inwardLr, setInwardLr] = useState('');
  const [inwardBales, setInwardBales] = useState('');
  const [inwardThanPerBale, setInwardThanPerBale] = useState('');
  const [inwardMarka, setInwardMarka] = useState('');
  const [inwardThan, setInwardThan] = useState('');
  const [inwardNote, setInwardNote] = useState('');
  const [inwardError, setInwardError] = useState<string | null>(null);

  // Outward (Challan) modal state
  const [outwardOpen, setOutwardOpen] = useState(false);
  const [outwardDateStr, setOutwardDateStr] = useState(() => toDateInputValue(Date.now()));
  const [outwardChallan, setOutwardChallan] = useState('');
  const [outwardMarka, setOutwardMarka] = useState('');
  const [outwardThan, setOutwardThan] = useState('');
  const [outwardNote, setOutwardNote] = useState('');
  const [outwardError, setOutwardError] = useState<string | null>(null);

  const [actionError, setActionError] = useState<string | null>(null);
  const [feedback, setFeedback] = useState<string | null>(null);

  // Per-quality optimistic pending deltas for 1.5s debounced rapid +/- taps
  const [pendingDeltas, setPendingDeltas] = useState<Record<string, number>>({});
  const pendingDeltasRef = useRef<Record<string, number>>({});
  const accumulatorsRef = useRef<Map<string, DebouncedDeltaAccumulator>>(new Map());

  const clientRef = useRef(client);
  clientRef.current = client;

  const adjustHandlerRef = useRef(onAdjustQualityLotsProcessed);
  adjustHandlerRef.current = onAdjustQualityLotsProcessed;

  // Tap-to-type exact processed value state (scoped to one quality at a time)
  const [editingQualityId, setEditingQualityId] = useState<string | null>(null);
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

  const getAccumulator = useCallback((qualityLotId: string) => {
    let acc = accumulatorsRef.current.get(qualityLotId);
    if (!acc) {
      acc = new DebouncedDeltaAccumulator(DEBOUNCE_WINDOW_MS, (delta) => {
        delete pendingDeltasRef.current[qualityLotId];
        setPendingDeltas((prev) => {
          const next = { ...prev };
          delete next[qualityLotId];
          return next;
        });
        const result = adjustHandlerRef.current(qualityLotId, delta, null);
        if (!result.ok) {
          setActionError(result.message);
        } else {
          setActionError(null);
        }
      });
      accumulatorsRef.current.set(qualityLotId, acc);
    }
    return acc;
  }, []);

  const flushAllPending = useCallback(() => {
    accumulatorsRef.current.forEach((acc) => acc.flush());
  }, []);

  const clearAllWithoutCommit = useCallback(() => {
    accumulatorsRef.current.forEach((acc) => acc.clearWithoutCommit());
    pendingDeltasRef.current = {};
    setPendingDeltas({});
  }, []);

  useEffect(() => {
    return () => {
      stopHoldRepeat();
      flushAllPending();
    };
  }, [client.id, stopHoldRepeat, flushAllPending]);

  const qualityLots = client.qualityLots ?? [];
  const ledgerEntries = client.ledgerEntries ?? [];

  const allMarkas = useMemo(() => {
    const seen = new Map<string, string>();
    qualityLots.forEach((q) => {
      const k = q.qualityName.trim().toLowerCase();
      if (k && !seen.has(k)) seen.set(k, q.qualityName.trim());
    });
    ledgerEntries.forEach((e) => {
      const k = e.marka.trim().toLowerCase();
      if (k && !seen.has(k)) seen.set(k, e.marka.trim());
    });
    return Array.from(seen.values());
  }, [qualityLots, ledgerEntries]);

  const filteredLedger = useMemo(() => {
    if (!selectedMarkaFilter) return ledgerEntries;
    return ledgerEntries.filter(
      (e) => e.marka.trim().toLowerCase() === selectedMarkaFilter.trim().toLowerCase(),
    );
  }, [ledgerEntries, selectedMarkaFilter]);

  const inwardLedgerRows = useMemo(
    () =>
      filteredLedger
        .filter((e) => e.type === LedgerEntryType.INWARD)
        .sort((a, b) => a.date - b.date || a.createdAt - b.createdAt),
    [filteredLedger],
  );
  const outwardLedgerRows = useMemo(
    () =>
      filteredLedger
        .filter((e) => e.type === LedgerEntryType.OUTWARD)
        .sort((a, b) => a.date - b.date || a.createdAt - b.createdAt),
    [filteredLedger],
  );

  const registerTotalInward = inwardLedgerRows.reduce((sum, e) => sum + e.than, 0);
  const registerTotalOutward = outwardLedgerRows.reduce((sum, e) => sum + e.than, 0);
  const registerClosingBalance = Math.max(0, registerTotalInward - registerTotalOutward);
  const registerIsNil = registerTotalInward > 0 && registerClosingBalance === 0;

  const getDisplayedQualityProcessed = (q: QualityLot): number =>
    Math.max(0, Math.min(q.lotsSent, q.lotsProcessed + (pendingDeltas[q.id] ?? 0)));

  const totalPendingDelta = qualityLots.reduce((sum, q) => sum + (pendingDeltas[q.id] ?? 0), 0);
  const displayedTotalProcessed = Math.max(
    0,
    Math.min(client.lotsSent, client.lotsProcessed + totalPendingDelta),
  );
  const { pending, percent, status } = computeLotMetrics(
    client.lotsSent,
    displayedTotalProcessed,
  );
  const isOverallNil = client.lotsSent > 0 && pending === 0;
  const strokeDashoffset = CIRCLE_CIRCUMFERENCE * (1 - percent / 100);

  const stepQualityProcessed = useCallback(
    (qualityLotId: string, delta: number) => {
      if (!isAdmin) {
        setActionError('Admin login is required to update lots.');
        return;
      }
      const quality = clientRef.current.qualityLots.find((q) => q.id === qualityLotId);
      if (!quality) {
        stopHoldRepeat();
        return;
      }
      const current = Math.max(
        0,
        Math.min(
          quality.lotsSent,
          quality.lotsProcessed + (pendingDeltasRef.current[qualityLotId] ?? 0),
        ),
      );
      const next = current + delta;
      if (validateLotsProcessed(next, quality.lotsSent) !== null) {
        stopHoldRepeat();
        return;
      }

      setActionError(null);
      if (editingQualityId === qualityLotId) {
        setEditingQualityId(null);
        setInlineError(null);
      }

      const nextDelta = next - quality.lotsProcessed;
      if (nextDelta === 0) {
        delete pendingDeltasRef.current[qualityLotId];
      } else {
        pendingDeltasRef.current[qualityLotId] = nextDelta;
      }
      setPendingDeltas({ ...pendingDeltasRef.current });
      getAccumulator(qualityLotId).add(delta);
    },
    [editingQualityId, getAccumulator, isAdmin, stopHoldRepeat],
  );

  const startHoldRepeat = useCallback(
    (qualityLotId: string, delta: number) => {
      stopHoldRepeat();
      stepQualityProcessed(qualityLotId, delta);
      holdDelayRef.current = setTimeout(() => {
        holdIntervalRef.current = setInterval(() => {
          stepQualityProcessed(qualityLotId, delta);
        }, 120);
      }, 400);
    },
    [stepQualityProcessed, stopHoldRepeat],
  );

  const handleStartInlineEdit = (q: QualityLot) => {
    if (!isAdmin) return;
    getAccumulator(q.id).pauseTimer();
    setInlineInput(String(getDisplayedQualityProcessed(q)));
    setInlineError(null);
    setEditingQualityId(q.id);
  };

  const handleInlineInputChange = (q: QualityLot, raw: string) => {
    setInlineInput(raw);
    const trimmed = raw.trim();
    if (!/^-?\d+$/.test(trimmed)) {
      setInlineError('Enter a valid whole number.');
      return;
    }
    const err = validateLotsProcessed(Number(trimmed), q.lotsSent);
    setInlineError(err?.message ?? null);
  };

  const handleCommitInlineEdit = (q: QualityLot) => {
    if (!isAdmin) return;
    const trimmed = inlineInput.trim();
    if (!/^-?\d+$/.test(trimmed)) {
      setInlineError('Enter a valid whole number.');
      return;
    }
    const parsed = Number(trimmed);
    const err = validateLotsProcessed(parsed, q.lotsSent);
    if (err) {
      setInlineError(err.message);
      return;
    }

    getAccumulator(q.id).clearWithoutCommit();
    delete pendingDeltasRef.current[q.id];
    setPendingDeltas({ ...pendingDeltasRef.current });
    setEditingQualityId(null);
    setInlineError(null);

    const result = onSetQualityLotsProcessed(q.id, parsed, null);
    if (!result.ok) {
      setActionError(result.message);
    } else {
      setActionError(null);
    }
  };

  const handleCancelInlineEdit = (q: QualityLot) => {
    setEditingQualityId(null);
    setInlineError(null);
    if (pendingDeltasRef.current[q.id]) {
      getAccumulator(q.id).flush();
    }
  };

  const handleOpenSheet = (q: QualityLot, initialField: 'processed' | 'sent' = 'processed') => {
    if (!isAdmin) return;
    getAccumulator(q.id).pauseTimer();
    setEditingQualityId(null);
    setInlineError(null);
    setSheetInitialField(initialField);
    setSheetQualityId(q.id);
  };

  const activeSheetQuality = sheetQualityId
    ? qualityLots.find((q) => q.id === sheetQualityId) ?? null
    : null;

  const handleCancelSheet = () => {
    const qId = sheetQualityId;
    setSheetQualityId(null);
    if (qId && pendingDeltasRef.current[qId]) {
      getAccumulator(qId).flush();
    }
  };

  const handleConfirmSheet = (payload: {
    field: 'processed' | 'sent';
    newValue: number;
    note: string;
  }): LotUpdateResult => {
    if (!sheetQualityId) {
      return { ok: false, reason: 'NOT_FOUND', message: 'Quality lot not selected.' };
    }
    const qId = sheetQualityId;
    const queuedDelta = pendingDeltasRef.current[qId] ?? 0;
    getAccumulator(qId).clearWithoutCommit();
    delete pendingDeltasRef.current[qId];
    setPendingDeltas({ ...pendingDeltasRef.current });

    if (payload.field === 'sent' && queuedDelta !== 0) {
      onAdjustQualityLotsProcessed(qId, queuedDelta, null);
    }

    const result =
      payload.field === 'processed'
        ? onSetQualityLotsProcessed(qId, payload.newValue, payload.note || null)
        : onSetQualityLotsSent(qId, payload.newValue, payload.note || null);

    if (result.ok) {
      setSheetQualityId(null);
      setActionError(null);
    }
    return result;
  };

  const handleSubmitAddQuality = (e: FormEvent) => {
    e.preventDefault();
    const trimmedName = newQualityName.trim();
    const trimmedLots = newQualityLots.trim();
    if (!trimmedName) {
      setAddQualityError('Enter a quality name.');
      return;
    }
    if (!/^\d+$/.test(trimmedLots)) {
      setAddQualityError('Enter a whole number of lots (0 or more).');
      return;
    }
    flushAllPending();
    const result = onAddQualityLot(trimmedName, Number(trimmedLots), newQualityNote.trim() || null);
    if (result.ok) {
      setAddQualityOpen(false);
      setNewQualityName('');
      setNewQualityLots('');
      setNewQualityNote('');
      setAddQualityError(null);
      setActionError(null);
      setFeedback(`Added quality "${trimmedName}"`);
      window.setTimeout(() => setFeedback(null), 2800);
    } else {
      setAddQualityError(result.message);
    }
  };

  const handleConfirmDelete = () => {
    clearAllWithoutCommit();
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
    flushAllPending();
    onBack();
  };

  const handleNavigateEdit = () => {
    flushAllPending();
    onEdit();
  };

  const handleOpenInwardModal = () => {
    setInwardDateStr(toDateInputValue(Date.now()));
    setInwardLr('');
    setInwardBales('');
    setInwardThanPerBale('');
    setInwardMarka(selectedMarkaFilter ?? qualityLots[0]?.qualityName ?? '');
    setInwardThan('');
    setInwardNote('');
    setInwardError(null);
    setInwardOpen(true);
  };

  const handleInwardBalesOrRateChange = (nextBales: string, nextRate: string) => {
    setInwardBales(nextBales);
    setInwardThanPerBale(nextRate);
    setInwardError(null);
    const b = /^\d+$/.test(nextBales.trim()) ? Number(nextBales.trim()) : 0;
    const r = /^\d+$/.test(nextRate.trim()) ? Number(nextRate.trim()) : 0;
    if (b > 0 && r > 0) {
      setInwardThan(String(b * r));
    }
  };

  const handleSubmitInward = (e: FormEvent) => {
    e.preventDefault();
    const cleanMarka = inwardMarka.trim();
    const cleanThanStr = inwardThan.trim();
    const parsedThan = /^\d+$/.test(cleanThanStr) ? Number(cleanThanStr) : 0;
    if (!cleanMarka) {
      setInwardError('Marka / Quality is required.');
      return;
    }
    if (parsedThan <= 0) {
      setInwardError('Enter Than count greater than 0.');
      return;
    }
    const rawLr = inwardLr.trim();
    const balesNum = /^\d+$/.test(inwardBales.trim()) ? Number(inwardBales.trim()) : 0;
    const formattedLr =
      !rawLr
        ? 'Opening stock'
        : balesNum > 0 &&
            !/x/i.test(rawLr) &&
            rawLr.toLowerCase() !== 'opening stock'
          ? `${rawLr} x ${balesNum}`
          : rawLr;

    flushAllPending();
    const result = onRecordInwardEntry({
      entryDate: fromDateInputValue(inwardDateStr),
      lrNumber: formattedLr,
      marka: cleanMarka,
      than: parsedThan,
      note: inwardNote.trim() || null,
    });
    if (result.ok) {
      setInwardOpen(false);
      setActionError(null);
      setFeedback(`Added +${formatNumber(parsedThan)} Than (${cleanMarka}) inward.`);
      window.setTimeout(() => setFeedback(null), 2800);
    } else {
      setInwardError(result.message);
    }
  };

  const handleOpenOutwardModal = () => {
    setOutwardDateStr(toDateInputValue(Date.now()));
    setOutwardChallan('');
    const defaultMarka =
      selectedMarkaFilter ??
      qualityLots.find((q) => Math.max(0, q.lotsSent - getDisplayedQualityProcessed(q)) > 0)
        ?.qualityName ??
      qualityLots[0]?.qualityName ??
      '';
    setOutwardMarka(defaultMarka);
    setOutwardThan('');
    setOutwardNote('');
    setOutwardError(null);
    setOutwardOpen(true);
  };

  const handleSubmitOutward = (e: FormEvent) => {
    e.preventDefault();
    const cleanChallan = outwardChallan.trim();
    const cleanMarka = outwardMarka.trim();
    const cleanThanStr = outwardThan.trim();
    const parsedThan = /^\d+$/.test(cleanThanStr) ? Number(cleanThanStr) : 0;
    if (!cleanChallan) {
      setOutwardError('Challan No. (CH. NO.) is required.');
      return;
    }
    if (!cleanMarka) {
      setOutwardError('Select a Marka / Quality.');
      return;
    }
    if (parsedThan <= 0) {
      setOutwardError('Enter Than dispatched greater than 0.');
      return;
    }
    flushAllPending();
    const result = onRecordOutwardEntry({
      entryDate: fromDateInputValue(outwardDateStr),
      challanNumber: cleanChallan,
      marka: cleanMarka,
      than: parsedThan,
      note: outwardNote.trim() || null,
    });
    if (result.ok) {
      setOutwardOpen(false);
      setActionError(null);
      setFeedback(`Dispatched ${formatNumber(parsedThan)} Than (${cleanMarka}, CH #${cleanChallan}).`);
      window.setTimeout(() => setFeedback(null), 2800);
    } else {
      setOutwardError(result.message);
    }
  };

  const handleExportPdf = () => {
    if (!isAdmin) {
      setActionError('Admin login is required to download client confirmation PDF.');
      return;
    }
    flushAllPending();
    const result = onExportConfirmationPdf();
    if (result.ok) {
      downloadPdfFile(result.pdfBytes, result.filename);
      setActionError(null);
      setFeedback(`Downloaded ${result.filename}`);
      window.setTimeout(() => setFeedback(null), 3200);
    } else {
      setActionError(result.message);
    }
  };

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
                onClick={handleExportPdf}
                aria-label="Download confirmation PDF"
                title="Download confirmation PDF"
                className="w-10 h-10 rounded-full inline-flex items-center justify-center hover:bg-white/15 transition-colors"
              >
                <FileDown className="w-[18px] h-[18px]" aria-hidden="true" />
              </button>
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
              {client.lrNumber && (
                <p className="mt-1 inline-flex items-center gap-1.5 text-xs font-semibold font-mono text-light-primary dark:text-dark-primary">
                  <Truck className="w-3.5 h-3.5 shrink-0" aria-hidden="true" />
                  <span>LR No: {client.lrNumber}</span>
                </p>
              )}
            </div>
            <ClientStatusBadge status={status} />
          </div>
        </section>

        {/* Aggregate Circular Progress Ring + 3 Stat Blocks (All Users) */}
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
                {formatNumber(displayedTotalProcessed)} / {formatNumber(client.lotsSent)}
              </span>
              <span className="text-xs font-semibold text-light-on-surface-variant dark:text-dark-on-surface-variant tabular-nums">
                {percent}% processed
              </span>
            </div>
          </div>

          <div className="grid grid-cols-3 gap-2 w-full pt-3.5 border-t border-light-outline-variant dark:border-dark-outline-variant">
            <div className="flex flex-col items-center gap-0.5 p-2.5 rounded-xl bg-light-surface-container-low dark:bg-dark-surface-container">
              <span className="text-[11px] font-semibold text-light-on-surface-variant dark:text-dark-on-surface-variant">
                Inward Than
              </span>
              <span className="text-lg font-bold font-mono tabular-nums text-light-primary dark:text-dark-primary">
                {formatNumber(client.lotsSent)}
              </span>
            </div>
            <div className="flex flex-col items-center gap-0.5 p-2.5 rounded-xl bg-light-surface-container-low dark:bg-dark-surface-container">
              <span className="text-[11px] font-semibold text-light-on-surface-variant dark:text-dark-on-surface-variant">
                Outward Than
              </span>
              <span className="text-lg font-bold font-mono tabular-nums text-light-success dark:text-dark-success">
                {formatNumber(displayedTotalProcessed)}
              </span>
            </div>
            <div className="flex flex-col items-center gap-0.5 p-2.5 rounded-xl bg-light-surface-container-low dark:bg-dark-surface-container">
              <span className="text-[11px] font-semibold text-light-on-surface-variant dark:text-dark-on-surface-variant">
                Balance
              </span>
              <span
                className={`text-lg font-bold font-mono tabular-nums ${
                  isOverallNil
                    ? 'text-light-success dark:text-dark-success'
                    : 'text-light-warning dark:text-dark-warning'
                }`}
              >
                {isOverallNil ? 'NIL' : formatNumber(pending)}
              </span>
            </div>
          </div>
        </section>

        {/* Admin Quick Ledger Entry Actions (+ Inward LR / + Outward Challan) */}
        {isAdmin && (
          <section className="grid grid-cols-2 gap-2.5">
            <button
              type="button"
              onClick={handleOpenInwardModal}
              className="min-h-[46px] px-3 py-2.5 rounded-xl bg-light-primary dark:bg-dark-primary text-light-on-primary dark:text-dark-on-primary text-xs font-semibold inline-flex items-center justify-center gap-1.5 shadow-sm hover:opacity-95 active:scale-[0.98] transition-all"
            >
              <ArrowDownLeft className="w-4 h-4 shrink-0" aria-hidden="true" />
              <span>Inward (LR)</span>
            </button>
            <button
              type="button"
              onClick={handleOpenOutwardModal}
              disabled={pending <= 0}
              className="min-h-[46px] px-3 py-2.5 rounded-xl bg-light-success/15 dark:bg-dark-success/20 text-light-success dark:text-dark-success border border-light-success/30 text-xs font-semibold inline-flex items-center justify-center gap-1.5 hover:bg-light-success/25 disabled:opacity-40 disabled:pointer-events-none active:scale-[0.98] transition-all"
            >
              <ArrowUpRight className="w-4 h-4 shrink-0" aria-hidden="true" />
              <span>Outward (CH)</span>
            </button>
          </section>
        )}

        {/* Two-Column Party Register (Khata) View: Inward (LR) | Outward (Challan) */}
        <section className="flex flex-col gap-2">
          <div className="flex items-center justify-between gap-2">
            <div className="flex items-center gap-1.5">
              <BookOpen
                className="w-4 h-4 text-light-primary dark:text-dark-primary shrink-0"
                aria-hidden="true"
              />
              <h3 className="text-sm font-semibold text-light-on-surface dark:text-dark-on-surface">
                Party Register (Khata)
              </h3>
            </div>
            <span className="text-[11px] font-mono tabular-nums text-light-on-surface-variant dark:text-dark-on-surface-variant">
              {inwardLedgerRows.length} In · {outwardLedgerRows.length} Out
            </span>
          </div>

          {allMarkas.length > 1 && (
            <div className="flex items-center gap-1.5 overflow-x-auto pb-0.5">
              <button
                type="button"
                onClick={() => setSelectedMarkaFilter(null)}
                className={`px-2.5 py-1 rounded-lg text-xs font-semibold whitespace-nowrap border transition-colors ${
                  selectedMarkaFilter === null
                    ? 'bg-light-primary dark:bg-dark-primary text-light-on-primary dark:text-dark-on-primary border-transparent'
                    : 'bg-light-surface-container-lowest dark:bg-dark-surface-container-low text-light-on-surface dark:text-dark-on-surface border-light-outline-variant dark:border-dark-outline-variant'
                }`}
              >
                All Markas
              </button>
              {allMarkas.map((marka) => {
                const active = selectedMarkaFilter?.toLowerCase() === marka.toLowerCase();
                return (
                  <button
                    key={marka}
                    type="button"
                    onClick={() => setSelectedMarkaFilter(marka)}
                    className={`px-2.5 py-1 rounded-lg text-xs font-semibold whitespace-nowrap border transition-colors ${
                      active
                        ? 'bg-light-primary dark:bg-dark-primary text-light-on-primary dark:text-dark-on-primary border-transparent'
                        : 'bg-light-surface-container-lowest dark:bg-dark-surface-container-low text-light-on-surface dark:text-dark-on-surface border-light-outline-variant dark:border-dark-outline-variant'
                    }`}
                  >
                    {marka}
                  </button>
                );
              })}
            </div>
          )}

          <div className="rounded-xl bg-light-surface-container-lowest dark:bg-dark-surface-container-low border border-light-outline-variant dark:border-dark-outline-variant overflow-hidden">
            {inwardLedgerRows.length === 0 && outwardLedgerRows.length === 0 ? (
              <p className="p-4 text-xs text-light-on-surface-variant dark:text-dark-on-surface-variant">
                No register entries yet. Tap Inward (LR) to log incoming stock.
              </p>
            ) : (
              <>
                <div className="overflow-x-auto">
                  <div className="min-w-[540px] text-[11px] font-mono tabular-nums">
                    {/* Split Banners */}
                    <div className="grid grid-cols-2 divide-x divide-white/30">
                      <div className="bg-light-primary dark:bg-dark-primary-container text-light-on-primary dark:text-dark-on-primary-container px-2.5 py-1.5 font-sans font-bold text-[10px] tracking-wide">
                        INWARD (L.R. / MAAL AAYA)
                      </div>
                      <div className="bg-[#0F4C5C] text-white px-2.5 py-1.5 font-sans font-bold text-[10px] tracking-wide">
                        OUTWARD (CHALLAN DISPATCH)
                      </div>
                    </div>

                    {/* Column Headers */}
                    <div className="grid grid-cols-2 divide-x divide-light-primary/40 dark:divide-dark-primary/40 bg-light-surface-container-high dark:bg-dark-surface-container-high border-b border-light-outline-variant dark:border-dark-outline-variant font-sans font-bold text-[10px] text-light-on-surface-variant dark:text-dark-on-surface-variant">
                      <div className="grid grid-cols-[54px_1fr_54px_40px] gap-1 px-2 py-1.5">
                        <span>DATE</span>
                        <span>L.R. NO.</span>
                        <span>MARKA</span>
                        <span className="text-right">THAN</span>
                      </div>
                      <div className="grid grid-cols-[54px_1fr_54px_40px] gap-1 px-2 py-1.5">
                        <span>DATE</span>
                        <span>CH. NO.</span>
                        <span>MARKA</span>
                        <span className="text-right">THAN</span>
                      </div>
                    </div>

                    {/* Paired Rows */}
                    <div className="divide-y divide-light-outline-variant/60 dark:divide-dark-outline-variant/60">
                      {Array.from(
                        { length: Math.max(inwardLedgerRows.length, outwardLedgerRows.length) },
                        (_, idx) => {
                          const inRow = inwardLedgerRows[idx];
                          const outRow = outwardLedgerRows[idx];
                          return (
                            <div
                              key={idx}
                              className={`grid grid-cols-2 divide-x divide-light-primary/35 dark:divide-dark-primary/35 ${
                                idx % 2 === 1
                                  ? 'bg-light-surface-container-low/60 dark:bg-dark-surface-container/60'
                                  : ''
                              }`}
                            >
                              <div className="grid grid-cols-[54px_1fr_54px_40px] gap-1 px-2 py-2 items-center">
                                {inRow ? (
                                  <>
                                    <span className="text-light-on-surface-variant dark:text-dark-on-surface-variant truncate">
                                      {formatRegisterDate(inRow.date)}
                                    </span>
                                    <span className="text-light-on-surface dark:text-dark-on-surface truncate">
                                      {inRow.refNumber || '—'}
                                    </span>
                                    <span className="font-sans font-medium text-light-on-surface dark:text-dark-on-surface truncate">
                                      {inRow.marka}
                                    </span>
                                    <span className="text-right font-bold text-light-primary dark:text-dark-primary">
                                      {formatNumber(inRow.than)}
                                    </span>
                                  </>
                                ) : (
                                  <span className="col-span-4">&nbsp;</span>
                                )}
                              </div>
                              <div className="grid grid-cols-[54px_1fr_54px_40px] gap-1 px-2 py-2 items-center">
                                {outRow ? (
                                  <>
                                    <span className="text-light-on-surface-variant dark:text-dark-on-surface-variant truncate">
                                      {formatRegisterDate(outRow.date)}
                                    </span>
                                    <span className="text-light-on-surface dark:text-dark-on-surface truncate">
                                      {outRow.refNumber || '—'}
                                    </span>
                                    <span className="font-sans font-medium text-light-on-surface dark:text-dark-on-surface truncate">
                                      {outRow.marka}
                                    </span>
                                    <span className="text-right font-bold text-light-success dark:text-dark-success">
                                      {formatNumber(outRow.than)}
                                    </span>
                                  </>
                                ) : (
                                  <span className="col-span-4">&nbsp;</span>
                                )}
                              </div>
                            </div>
                          );
                        },
                      )}
                    </div>

                    {/* Totals Row */}
                    <div className="grid grid-cols-2 divide-x divide-light-primary/40 dark:divide-dark-primary/40 bg-light-surface-container-high dark:bg-dark-surface-container-high border-t border-light-outline-variant dark:border-dark-outline-variant font-bold">
                      <div className="flex items-center justify-between px-2.5 py-2 text-light-primary dark:text-dark-primary">
                        <span className="font-sans">Total Inward</span>
                        <span>{formatNumber(registerTotalInward)} Than</span>
                      </div>
                      <div className="flex items-center justify-between px-2.5 py-2 text-light-success dark:text-dark-success">
                        <span className="font-sans">Total Outward</span>
                        <span>{formatNumber(registerTotalOutward)} Than</span>
                      </div>
                    </div>
                  </div>
                </div>

                {/* Closing Balance Strip */}
                <div
                  className={`px-3.5 py-2.5 border-t border-light-outline-variant dark:border-dark-outline-variant flex items-center justify-between gap-2 ${
                    registerIsNil
                      ? 'bg-light-success/12 dark:bg-dark-success/15'
                      : 'bg-light-warning/12 dark:bg-dark-warning/15'
                  }`}
                >
                  <span className="text-xs font-semibold text-light-on-surface dark:text-dark-on-surface">
                    {selectedMarkaFilter
                      ? `Closing Balance (${selectedMarkaFilter})`
                      : 'Closing Balance'}
                  </span>
                  <span
                    className={`px-2.5 py-0.5 rounded-md text-xs font-bold font-mono tabular-nums text-white ${
                      registerIsNil
                        ? 'bg-light-success dark:bg-dark-success'
                        : 'bg-light-warning dark:bg-dark-warning'
                    }`}
                  >
                    {registerIsNil ? 'NIL' : `${formatNumber(registerClosingBalance)} Than`}
                  </span>
                </div>
              </>
            )}
          </div>
        </section>

        {/* Marka / Quality-Wise Stock Section */}
        <section className="flex flex-col gap-2.5">
          <div className="flex items-center justify-between gap-2">
            <div className="flex items-center gap-1.5">
              <Layers
                className="w-4 h-4 text-light-primary dark:text-dark-primary shrink-0"
                aria-hidden="true"
              />
              <h3 className="text-sm font-semibold text-light-on-surface dark:text-dark-on-surface">
                Marka / Quality stock ({qualityLots.length})
              </h3>
            </div>
            {isAdmin && (
              <button
                type="button"
                onClick={() => {
                  setAddQualityError(null);
                  setAddQualityOpen(true);
                }}
                className="min-h-[36px] px-3 py-1.5 rounded-full bg-light-primary-container dark:bg-dark-primary-container text-light-on-primary-container dark:text-dark-on-primary-container text-xs font-semibold inline-flex items-center gap-1 hover:opacity-90 transition-opacity"
              >
                <Plus className="w-3.5 h-3.5" aria-hidden="true" />
                <span>Add Marka</span>
              </button>
            )}
          </div>

          <div className="flex flex-col gap-3">
            {qualityLots.map((q) => {
              const qDisplayedProcessed = getDisplayedQualityProcessed(q);
              const qMetrics = computeLotMetrics(q.lotsSent, qDisplayedProcessed);
              const isEditingThis = editingQualityId === q.id;
              const canDecrement = qDisplayedProcessed > 0;
              const canIncrement = qDisplayedProcessed < q.lotsSent;

              return (
                <article
                  key={q.id}
                  className="rounded-xl bg-light-surface-container-lowest dark:bg-dark-surface-container-low border border-light-outline-variant dark:border-dark-outline-variant p-3.5 flex flex-col gap-2.5"
                >
                  <div className="flex items-center justify-between gap-2">
                    <h4 className="text-[15px] font-bold text-light-on-surface dark:text-dark-on-surface truncate">
                      {q.qualityName}
                    </h4>
                    <ClientStatusBadge status={qMetrics.status} />
                  </div>

                  <div className="flex items-center justify-between text-xs font-mono tabular-nums text-light-on-surface-variant dark:text-dark-on-surface-variant">
                    <span>
                      Sent <strong className="text-light-primary dark:text-dark-primary">{formatNumber(q.lotsSent)}</strong> ·
                      Processed <strong className="text-light-success dark:text-dark-success">{formatNumber(qDisplayedProcessed)}</strong> ·
                      Pending <strong className="text-light-warning dark:text-dark-warning">{formatNumber(qMetrics.pending)}</strong>
                    </span>
                    <span className="font-semibold">{qMetrics.percent}%</span>
                  </div>

                  <div className="w-full h-2 rounded-full bg-light-surface-container-high dark:bg-dark-surface-container-highest overflow-hidden">
                    <div
                      className={`h-full rounded-full transition-all duration-200 ${getStatusBarClass(qMetrics.status)}`}
                      style={{ width: `${qMetrics.percent}%` }}
                    />
                  </div>

                  {isAdmin && (
                    <div className="pt-1 flex flex-col gap-2">
                      {isEditingThis ? (
                        <div className="flex flex-col gap-1.5">
                          <div className="flex items-center gap-1.5">
                            <input
                              type="number"
                              inputMode="numeric"
                              autoFocus
                              value={inlineInput}
                              onChange={(e) => handleInlineInputChange(q, e.target.value)}
                              onKeyDown={(e) => {
                                if (e.key === 'Enter') handleCommitInlineEdit(q);
                                if (e.key === 'Escape') handleCancelInlineEdit(q);
                              }}
                              aria-label={`Exact processed lots for ${q.qualityName}`}
                              className={`min-h-[44px] flex-1 min-w-0 text-center rounded-xl bg-light-surface-container-low dark:bg-dark-surface-container text-lg font-bold font-mono tabular-nums text-light-on-surface dark:text-dark-on-surface focus:outline-none focus:ring-2 ${
                                inlineError
                                  ? 'border-2 border-light-error dark:border-dark-error focus:ring-light-error-container'
                                  : 'border border-light-primary dark:border-dark-primary focus:ring-light-primary-container dark:focus:ring-dark-primary-container'
                              }`}
                            />
                            <button
                              type="button"
                              disabled={Boolean(inlineError)}
                              onClick={() => handleCommitInlineEdit(q)}
                              aria-label="Apply processed count"
                              className="w-11 h-11 rounded-xl bg-light-primary dark:bg-dark-primary text-light-on-primary dark:text-dark-on-primary inline-flex items-center justify-center disabled:opacity-40"
                            >
                              <Check className="w-4 h-4" aria-hidden="true" />
                            </button>
                            <button
                              type="button"
                              onClick={() => handleCancelInlineEdit(q)}
                              aria-label="Cancel edit"
                              className="w-11 h-11 rounded-xl bg-light-surface-container-high dark:bg-dark-surface-container-high text-light-on-surface dark:text-dark-on-surface inline-flex items-center justify-center"
                            >
                              <X className="w-4 h-4" aria-hidden="true" />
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
                        <div className="flex items-center gap-2">
                          <button
                            type="button"
                            disabled={!canDecrement}
                            onPointerDown={(e) => {
                              e.preventDefault();
                              startHoldRepeat(q.id, -1);
                            }}
                            onPointerUp={stopHoldRepeat}
                            onPointerLeave={stopHoldRepeat}
                            onPointerCancel={stopHoldRepeat}
                            onKeyDown={(e) => {
                              if (e.key === 'Enter' || e.key === ' ') {
                                e.preventDefault();
                                stepQualityProcessed(q.id, -1);
                              }
                            }}
                            aria-label={`Decrease ${q.qualityName} processed by 1`}
                            className="w-11 h-11 rounded-xl bg-light-surface-container-high dark:bg-dark-surface-container-high text-light-on-surface dark:text-dark-on-surface inline-flex items-center justify-center active:scale-95 disabled:opacity-35 disabled:pointer-events-none select-none touch-none transition-transform shrink-0"
                          >
                            <Minus className="w-5 h-5" aria-hidden="true" />
                          </button>

                          <button
                            type="button"
                            onClick={() => handleStartInlineEdit(q)}
                            aria-label={`${q.qualityName} processed: ${qDisplayedProcessed}. Tap to type exact value`}
                            className="min-h-[44px] flex-1 rounded-xl bg-light-surface-container-low dark:bg-dark-surface-container border border-light-outline dark:border-dark-outline text-base font-bold font-mono tabular-nums text-light-on-surface dark:text-dark-on-surface hover:border-light-primary dark:hover:border-dark-primary transition-colors"
                          >
                            {qDisplayedProcessed}
                          </button>

                          <button
                            type="button"
                            disabled={!canIncrement}
                            onPointerDown={(e) => {
                              e.preventDefault();
                              startHoldRepeat(q.id, 1);
                            }}
                            onPointerUp={stopHoldRepeat}
                            onPointerLeave={stopHoldRepeat}
                            onPointerCancel={stopHoldRepeat}
                            onKeyDown={(e) => {
                              if (e.key === 'Enter' || e.key === ' ') {
                                e.preventDefault();
                                stepQualityProcessed(q.id, 1);
                              }
                            }}
                            aria-label={`Increase ${q.qualityName} processed by 1`}
                            className="w-11 h-11 rounded-xl bg-light-primary-container dark:bg-dark-primary-container text-light-on-primary-container dark:text-dark-on-primary-container inline-flex items-center justify-center active:scale-95 disabled:opacity-35 disabled:pointer-events-none select-none touch-none transition-transform shrink-0"
                          >
                            <Plus className="w-5 h-5" aria-hidden="true" />
                          </button>

                          <button
                            type="button"
                            onClick={() => handleOpenSheet(q, 'processed')}
                            aria-label={`Update ${q.qualityName} lots`}
                            className="min-h-[44px] px-3 rounded-xl bg-light-surface-container-lowest dark:bg-dark-surface-container-high border border-light-outline dark:border-dark-outline text-light-primary dark:text-dark-primary text-xs font-semibold inline-flex items-center gap-1 hover:bg-light-surface-container-low dark:hover:bg-dark-surface-container shrink-0"
                          >
                            <FileEdit className="w-3.5 h-3.5" aria-hidden="true" />
                            <span>Update</span>
                          </button>
                        </div>
                      )}
                    </div>
                  )}
                </article>
              );
            })}
          </div>
        </section>

        {/* Admin Confirmation PDF Download CTA */}
        {isAdmin && (
          <button
            type="button"
            onClick={handleExportPdf}
            className="min-h-[46px] w-full px-5 py-2.5 rounded-full bg-light-surface-container-lowest dark:bg-dark-surface-container-high border border-light-outline dark:border-dark-outline text-light-primary dark:text-dark-primary text-sm font-semibold inline-flex items-center justify-center gap-2 hover:bg-light-surface-container-low dark:hover:bg-dark-surface-container active:scale-[0.99] transition-all"
          >
            <FileDown className="w-4 h-4" aria-hidden="true" />
            <span>Client confirmation PDF</span>
          </button>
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

      {isAdmin && activeSheetQuality && (
        <UpdateLotsSheet
          client={client}
          qualityLot={activeSheetQuality}
          initialField={sheetInitialField}
          initialProcessedDraft={getDisplayedQualityProcessed(activeSheetQuality)}
          onCancel={handleCancelSheet}
          onConfirm={handleConfirmSheet}
        />
      )}

      {/* Add Quality Modal Dialog */}
      {isAdmin && addQualityOpen && (
        <div
          role="dialog"
          aria-modal="true"
          aria-labelledby="add-quality-title"
          className="absolute inset-0 z-50 bg-black/50 flex items-center justify-center p-5"
        >
          <form
            onSubmit={handleSubmitAddQuality}
            noValidate
            className="w-full max-w-[340px] rounded-2xl bg-light-surface-container-lowest dark:bg-dark-surface-container-low border border-light-outline-variant dark:border-dark-outline-variant p-5 shadow-2xl flex flex-col gap-3"
          >
            <h2
              id="add-quality-title"
              className="text-base font-bold text-light-on-surface dark:text-dark-on-surface"
            >
              Add quality lot
            </h2>

            {addQualityError && (
              <div
                role="alert"
                className="rounded-xl bg-light-error-container dark:bg-dark-error-container text-light-on-error-container dark:text-dark-on-error-container px-3 py-2 text-xs font-medium flex items-center gap-2"
              >
                <AlertCircle className="w-4 h-4 shrink-0" aria-hidden="true" />
                <span>{addQualityError}</span>
              </div>
            )}

            <label className="flex flex-col gap-1">
              <span className="text-xs font-semibold text-light-on-surface dark:text-dark-on-surface">
                Quality name *
              </span>
              <input
                type="text"
                autoFocus
                value={newQualityName}
                onChange={(e) => {
                  setNewQualityName(e.target.value);
                  setAddQualityError(null);
                }}
                placeholder="e.g. Grade B / 60s Poplin"
                className="min-h-[44px] w-full rounded-xl bg-light-surface-container-low dark:bg-dark-surface-container border border-light-outline dark:border-dark-outline px-3 py-2 text-sm text-light-on-surface dark:text-dark-on-surface focus:border-light-primary dark:focus:border-dark-primary focus:outline-none"
              />
            </label>

            <label className="flex flex-col gap-1">
              <span className="text-xs font-semibold text-light-on-surface dark:text-dark-on-surface">
                Lots sent *
              </span>
              <input
                type="number"
                inputMode="numeric"
                min={0}
                step={1}
                value={newQualityLots}
                onChange={(e) => {
                  setNewQualityLots(e.target.value);
                  setAddQualityError(null);
                }}
                placeholder="0"
                className="min-h-[44px] w-full rounded-xl bg-light-surface-container-low dark:bg-dark-surface-container border border-light-outline dark:border-dark-outline px-3 py-2 text-sm font-bold font-mono tabular-nums text-light-on-surface dark:text-dark-on-surface focus:border-light-primary dark:focus:border-dark-primary focus:outline-none"
              />
            </label>

            <label className="flex flex-col gap-1">
              <span className="text-xs font-semibold text-light-on-surface dark:text-dark-on-surface">
                Note (optional)
              </span>
              <input
                type="text"
                value={newQualityNote}
                onChange={(e) => setNewQualityNote(e.target.value)}
                placeholder="e.g. Second dispatch challan"
                className="min-h-[44px] w-full rounded-xl bg-light-surface-container-low dark:bg-dark-surface-container border border-light-outline dark:border-dark-outline px-3 py-2 text-sm text-light-on-surface dark:text-dark-on-surface focus:border-light-primary dark:focus:border-dark-primary focus:outline-none"
              />
            </label>

            <div className="flex items-center justify-end gap-2 pt-2">
              <button
                type="button"
                onClick={() => {
                  setAddQualityOpen(false);
                  setAddQualityError(null);
                }}
                className="min-h-[44px] px-4 rounded-xl text-xs font-semibold text-light-on-surface dark:text-dark-on-surface hover:bg-light-surface-container-low dark:hover:bg-dark-surface-container"
              >
                Cancel
              </button>
              <button
                type="submit"
                className="min-h-[44px] px-4 rounded-xl bg-light-primary dark:bg-dark-primary text-light-on-primary dark:text-dark-on-primary text-xs font-semibold"
              >
                Add quality
              </button>
            </div>
          </form>
        </div>
      )}

      {/* Add Inward (LR) Entry Modal Dialog */}
      {isAdmin && inwardOpen && (
        <div
          role="dialog"
          aria-modal="true"
          aria-labelledby="inward-modal-title"
          className="absolute inset-0 z-50 bg-black/50 flex items-center justify-center p-4"
        >
          <form
            onSubmit={handleSubmitInward}
            noValidate
            className="w-full max-w-[360px] max-h-[90%] overflow-y-auto rounded-2xl bg-light-surface-container-lowest dark:bg-dark-surface-container-low border border-light-outline-variant dark:border-dark-outline-variant p-5 shadow-2xl flex flex-col gap-3"
          >
            <h2
              id="inward-modal-title"
              className="text-base font-bold text-light-on-surface dark:text-dark-on-surface"
            >
              Add Inward (L.R. / Maal Aaya)
            </h2>

            {inwardError && (
              <div
                role="alert"
                className="rounded-xl bg-light-error-container dark:bg-dark-error-container text-light-on-error-container dark:text-dark-on-error-container px-3 py-2 text-xs font-medium flex items-center gap-2"
              >
                <AlertCircle className="w-4 h-4 shrink-0" aria-hidden="true" />
                <span>{inwardError}</span>
              </div>
            )}

            <label className="flex flex-col gap-1">
              <span className="text-xs font-semibold text-light-on-surface dark:text-dark-on-surface">
                Date
              </span>
              <input
                type="date"
                value={inwardDateStr}
                onChange={(e) => setInwardDateStr(e.target.value)}
                className="min-h-[42px] w-full rounded-xl bg-light-surface-container-low dark:bg-dark-surface-container border border-light-outline dark:border-dark-outline px-3 py-2 text-sm font-mono tabular-nums text-light-on-surface dark:text-dark-on-surface focus:border-light-primary dark:focus:border-dark-primary focus:outline-none"
              />
            </label>

            <div className="flex flex-col gap-1">
              <div className="flex items-center justify-between">
                <span className="text-xs font-semibold text-light-on-surface dark:text-dark-on-surface">
                  L.R. No. / Ref
                </span>
                <button
                  type="button"
                  onClick={() => {
                    setInwardLr('Opening stock');
                    setInwardError(null);
                  }}
                  className="text-[11px] font-semibold text-light-primary dark:text-dark-primary hover:underline"
                >
                  Opening stock
                </button>
              </div>
              <input
                type="text"
                autoFocus
                value={inwardLr}
                onChange={(e) => {
                  setInwardLr(e.target.value);
                  setInwardError(null);
                }}
                placeholder="e.g. 389444 x 8 or Opening stock"
                className="min-h-[42px] w-full rounded-xl bg-light-surface-container-low dark:bg-dark-surface-container border border-light-outline dark:border-dark-outline px-3 py-2 text-sm font-mono text-light-on-surface dark:text-dark-on-surface focus:border-light-primary dark:focus:border-dark-primary focus:outline-none"
              />
            </div>

            <div className="grid grid-cols-2 gap-2">
              <label className="flex flex-col gap-1">
                <span className="text-[11px] font-semibold text-light-on-surface-variant dark:text-dark-on-surface-variant">
                  Bales (opt.)
                </span>
                <input
                  type="number"
                  inputMode="numeric"
                  min={0}
                  value={inwardBales}
                  onChange={(e) => handleInwardBalesOrRateChange(e.target.value, inwardThanPerBale)}
                  placeholder="8"
                  className="min-h-[40px] w-full rounded-xl bg-light-surface-container-low dark:bg-dark-surface-container border border-light-outline dark:border-dark-outline px-3 py-1.5 text-sm font-mono text-light-on-surface dark:text-dark-on-surface focus:border-light-primary dark:focus:border-dark-primary focus:outline-none"
                />
              </label>
              <label className="flex flex-col gap-1">
                <span className="text-[11px] font-semibold text-light-on-surface-variant dark:text-dark-on-surface-variant">
                  Than / bale (opt.)
                </span>
                <input
                  type="number"
                  inputMode="numeric"
                  min={0}
                  value={inwardThanPerBale}
                  onChange={(e) => handleInwardBalesOrRateChange(inwardBales, e.target.value)}
                  placeholder="12"
                  className="min-h-[40px] w-full rounded-xl bg-light-surface-container-low dark:bg-dark-surface-container border border-light-outline dark:border-dark-outline px-3 py-1.5 text-sm font-mono text-light-on-surface dark:text-dark-on-surface focus:border-light-primary dark:focus:border-dark-primary focus:outline-none"
                />
              </label>
            </div>

            {allMarkas.length > 0 && (
              <div className="flex flex-wrap gap-1.5">
                {allMarkas.map((m) => (
                  <button
                    key={m}
                    type="button"
                    onClick={() => {
                      setInwardMarka(m);
                      setInwardError(null);
                    }}
                    className={`px-2.5 py-1 rounded-lg text-xs font-semibold border transition-colors ${
                      inwardMarka.trim().toLowerCase() === m.toLowerCase()
                        ? 'bg-light-primary dark:bg-dark-primary text-light-on-primary dark:text-dark-on-primary border-transparent'
                        : 'bg-light-surface-container-low dark:bg-dark-surface-container text-light-on-surface dark:text-dark-on-surface border-light-outline-variant dark:border-dark-outline-variant'
                    }`}
                  >
                    {m}
                  </button>
                ))}
              </div>
            )}

            <div className="grid grid-cols-[1fr_104px] gap-2">
              <label className="flex flex-col gap-1">
                <span className="text-xs font-semibold text-light-on-surface dark:text-dark-on-surface">
                  Marka / Quality *
                </span>
                <input
                  type="text"
                  value={inwardMarka}
                  onChange={(e) => {
                    setInwardMarka(e.target.value);
                    setInwardError(null);
                  }}
                  placeholder="e.g. CEP, Ali"
                  className="min-h-[42px] w-full rounded-xl bg-light-surface-container-low dark:bg-dark-surface-container border border-light-outline dark:border-dark-outline px-3 py-2 text-sm text-light-on-surface dark:text-dark-on-surface focus:border-light-primary dark:focus:border-dark-primary focus:outline-none"
                />
              </label>
              <label className="flex flex-col gap-1">
                <span className="text-xs font-semibold text-light-on-surface dark:text-dark-on-surface">
                  Than *
                </span>
                <input
                  type="number"
                  inputMode="numeric"
                  min={1}
                  value={inwardThan}
                  onChange={(e) => {
                    setInwardThan(e.target.value);
                    setInwardError(null);
                  }}
                  placeholder="96"
                  className="min-h-[42px] w-full rounded-xl bg-light-surface-container-low dark:bg-dark-surface-container border border-light-outline dark:border-dark-outline px-3 py-2 text-sm font-bold font-mono tabular-nums text-center text-light-on-surface dark:text-dark-on-surface focus:border-light-primary dark:focus:border-dark-primary focus:outline-none"
                />
              </label>
            </div>

            <label className="flex flex-col gap-1">
              <span className="text-xs font-semibold text-light-on-surface dark:text-dark-on-surface">
                Note (optional)
              </span>
              <input
                type="text"
                value={inwardNote}
                onChange={(e) => setInwardNote(e.target.value)}
                placeholder="e.g. Transport carrier note"
                className="min-h-[42px] w-full rounded-xl bg-light-surface-container-low dark:bg-dark-surface-container border border-light-outline dark:border-dark-outline px-3 py-2 text-sm text-light-on-surface dark:text-dark-on-surface focus:border-light-primary dark:focus:border-dark-primary focus:outline-none"
              />
            </label>

            <div className="flex items-center justify-end gap-2 pt-2">
              <button
                type="button"
                onClick={() => setInwardOpen(false)}
                className="min-h-[44px] px-4 rounded-xl text-xs font-semibold text-light-on-surface dark:text-dark-on-surface hover:bg-light-surface-container-low dark:hover:bg-dark-surface-container"
              >
                Cancel
              </button>
              <button
                type="submit"
                className="min-h-[44px] px-4 rounded-xl bg-light-primary dark:bg-dark-primary text-light-on-primary dark:text-dark-on-primary text-xs font-semibold"
              >
                Save Inward
              </button>
            </div>
          </form>
        </div>
      )}

      {/* Add Outward (Challan) Entry Modal Dialog */}
      {isAdmin && outwardOpen && (() => {
        const selectedQ = qualityLots.find(
          (q) => q.qualityName.trim().toLowerCase() === outwardMarka.trim().toLowerCase(),
        );
        const availBal = selectedQ
          ? Math.max(0, selectedQ.lotsSent - getDisplayedQualityProcessed(selectedQ))
          : 0;
        const enteredNum = /^\d+$/.test(outwardThan.trim()) ? Number(outwardThan.trim()) : 0;
        const remainingPreview = Math.max(0, availBal - enteredNum);

        return (
          <div
            role="dialog"
            aria-modal="true"
            aria-labelledby="outward-modal-title"
            className="absolute inset-0 z-50 bg-black/50 flex items-center justify-center p-4"
          >
            <form
              onSubmit={handleSubmitOutward}
              noValidate
              className="w-full max-w-[360px] max-h-[90%] overflow-y-auto rounded-2xl bg-light-surface-container-lowest dark:bg-dark-surface-container-low border border-light-outline-variant dark:border-dark-outline-variant p-5 shadow-2xl flex flex-col gap-3"
            >
              <h2
                id="outward-modal-title"
                className="text-base font-bold text-light-on-surface dark:text-dark-on-surface"
              >
                Add Outward (Challan Dispatch)
              </h2>

              {outwardError && (
                <div
                  role="alert"
                  className="rounded-xl bg-light-error-container dark:bg-dark-error-container text-light-on-error-container dark:text-dark-on-error-container px-3 py-2 text-xs font-medium flex items-center gap-2"
                >
                  <AlertCircle className="w-4 h-4 shrink-0" aria-hidden="true" />
                  <span>{outwardError}</span>
                </div>
              )}

              <label className="flex flex-col gap-1">
                <span className="text-xs font-semibold text-light-on-surface dark:text-dark-on-surface">
                  Challan Date
                </span>
                <input
                  type="date"
                  value={outwardDateStr}
                  onChange={(e) => setOutwardDateStr(e.target.value)}
                  className="min-h-[42px] w-full rounded-xl bg-light-surface-container-low dark:bg-dark-surface-container border border-light-outline dark:border-dark-outline px-3 py-2 text-sm font-mono tabular-nums text-light-on-surface dark:text-dark-on-surface focus:border-light-primary dark:focus:border-dark-primary focus:outline-none"
                />
              </label>

              <label className="flex flex-col gap-1">
                <span className="text-xs font-semibold text-light-on-surface dark:text-dark-on-surface">
                  Challan No. (CH. NO.) *
                </span>
                <input
                  type="text"
                  autoFocus
                  value={outwardChallan}
                  onChange={(e) => {
                    setOutwardChallan(e.target.value);
                    setOutwardError(null);
                  }}
                  placeholder="e.g. 952, 1047"
                  className="min-h-[42px] w-full rounded-xl bg-light-surface-container-low dark:bg-dark-surface-container border border-light-outline dark:border-dark-outline px-3 py-2 text-sm font-mono text-light-on-surface dark:text-dark-on-surface focus:border-light-primary dark:focus:border-dark-primary focus:outline-none"
                />
              </label>

              <div className="flex flex-col gap-1.5">
                <span className="text-xs font-semibold text-light-on-surface dark:text-dark-on-surface">
                  Select Marka / Quality *
                </span>
                <div className="flex flex-wrap gap-1.5">
                  {qualityLots.map((q) => {
                    const bal = Math.max(0, q.lotsSent - getDisplayedQualityProcessed(q));
                    const active = outwardMarka.trim().toLowerCase() === q.qualityName.trim().toLowerCase();
                    return (
                      <button
                        key={q.id}
                        type="button"
                        onClick={() => {
                          setOutwardMarka(q.qualityName);
                          setOutwardError(null);
                        }}
                        className={`px-2.5 py-1 rounded-lg text-xs font-semibold border transition-colors ${
                          active
                            ? 'bg-light-primary dark:bg-dark-primary text-light-on-primary dark:text-dark-on-primary border-transparent'
                            : 'bg-light-surface-container-low dark:bg-dark-surface-container text-light-on-surface dark:text-dark-on-surface border-light-outline-variant dark:border-dark-outline-variant'
                        }`}
                      >
                        {q.qualityName} ({q.lotsSent > 0 && bal === 0 ? 'NIL' : `${bal} bal`})
                      </button>
                    );
                  })}
                </div>
              </div>

              <label className="flex flex-col gap-1">
                <span className="text-xs font-semibold text-light-on-surface dark:text-dark-on-surface">
                  Than Dispatched *
                </span>
                <input
                  type="number"
                  inputMode="numeric"
                  min={1}
                  max={availBal > 0 ? availBal : undefined}
                  value={outwardThan}
                  onChange={(e) => {
                    setOutwardThan(e.target.value);
                    setOutwardError(null);
                  }}
                  placeholder={`Available: ${availBal}`}
                  className="min-h-[42px] w-full rounded-xl bg-light-surface-container-low dark:bg-dark-surface-container border border-light-outline dark:border-dark-outline px-3 py-2 text-sm font-bold font-mono tabular-nums text-light-on-surface dark:text-dark-on-surface focus:border-light-primary dark:focus:border-dark-primary focus:outline-none"
                />
              </label>

              {selectedQ && enteredNum > 0 && enteredNum <= availBal && (
                <div
                  className={`rounded-xl px-3 py-2 text-xs font-semibold ${
                    remainingPreview === 0
                      ? 'bg-light-success/15 text-light-success dark:text-dark-success'
                      : 'bg-light-surface-container-high dark:bg-dark-surface-container-high text-light-on-surface dark:text-dark-on-surface'
                  }`}
                >
                  {remainingPreview === 0
                    ? `${selectedQ.qualityName} balance after dispatch: NIL`
                    : `${selectedQ.qualityName} remaining balance: ${formatNumber(remainingPreview)} Than`}
                </div>
              )}

              <label className="flex flex-col gap-1">
                <span className="text-xs font-semibold text-light-on-surface dark:text-dark-on-surface">
                  Note (optional)
                </span>
                <input
                  type="text"
                  value={outwardNote}
                  onChange={(e) => setOutwardNote(e.target.value)}
                  placeholder="e.g. Party tempo dispatch"
                  className="min-h-[42px] w-full rounded-xl bg-light-surface-container-low dark:bg-dark-surface-container border border-light-outline dark:border-dark-outline px-3 py-2 text-sm text-light-on-surface dark:text-dark-on-surface focus:border-light-primary dark:focus:border-dark-primary focus:outline-none"
                />
              </label>

              <div className="flex items-center justify-end gap-2 pt-2">
                <button
                  type="button"
                  onClick={() => setOutwardOpen(false)}
                  className="min-h-[44px] px-4 rounded-xl text-xs font-semibold text-light-on-surface dark:text-dark-on-surface hover:bg-light-surface-container-low dark:hover:bg-dark-surface-container"
                >
                  Cancel
                </button>
                <button
                  type="submit"
                  className="min-h-[44px] px-4 rounded-xl bg-light-primary dark:bg-dark-primary text-light-on-primary dark:text-dark-on-primary text-xs font-semibold"
                >
                  Save Outward
                </button>
              </div>
            </form>
          </div>
        );
      })()}

      {deleteOpen && (
        <DeleteClientDialog
          client={client}
          onCancel={() => setDeleteOpen(false)}
          onConfirm={handleConfirmDelete}
        />
      )}

      {feedback && (
        <div
          role="status"
          className="absolute bottom-5 left-4 right-4 z-40 rounded-xl bg-light-inverse-surface dark:bg-dark-inverse-surface text-light-inverse-on-surface dark:text-dark-inverse-on-surface px-4 py-3 text-xs font-semibold shadow-lg"
        >
          {feedback}
        </div>
      )}
    </div>
  );
}
