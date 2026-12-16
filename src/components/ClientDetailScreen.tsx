import { FormEvent, useMemo, useState } from 'react';
import {
  AlertCircle,
  ArrowDownLeft,
  ArrowLeft,
  ArrowUpRight,
  BookOpen,
  FileDown,
  Layers,
  Moon,
  Pencil,
  Sun,
  Trash2,
  Truck,
} from 'lucide-react';
import { ClientMutationResult, PdfExportResult } from '../domain/clientUseCases';
import { LotUpdateResult, computeLotMetrics } from '../domain/lotRules';
import { AuditLog, Client, LedgerEntry, LedgerEntryType } from '../types/models';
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
  onRecordInwardEntry: (params: {
    entryDate: number;
    lrNumber: string;
    marka: string;
    than: number;
    note?: string | null;
  }) => LotUpdateResult;
  onUpdateInwardEntry: (params: {
    entryId: string;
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
  onUpdateOutwardEntry: (params: {
    entryId: string;
    entryDate: number;
    challanNumber: string;
    marka: string;
    than: number;
    note?: string | null;
  }) => LotUpdateResult;
  onDeleteLedgerEntry: (entryId: string) => LotUpdateResult;
  onExportConfirmationPdf: () => PdfExportResult;
}

const CIRCLE_RADIUS = 50;
const CIRCLE_CIRCUMFERENCE = 2 * Math.PI * CIRCLE_RADIUS;

export function ClientDetailScreen({
  client,
  auditLogs,
  isAdmin,
  isDark,
  onToggleTheme,
  onBack,
  onEdit,
  onDelete,
  onRecordInwardEntry,
  onUpdateInwardEntry,
  onRecordOutwardEntry,
  onUpdateOutwardEntry,
  onDeleteLedgerEntry,
  onExportConfirmationPdf,
}: ClientDetailScreenProps) {
  const [deleteOpen, setDeleteOpen] = useState(false);

  // Party Register state
  const [selectedMarkaFilter, setSelectedMarkaFilter] = useState<string | null>(null);

  // Add / Edit Inward (LR) modal state
  const [inwardOpen, setInwardOpen] = useState(false);
  const [inwardEditId, setInwardEditId] = useState<string | null>(null);
  const [inwardDateStr, setInwardDateStr] = useState(() => toDateInputValue(Date.now()));
  const [inwardLr, setInwardLr] = useState('');
  const [inwardMarka, setInwardMarka] = useState('');
  const [inwardThan, setInwardThan] = useState('');
  const [inwardNote, setInwardNote] = useState('');
  const [inwardDeleteConfirm, setInwardDeleteConfirm] = useState(false);
  const [inwardError, setInwardError] = useState<string | null>(null);

  // Add / Edit Outward (Challan) modal state
  const [outwardOpen, setOutwardOpen] = useState(false);
  const [outwardEditId, setOutwardEditId] = useState<string | null>(null);
  const [outwardOriginalMarka, setOutwardOriginalMarka] = useState('');
  const [outwardOriginalThan, setOutwardOriginalThan] = useState(0);
  const [outwardDateStr, setOutwardDateStr] = useState(() => toDateInputValue(Date.now()));
  const [outwardChallan, setOutwardChallan] = useState('');
  const [outwardMarka, setOutwardMarka] = useState('');
  const [outwardThan, setOutwardThan] = useState('');
  const [outwardNote, setOutwardNote] = useState('');
  const [outwardDeleteConfirm, setOutwardDeleteConfirm] = useState(false);
  const [outwardError, setOutwardError] = useState<string | null>(null);

  const [actionError, setActionError] = useState<string | null>(null);
  const [feedback, setFeedback] = useState<string | null>(null);

  const showToast = (msg: string) => {
    setFeedback(msg);
    window.setTimeout(() => setFeedback(null), 2800);
  };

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

  const runningBalanceByOutwardId = useMemo(() => {
    const sorted = [...filteredLedger].sort(
      (a, b) =>
        a.date - b.date ||
        (a.type === LedgerEntryType.INWARD ? 0 : 1) -
          (b.type === LedgerEntryType.INWARD ? 0 : 1) ||
        a.createdAt - b.createdAt,
    );
    const map = new Map<string, number>();
    let bal = 0;
    for (const entry of sorted) {
      if (entry.type === LedgerEntryType.INWARD) {
        bal += entry.than;
      } else {
        bal -= entry.than;
        map.set(entry.id, Math.max(0, bal));
      }
    }
    return map;
  }, [filteredLedger]);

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

  const { pending, percent, status } = computeLotMetrics(client.lotsSent, client.lotsProcessed);
  const isOverallNil = client.lotsSent > 0 && pending === 0;
  const strokeDashoffset = CIRCLE_CIRCUMFERENCE * (1 - percent / 100);

  const handleConfirmDelete = () => {
    setDeleteOpen(false);
    const result = onDelete();
    if (!result.ok) {
      setActionError(
        result.reason === 'VALIDATION' ? 'Unable to delete client.' : result.message,
      );
    }
  };

  const handleOpenInwardModal = (prefillMarka?: string) => {
    setInwardEditId(null);
    setInwardDateStr(toDateInputValue(Date.now()));
    setInwardLr('');
    setInwardMarka(prefillMarka ?? selectedMarkaFilter ?? qualityLots[0]?.qualityName ?? '');
    setInwardThan('');
    setInwardNote('');
    setInwardDeleteConfirm(false);
    setInwardError(null);
    setInwardOpen(true);
  };

  const handleOpenEditInwardModal = (entry: LedgerEntry) => {
    if (!isAdmin) return;
    setInwardEditId(entry.id);
    setInwardDateStr(toDateInputValue(entry.date));
    setInwardLr(entry.refNumber.trim());
    setInwardMarka(entry.marka);
    setInwardThan(String(entry.than));
    setInwardNote(entry.note ?? '');
    setInwardDeleteConfirm(false);
    setInwardError(null);
    setInwardOpen(true);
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
    const formattedLr = inwardLr.trim() || 'Opening stock';

    const payload = {
      entryDate: fromDateInputValue(inwardDateStr),
      lrNumber: formattedLr,
      marka: cleanMarka,
      than: parsedThan,
      note: inwardNote.trim() || null,
    };

    const result = inwardEditId
      ? onUpdateInwardEntry({ entryId: inwardEditId, ...payload })
      : onRecordInwardEntry(payload);

    if (result.ok) {
      setInwardOpen(false);
      setActionError(null);
      showToast(
        inwardEditId
          ? `Updated inward entry (${cleanMarka} · ${formatNumber(parsedThan)} Than).`
          : `Added +${formatNumber(parsedThan)} Than (${cleanMarka}) inward.`,
      );
    } else {
      setInwardError(result.message);
    }
  };

  const handleConfirmDeleteInward = () => {
    if (!inwardEditId) return;
    const result = onDeleteLedgerEntry(inwardEditId);
    if (result.ok) {
      setInwardOpen(false);
      setActionError(null);
      showToast('Inward entry removed from register.');
    } else {
      setInwardDeleteConfirm(false);
      setInwardError(result.message);
    }
  };

  const handleOpenOutwardModal = (prefillMarka?: string) => {
    setOutwardEditId(null);
    setOutwardOriginalMarka('');
    setOutwardOriginalThan(0);
    setOutwardDateStr(toDateInputValue(Date.now()));
    setOutwardChallan('');
    const defaultMarka =
      prefillMarka ??
      selectedMarkaFilter ??
      qualityLots.find((q) => Math.max(0, q.lotsSent - q.lotsProcessed) > 0)?.qualityName ??
      qualityLots[0]?.qualityName ??
      '';
    setOutwardMarka(defaultMarka);
    setOutwardThan('');
    setOutwardNote('');
    setOutwardDeleteConfirm(false);
    setOutwardError(null);
    setOutwardOpen(true);
  };

  const handleOpenEditOutwardModal = (entry: LedgerEntry) => {
    if (!isAdmin) return;
    setOutwardEditId(entry.id);
    setOutwardOriginalMarka(entry.marka);
    setOutwardOriginalThan(entry.than);
    setOutwardDateStr(toDateInputValue(entry.date));
    setOutwardChallan(entry.refNumber);
    setOutwardMarka(entry.marka);
    setOutwardThan(String(entry.than));
    setOutwardNote(entry.note ?? '');
    setOutwardDeleteConfirm(false);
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

    const payload = {
      entryDate: fromDateInputValue(outwardDateStr),
      challanNumber: cleanChallan,
      marka: cleanMarka,
      than: parsedThan,
      note: outwardNote.trim() || null,
    };

    const result = outwardEditId
      ? onUpdateOutwardEntry({ entryId: outwardEditId, ...payload })
      : onRecordOutwardEntry(payload);

    if (result.ok) {
      setOutwardOpen(false);
      setActionError(null);
      showToast(
        outwardEditId
          ? `Updated outward CH #${cleanChallan} (${cleanMarka} · ${formatNumber(parsedThan)} Than).`
          : `Dispatched ${formatNumber(parsedThan)} Than (${cleanMarka}, CH #${cleanChallan}).`,
      );
    } else {
      setOutwardError(result.message);
    }
  };

  const handleConfirmDeleteOutward = () => {
    if (!outwardEditId) return;
    const result = onDeleteLedgerEntry(outwardEditId);
    if (result.ok) {
      setOutwardOpen(false);
      setActionError(null);
      showToast('Outward challan removed from register.');
    } else {
      setOutwardDeleteConfirm(false);
      setOutwardError(result.message);
    }
  };

  const handleExportPdf = () => {
    if (!isAdmin) {
      setActionError('Admin login is required to download client confirmation PDF.');
      return;
    }
    const result = onExportConfirmationPdf();
    if (result.ok) {
      downloadPdfFile(result.pdfBytes, result.filename);
      setActionError(null);
      showToast(`Downloaded ${result.filename}`);
    } else {
      setActionError(result.message);
    }
  };

  return (
    <div className="relative h-full flex flex-col bg-light-surface dark:bg-dark-surface">
      {/* Top App Bar */}
      <header className="shrink-0 z-20 bg-light-primary dark:bg-dark-primary-container text-light-on-primary dark:text-dark-on-primary-container px-1.5 h-14 flex items-center justify-between gap-1 shadow-sm">
        <div className="flex items-center gap-1 min-w-0">
          <button
            type="button"
            onClick={onBack}
            aria-label="Back to client list"
            className="w-11 h-11 rounded-full inline-flex items-center justify-center hover:bg-white/15 transition-colors shrink-0"
          >
            <ArrowLeft className="w-5 h-5" aria-hidden="true" />
          </button>
          <h1 className="text-[17px] font-bold tracking-tight truncate">Client Detail</h1>
          {isAdmin && (
            <span className="ml-1 px-2 py-0.5 rounded-md bg-light-warning-container text-light-on-warning-container text-[11px] font-semibold shrink-0">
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
            {isDark ? (
              <Sun className="w-[18px] h-[18px]" aria-hidden="true" />
            ) : (
              <Moon className="w-[18px] h-[18px]" aria-hidden="true" />
            )}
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
                onClick={onEdit}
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

        {/* Aggregate Circular Progress Ring + 3 Stat Blocks */}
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
                {formatNumber(client.lotsProcessed)} / {formatNumber(client.lotsSent)}
              </span>
              <span className="text-xs font-semibold text-light-on-surface-variant dark:text-dark-on-surface-variant tabular-nums">
                {percent}% dispatched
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
                {formatNumber(client.lotsProcessed)}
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
              onClick={() => handleOpenInwardModal()}
              className="min-h-[46px] px-3 py-2.5 rounded-xl bg-light-primary dark:bg-dark-primary text-light-on-primary dark:text-dark-on-primary text-xs font-semibold inline-flex items-center justify-center gap-1.5 shadow-sm hover:opacity-95 active:scale-[0.98] transition-all"
            >
              <ArrowDownLeft className="w-4 h-4 shrink-0" aria-hidden="true" />
              <span>Inward (LR)</span>
            </button>
            <button
              type="button"
              onClick={() => handleOpenOutwardModal()}
              disabled={pending <= 0}
              className="min-h-[46px] px-3 py-2.5 rounded-xl bg-light-success/15 dark:bg-dark-success/20 text-light-success dark:text-dark-success border border-light-success/30 text-xs font-semibold inline-flex items-center justify-center gap-1.5 hover:bg-light-success/25 disabled:opacity-40 disabled:pointer-events-none active:scale-[0.98] transition-all"
            >
              <ArrowUpRight className="w-4 h-4 shrink-0" aria-hidden="true" />
              <span>Outward (CH)</span>
            </button>
          </section>
        )}

        {/* Two-Column Party Register (Khata) View: Inward (LR) | Outward (Challan) + BAL. */}
        <section className="flex flex-col gap-2">
          <div className="flex items-start justify-between gap-2">
            <div>
              <div className="flex items-center gap-1.5">
                <BookOpen
                  className="w-4 h-4 text-light-primary dark:text-dark-primary shrink-0"
                  aria-hidden="true"
                />
                <h3 className="text-sm font-semibold text-light-on-surface dark:text-dark-on-surface">
                  Party Register (Khata)
                </h3>
              </div>
              {isAdmin && (inwardLedgerRows.length > 0 || outwardLedgerRows.length > 0) && (
                <p className="text-[11px] text-light-on-surface-variant dark:text-dark-on-surface-variant mt-0.5">
                  Tap any L.R. or Challan row to edit or delete
                </p>
              )}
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
                  <div className="min-w-[600px] text-[11px] font-mono tabular-nums">
                    {/* Split Banners */}
                    <div className="grid grid-cols-[276px_324px] divide-x divide-white/30">
                      <div className="bg-light-primary dark:bg-dark-primary-container text-light-on-primary dark:text-dark-on-primary-container px-2.5 py-1.5 font-sans font-bold text-[10px] tracking-wide">
                        INWARD (L.R. / MAAL AAYA)
                      </div>
                      <div className="bg-[#0F4C5C] text-white px-2.5 py-1.5 font-sans font-bold text-[10px] tracking-wide">
                        OUTWARD (CHALLAN DISPATCH)
                      </div>
                    </div>

                    {/* Column Headers */}
                    <div className="grid grid-cols-[276px_324px] divide-x divide-light-primary/40 dark:divide-dark-primary/40 bg-light-surface-container-high dark:bg-dark-surface-container-high border-b border-light-outline-variant dark:border-dark-outline-variant font-sans font-bold text-[10px] text-light-on-surface-variant dark:text-dark-on-surface-variant">
                      <div className="grid grid-cols-[54px_1fr_54px_40px] gap-1 px-2 py-1.5">
                        <span>DATE</span>
                        <span>L.R. NO.</span>
                        <span>MARKA</span>
                        <span className="text-right">THAN</span>
                      </div>
                      <div className="grid grid-cols-[54px_1fr_52px_38px_42px] gap-1 px-2 py-1.5">
                        <span>DATE</span>
                        <span>CH. NO.</span>
                        <span>MARKA</span>
                        <span className="text-right">THAN</span>
                        <span className="text-right">BAL.</span>
                      </div>
                    </div>

                    {/* Paired Rows */}
                    <div className="divide-y divide-light-outline-variant/60 dark:divide-dark-outline-variant/60">
                      {Array.from(
                        { length: Math.max(inwardLedgerRows.length, outwardLedgerRows.length) },
                        (_, idx) => {
                          const inRow = inwardLedgerRows[idx];
                          const outRow = outwardLedgerRows[idx];
                          const outBal = outRow ? runningBalanceByOutwardId.get(outRow.id) ?? 0 : 0;
                          return (
                            <div
                              key={idx}
                              className={`grid grid-cols-[276px_324px] divide-x divide-light-primary/35 dark:divide-dark-primary/35 ${
                                idx % 2 === 1
                                  ? 'bg-light-surface-container-low/60 dark:bg-dark-surface-container/60'
                                  : ''
                              }`}
                            >
                              {inRow ? (
                                <button
                                  type="button"
                                  disabled={!isAdmin}
                                  onClick={() => isAdmin && handleOpenEditInwardModal(inRow)}
                                  aria-label={
                                    isAdmin
                                      ? `Edit inward ${inRow.refNumber} ${inRow.marka}`
                                      : undefined
                                  }
                                  className={`min-h-[44px] w-full text-left grid grid-cols-[54px_1fr_54px_40px] gap-1 px-2 py-2 items-center ${
                                    isAdmin
                                      ? 'hover:bg-light-primary/8 dark:hover:bg-dark-primary/10 cursor-pointer transition-colors'
                                      : 'cursor-default'
                                  }`}
                                >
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
                                </button>
                              ) : (
                                <div className="min-h-[44px] px-2 py-2">&nbsp;</div>
                              )}

                              {outRow ? (
                                <button
                                  type="button"
                                  disabled={!isAdmin}
                                  onClick={() => isAdmin && handleOpenEditOutwardModal(outRow)}
                                  aria-label={
                                    isAdmin
                                      ? `Edit outward CH ${outRow.refNumber} ${outRow.marka}`
                                      : undefined
                                  }
                                  className={`min-h-[44px] w-full text-left grid grid-cols-[54px_1fr_52px_38px_42px] gap-1 px-2 py-2 items-center ${
                                    isAdmin
                                      ? 'hover:bg-light-success/10 dark:hover:bg-dark-success/10 cursor-pointer transition-colors'
                                      : 'cursor-default'
                                  }`}
                                >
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
                                  <span
                                    className={`text-right font-bold ${
                                      outBal === 0
                                        ? 'text-light-success dark:text-dark-success'
                                        : 'text-light-warning dark:text-dark-warning'
                                    }`}
                                  >
                                    {outBal === 0 ? 'NIL' : formatNumber(outBal)}
                                  </span>
                                </button>
                              ) : (
                                <div className="min-h-[44px] px-2 py-2">&nbsp;</div>
                              )}
                            </div>
                          );
                        },
                      )}
                    </div>

                    {/* Totals Row */}
                    <div className="grid grid-cols-[276px_324px] divide-x divide-light-primary/40 dark:divide-dark-primary/40 bg-light-surface-container-high dark:bg-dark-surface-container-high border-t border-light-outline-variant dark:border-dark-outline-variant font-bold">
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

        {/* Marka / Quality-Wise Stock Summary (Derived strictly from Khata ledger) */}
        <section className="flex flex-col gap-2.5">
          <div className="flex items-center gap-1.5">
            <Layers
              className="w-4 h-4 text-light-primary dark:text-dark-primary shrink-0"
              aria-hidden="true"
            />
            <h3 className="text-sm font-semibold text-light-on-surface dark:text-dark-on-surface">
              Marka / Quality Stock ({qualityLots.length})
            </h3>
          </div>

          {qualityLots.length === 0 ? (
            <div className="rounded-xl bg-light-surface-container-lowest dark:bg-dark-surface-container-low border border-light-outline-variant dark:border-dark-outline-variant p-4 text-xs text-light-on-surface-variant dark:text-dark-on-surface-variant">
              No Marka stock recorded yet. Record an Inward (LR) entry above to open a Marka.
            </div>
          ) : (
            <div className="flex flex-col gap-3">
              {qualityLots.map((q) => {
                const qMetrics = computeLotMetrics(q.lotsSent, q.lotsProcessed);
                const qIsNil = q.lotsSent > 0 && qMetrics.pending === 0;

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
                        Inward{' '}
                        <strong className="text-light-primary dark:text-dark-primary">
                          {formatNumber(q.lotsSent)}
                        </strong>{' '}
                        · Outward{' '}
                        <strong className="text-light-success dark:text-dark-success">
                          {formatNumber(q.lotsProcessed)}
                        </strong>{' '}
                        · Bal{' '}
                        <strong
                          className={
                            qIsNil
                              ? 'text-light-success dark:text-dark-success'
                              : 'text-light-warning dark:text-dark-warning'
                          }
                        >
                          {qIsNil ? 'NIL' : formatNumber(qMetrics.pending)}
                        </strong>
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
                      <div className="grid grid-cols-2 gap-2 pt-0.5">
                        <button
                          type="button"
                          onClick={() => handleOpenInwardModal(q.qualityName)}
                          className="min-h-[44px] px-3 py-2 rounded-xl border border-light-outline-variant dark:border-dark-outline-variant bg-light-surface-container-low dark:bg-dark-surface-container text-light-primary dark:text-dark-primary text-xs font-semibold inline-flex items-center justify-center gap-1.5 hover:bg-light-primary-container/30 transition-colors"
                        >
                          <ArrowDownLeft className="w-3.5 h-3.5" aria-hidden="true" />
                          <span>Inward</span>
                        </button>
                        <button
                          type="button"
                          disabled={qMetrics.pending <= 0}
                          onClick={() => handleOpenOutwardModal(q.qualityName)}
                          className="min-h-[44px] px-3 py-2 rounded-xl bg-light-success/15 dark:bg-dark-success/20 text-light-success dark:text-dark-success border border-light-success/30 text-xs font-semibold inline-flex items-center justify-center gap-1.5 hover:bg-light-success/25 disabled:opacity-40 disabled:pointer-events-none transition-colors"
                        >
                          <ArrowUpRight className="w-3.5 h-3.5" aria-hidden="true" />
                          <span>Outward</span>
                        </button>
                      </div>
                    )}
                  </article>
                );
              })}
            </div>
          )}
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

      {/* Add / Edit Inward (LR) Entry Modal Dialog */}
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
              {inwardEditId ? 'Edit Inward (L.R.)' : 'Add Inward (L.R. / Maal Aaya)'}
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

            {inwardDeleteConfirm && (
              <div className="rounded-xl bg-light-error-container dark:bg-dark-error-container text-light-on-error-container dark:text-dark-on-error-container p-3 flex flex-col gap-2">
                <p className="text-xs font-semibold">
                  Delete this inward L.R. entry from the Party Register?
                </p>
                <div className="flex justify-end gap-2">
                  <button
                    type="button"
                    onClick={() => setInwardDeleteConfirm(false)}
                    className="min-h-[36px] px-3 rounded-lg text-xs font-semibold hover:bg-black/10"
                  >
                    Keep
                  </button>
                  <button
                    type="button"
                    onClick={handleConfirmDeleteInward}
                    className="min-h-[36px] px-3 rounded-lg bg-light-error dark:bg-dark-error text-white text-xs font-semibold"
                  >
                    Confirm Delete
                  </button>
                </div>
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
                className="min-h-[44px] w-full rounded-xl bg-light-surface-container-low dark:bg-dark-surface-container border border-light-outline dark:border-dark-outline px-3 py-2 text-sm font-mono tabular-nums text-light-on-surface dark:text-dark-on-surface focus:border-light-primary dark:focus:border-dark-primary focus:outline-none"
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
                placeholder="e.g. 389444 or Opening stock"
                className="min-h-[44px] w-full rounded-xl bg-light-surface-container-low dark:bg-dark-surface-container border border-light-outline dark:border-dark-outline px-3 py-2 text-sm font-mono text-light-on-surface dark:text-dark-on-surface focus:border-light-primary dark:focus:border-dark-primary focus:outline-none"
              />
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
                  className="min-h-[44px] w-full rounded-xl bg-light-surface-container-low dark:bg-dark-surface-container border border-light-outline dark:border-dark-outline px-3 py-2 text-sm text-light-on-surface dark:text-dark-on-surface focus:border-light-primary dark:focus:border-dark-primary focus:outline-none"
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
                  className="min-h-[44px] w-full rounded-xl bg-light-surface-container-low dark:bg-dark-surface-container border border-light-outline dark:border-dark-outline px-3 py-2 text-sm font-bold font-mono tabular-nums text-center text-light-on-surface dark:text-dark-on-surface focus:border-light-primary dark:focus:border-dark-primary focus:outline-none"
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
                className="min-h-[44px] w-full rounded-xl bg-light-surface-container-low dark:bg-dark-surface-container border border-light-outline dark:border-dark-outline px-3 py-2 text-sm text-light-on-surface dark:text-dark-on-surface focus:border-light-primary dark:focus:border-dark-primary focus:outline-none"
              />
            </label>

            <div className="flex items-center justify-between gap-2 pt-2">
              {inwardEditId && !inwardDeleteConfirm ? (
                <button
                  type="button"
                  onClick={() => setInwardDeleteConfirm(true)}
                  className="min-h-[44px] px-3 rounded-xl text-xs font-semibold text-light-error dark:text-dark-error hover:bg-light-error-container/50 inline-flex items-center gap-1"
                >
                  <Trash2 className="w-3.5 h-3.5" aria-hidden="true" />
                  <span>Delete</span>
                </button>
              ) : (
                <span />
              )}

              <div className="flex items-center gap-2">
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
                  {inwardEditId ? 'Save Changes' : 'Save Inward'}
                </button>
              </div>
            </div>
          </form>
        </div>
      )}

      {/* Add / Edit Outward (Challan) Entry Modal Dialog */}
      {isAdmin && outwardOpen && (() => {
        const selectedQ = qualityLots.find(
          (q) => q.qualityName.trim().toLowerCase() === outwardMarka.trim().toLowerCase(),
        );
        const baseAvail = selectedQ
          ? Math.max(0, selectedQ.lotsSent - selectedQ.lotsProcessed)
          : 0;
        const editOffset =
          outwardEditId &&
          selectedQ &&
          selectedQ.qualityName.trim().toLowerCase() === outwardOriginalMarka.trim().toLowerCase()
            ? outwardOriginalThan
            : 0;
        const availBal = baseAvail + editOffset;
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
                {outwardEditId ? 'Edit Outward (Challan)' : 'Add Outward (Challan Dispatch)'}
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

              {outwardDeleteConfirm && (
                <div className="rounded-xl bg-light-error-container dark:bg-dark-error-container text-light-on-error-container dark:text-dark-on-error-container p-3 flex flex-col gap-2">
                  <p className="text-xs font-semibold">
                    Delete this outward Challan from the Party Register?
                  </p>
                  <div className="flex justify-end gap-2">
                    <button
                      type="button"
                      onClick={() => setOutwardDeleteConfirm(false)}
                      className="min-h-[36px] px-3 rounded-lg text-xs font-semibold hover:bg-black/10"
                    >
                      Keep
                    </button>
                    <button
                      type="button"
                      onClick={handleConfirmDeleteOutward}
                      className="min-h-[36px] px-3 rounded-lg bg-light-error dark:bg-dark-error text-white text-xs font-semibold"
                    >
                      Confirm Delete
                    </button>
                  </div>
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
                  className="min-h-[44px] w-full rounded-xl bg-light-surface-container-low dark:bg-dark-surface-container border border-light-outline dark:border-dark-outline px-3 py-2 text-sm font-mono tabular-nums text-light-on-surface dark:text-dark-on-surface focus:border-light-primary dark:focus:border-dark-primary focus:outline-none"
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
                  className="min-h-[44px] w-full rounded-xl bg-light-surface-container-low dark:bg-dark-surface-container border border-light-outline dark:border-dark-outline px-3 py-2 text-sm font-mono text-light-on-surface dark:text-dark-on-surface focus:border-light-primary dark:focus:border-dark-primary focus:outline-none"
                />
              </label>

              <div className="flex flex-col gap-1.5">
                <span className="text-xs font-semibold text-light-on-surface dark:text-dark-on-surface">
                  Select Marka / Quality *
                </span>
                <div className="flex flex-wrap gap-1.5">
                  {qualityLots.map((q) => {
                    const bal =
                      Math.max(0, q.lotsSent - q.lotsProcessed) +
                      (outwardEditId &&
                      q.qualityName.trim().toLowerCase() ===
                        outwardOriginalMarka.trim().toLowerCase()
                        ? outwardOriginalThan
                        : 0);
                    const active =
                      outwardMarka.trim().toLowerCase() === q.qualityName.trim().toLowerCase();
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
                        {q.qualityName} ({q.lotsSent > 0 && bal === 0 ? 'NIL' : `${bal} Than`})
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
                  className="min-h-[44px] w-full rounded-xl bg-light-surface-container-low dark:bg-dark-surface-container border border-light-outline dark:border-dark-outline px-3 py-2 text-sm font-bold font-mono tabular-nums text-light-on-surface dark:text-dark-on-surface focus:border-light-primary dark:focus:border-dark-primary focus:outline-none"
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
                  className="min-h-[44px] w-full rounded-xl bg-light-surface-container-low dark:bg-dark-surface-container border border-light-outline dark:border-dark-outline px-3 py-2 text-sm text-light-on-surface dark:text-dark-on-surface focus:border-light-primary dark:focus:border-dark-primary focus:outline-none"
                />
              </label>

              <div className="flex items-center justify-between gap-2 pt-2">
                {outwardEditId && !outwardDeleteConfirm ? (
                  <button
                    type="button"
                    onClick={() => setOutwardDeleteConfirm(true)}
                    className="min-h-[44px] px-3 rounded-xl text-xs font-semibold text-light-error dark:text-dark-error hover:bg-light-error-container/50 inline-flex items-center gap-1"
                  >
                    <Trash2 className="w-3.5 h-3.5" aria-hidden="true" />
                    <span>Delete</span>
                  </button>
                ) : (
                  <span />
                )}

                <div className="flex items-center gap-2">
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
                    {outwardEditId ? 'Save Changes' : 'Save Outward'}
                  </button>
                </div>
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
