import { useMemo, useState } from 'react';
import { ArrowLeft, Download, FileSpreadsheet, Lock, X } from 'lucide-react';
import { CsvExportResult } from '../domain/clientUseCases';
import { AuditAction, AuditLog } from '../types/models';
import {
  downloadCsvFile,
  formatAuditSummary,
  formatDateTime,
  getActionLabel,
} from '../utils/format';
import { AuditActionText } from './StatusIndicator';

interface AuditLogScreenProps {
  auditLogs: AuditLog[];
  isAdmin: boolean;
  onExportCsv: (filteredLogs: AuditLog[]) => CsvExportResult;
  onBack: () => void;
}

type DateRangeFilter = 'ALL' | 'TODAY' | '7D' | '30D' | 'CUSTOM';

const ALL_ACTIONS: AuditAction[] = [
  AuditAction.LOTS_PROCESSED_CHANGED,
  AuditAction.LOTS_SENT_CHANGED,
  AuditAction.CLIENT_CREATED,
  AuditAction.CLIENT_EDITED,
  AuditAction.CLIENT_DELETED,
];

const PAGE_SIZE = 30;

export function AuditLogScreen({
  auditLogs,
  isAdmin,
  onExportCsv,
  onBack,
}: AuditLogScreenProps) {
  const [selectedClient, setSelectedClient] = useState<string>('ALL');
  const [selectedAction, setSelectedAction] = useState<string>('ALL');
  const [dateRange, setDateRange] = useState<DateRangeFilter>('ALL');
  const [customStart, setCustomStart] = useState<string>('');
  const [customEnd, setCustomEnd] = useState<string>('');
  const [visibleCount, setVisibleCount] = useState<number>(PAGE_SIZE);
  const [feedback, setFeedback] = useState<string | null>(null);

  const clientNames = useMemo(() => {
    const unique = new Set(auditLogs.map((l) => l.clientName));
    return Array.from(unique).sort((a, b) => a.localeCompare(b));
  }, [auditLogs]);

  const filteredLogs = useMemo(() => {
    const now = Date.now();
    const startOfToday = new Date();
    startOfToday.setHours(0, 0, 0, 0);

    const customStartMs = customStart ? new Date(`${customStart}T00:00:00`).getTime() : null;
    const customEndMs = customEnd ? new Date(`${customEnd}T23:59:59.999`).getTime() : null;

    return auditLogs.filter((log) => {
      if (selectedClient !== 'ALL' && log.clientName !== selectedClient) return false;
      if (selectedAction !== 'ALL' && log.action !== selectedAction) return false;

      if (dateRange === 'TODAY' && log.timestamp < startOfToday.getTime()) return false;
      if (dateRange === '7D' && log.timestamp < now - 7 * 24 * 60 * 60 * 1000) return false;
      if (dateRange === '30D' && log.timestamp < now - 30 * 24 * 60 * 60 * 1000) return false;
      if (dateRange === 'CUSTOM') {
        if (customStartMs !== null && !Number.isNaN(customStartMs) && log.timestamp < customStartMs) {
          return false;
        }
        if (customEndMs !== null && !Number.isNaN(customEndMs) && log.timestamp > customEndMs) {
          return false;
        }
      }
      return true;
    });
  }, [auditLogs, customEnd, customStart, dateRange, selectedAction, selectedClient]);

  const pagedLogs = useMemo(
    () => filteredLogs.slice(0, visibleCount),
    [filteredLogs, visibleCount],
  );
  const hasMore = pagedLogs.length < filteredLogs.length;

  const hasActiveFilters =
    selectedClient !== 'ALL' || selectedAction !== 'ALL' || dateRange !== 'ALL';

  const clearAllFilters = () => {
    setSelectedClient('ALL');
    setSelectedAction('ALL');
    setDateRange('ALL');
    setCustomStart('');
    setCustomEnd('');
    setVisibleCount(PAGE_SIZE);
  };

  const handleExportCsv = () => {
    const result = onExportCsv(filteredLogs);
    if (result.ok) {
      downloadCsvFile(result.csv, result.filename);
      setFeedback(`Exported ${result.rowCount.toLocaleString()} audit row(s) to CSV.`);
    } else {
      setFeedback(result.message);
    }
    window.setTimeout(() => setFeedback(null), 3000);
  };

  const dateChipLabel = (() => {
    if (dateRange === 'TODAY') return 'Today';
    if (dateRange === '7D') return 'Last 7 days';
    if (dateRange === '30D') return 'Last 30 days';
    if (dateRange === 'CUSTOM') {
      if (customStart && customEnd) return `${customStart} – ${customEnd}`;
      if (customStart) return `From ${customStart}`;
      if (customEnd) return `Until ${customEnd}`;
      return 'Custom range';
    }
    return '';
  })();

  return (
    <div className="relative h-full flex flex-col bg-light-surface dark:bg-dark-surface">
      <header className="shrink-0 z-20 bg-light-primary dark:bg-dark-primary-container text-light-on-primary dark:text-dark-on-primary-container shadow-sm">
        <div className="px-2 h-14 flex items-center justify-between gap-2">
          <div className="flex items-center gap-1 min-w-0">
            <button
              type="button"
              onClick={onBack}
              aria-label="Back to client list"
              className="w-12 h-12 rounded-full inline-flex items-center justify-center hover:bg-white/15 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-white/80 transition-colors shrink-0"
            >
              <ArrowLeft className="w-5 h-5" aria-hidden="true" />
            </button>
            <div className="min-w-0">
              <h1 className="text-base font-bold tracking-tight truncate leading-tight">
                Audit Log
              </h1>
              <p className="text-[11px] opacity-85 truncate leading-tight">
                Read-only system trail
              </p>
            </div>
          </div>

          {isAdmin && (
            <button
              type="button"
              disabled={filteredLogs.length === 0}
              onClick={handleExportCsv}
              aria-label="Export filtered audit log CSV"
              className="mr-1 min-h-[40px] px-3 rounded-full bg-white/15 hover:bg-white/25 disabled:opacity-40 text-xs font-semibold inline-flex items-center gap-1.5 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-white/80 transition-colors whitespace-nowrap shrink-0"
            >
              <Download className="w-3.5 h-3.5 shrink-0" aria-hidden="true" />
              <span>Export CSV</span>
            </button>
          )}
        </div>
      </header>

      <main className="flex-1 overflow-y-auto px-4 py-4 flex flex-col gap-3">
        {/* Combinable Filter Controls */}
        <section aria-label="Audit filters" className="flex flex-col gap-2">
          <div className="flex flex-wrap items-center gap-2">
            <select
              aria-label="Filter by client"
              value={selectedClient}
              onChange={(e) => {
                setSelectedClient(e.target.value);
                setVisibleCount(PAGE_SIZE);
              }}
              className="min-h-[44px] flex-1 min-w-[120px] rounded-xl bg-light-surface-container-lowest dark:bg-dark-surface-container-low border border-light-outline-variant dark:border-dark-outline-variant px-2.5 py-2 text-xs font-semibold text-light-on-surface dark:text-dark-on-surface focus:border-light-primary dark:focus:border-dark-primary focus:outline-none"
            >
              <option value="ALL">Client: All</option>
              {clientNames.map((name) => (
                <option key={name} value={name}>
                  {name}
                </option>
              ))}
            </select>

            <select
              aria-label="Filter by action type"
              value={selectedAction}
              onChange={(e) => {
                setSelectedAction(e.target.value);
                setVisibleCount(PAGE_SIZE);
              }}
              className="min-h-[44px] flex-1 min-w-[120px] rounded-xl bg-light-surface-container-lowest dark:bg-dark-surface-container-low border border-light-outline-variant dark:border-dark-outline-variant px-2.5 py-2 text-xs font-semibold text-light-on-surface dark:text-dark-on-surface focus:border-light-primary dark:focus:border-dark-primary focus:outline-none"
            >
              <option value="ALL">Action: All</option>
              {ALL_ACTIONS.map((act) => (
                <option key={act} value={act}>
                  {getActionLabel(act)}
                </option>
              ))}
            </select>

            <select
              aria-label="Filter by date range"
              value={dateRange}
              onChange={(e) => {
                setDateRange(e.target.value as DateRangeFilter);
                setVisibleCount(PAGE_SIZE);
              }}
              className="min-h-[44px] rounded-xl bg-light-surface-container-lowest dark:bg-dark-surface-container-low border border-light-outline-variant dark:border-dark-outline-variant px-2.5 py-2 text-xs font-semibold text-light-on-surface dark:text-dark-on-surface focus:border-light-primary dark:focus:border-dark-primary focus:outline-none"
            >
              <option value="ALL">Date: All</option>
              <option value="TODAY">Today</option>
              <option value="7D">Last 7 days</option>
              <option value="30D">Last 30 days</option>
              <option value="CUSTOM">Custom range</option>
            </select>
          </div>

          {dateRange === 'CUSTOM' && (
            <div className="grid grid-cols-2 gap-2">
              <label className="flex flex-col gap-1">
                <span className="text-[11px] font-semibold text-light-on-surface-variant dark:text-dark-on-surface-variant">
                  From
                </span>
                <input
                  type="date"
                  value={customStart}
                  onChange={(e) => setCustomStart(e.target.value)}
                  className="min-h-[40px] rounded-xl bg-light-surface-container-lowest dark:bg-dark-surface-container-low border border-light-outline-variant dark:border-dark-outline-variant px-2.5 text-xs text-light-on-surface dark:text-dark-on-surface"
                />
              </label>
              <label className="flex flex-col gap-1">
                <span className="text-[11px] font-semibold text-light-on-surface-variant dark:text-dark-on-surface-variant">
                  To
                </span>
                <input
                  type="date"
                  value={customEnd}
                  onChange={(e) => setCustomEnd(e.target.value)}
                  className="min-h-[40px] rounded-xl bg-light-surface-container-lowest dark:bg-dark-surface-container-low border border-light-outline-variant dark:border-dark-outline-variant px-2.5 text-xs text-light-on-surface dark:text-dark-on-surface"
                />
              </label>
            </div>
          )}

          {/* Active Filter Chips + Clear All */}
          {hasActiveFilters && (
            <div className="flex flex-wrap items-center gap-1.5 pt-0.5">
              {selectedClient !== 'ALL' && (
                <button
                  type="button"
                  onClick={() => setSelectedClient('ALL')}
                  aria-label={`Remove client filter ${selectedClient}`}
                  className="min-h-[32px] px-2.5 rounded-lg bg-light-primary-container dark:bg-dark-primary-container text-light-on-primary-container dark:text-dark-on-primary-container text-xs font-semibold inline-flex items-center gap-1"
                >
                  <span className="truncate max-w-[140px]">Client: {selectedClient}</span>
                  <X className="w-3.5 h-3.5 shrink-0" aria-hidden="true" />
                </button>
              )}
              {selectedAction !== 'ALL' && (
                <button
                  type="button"
                  onClick={() => setSelectedAction('ALL')}
                  aria-label="Remove action filter"
                  className="min-h-[32px] px-2.5 rounded-lg bg-light-primary-container dark:bg-dark-primary-container text-light-on-primary-container dark:text-dark-on-primary-container text-xs font-semibold inline-flex items-center gap-1"
                >
                  <span>{getActionLabel(selectedAction as AuditAction)}</span>
                  <X className="w-3.5 h-3.5 shrink-0" aria-hidden="true" />
                </button>
              )}
              {dateRange !== 'ALL' && (
                <button
                  type="button"
                  onClick={() => {
                    setDateRange('ALL');
                    setCustomStart('');
                    setCustomEnd('');
                  }}
                  aria-label="Remove date range filter"
                  className="min-h-[32px] px-2.5 rounded-lg bg-light-primary-container dark:bg-dark-primary-container text-light-on-primary-container dark:text-dark-on-primary-container text-xs font-semibold inline-flex items-center gap-1"
                >
                  <span>{dateChipLabel}</span>
                  <X className="w-3.5 h-3.5 shrink-0" aria-hidden="true" />
                </button>
              )}
              <button
                type="button"
                onClick={clearAllFilters}
                className="min-h-[32px] px-2 text-xs font-semibold text-light-primary dark:text-dark-primary hover:underline"
              >
                Clear all
              </button>
            </div>
          )}
        </section>

        {/* Read-only Guarantee Notice */}
        <div className="flex items-center gap-1.5 text-[11px] text-light-on-surface-variant dark:text-dark-on-surface-variant">
          <Lock className="w-3.5 h-3.5 shrink-0" aria-hidden="true" />
          <span>Immutable log — includes records from deleted clients</span>
        </div>

        {/* Read-only Paged Timeline List */}
        {filteredLogs.length === 0 ? (
          <section className="rounded-xl bg-light-surface-container-lowest dark:bg-dark-surface-container-low border border-light-outline-variant dark:border-dark-outline-variant p-6 flex flex-col items-center text-center gap-2.5">
            <div className="w-11 h-11 rounded-full bg-light-surface-container-high dark:bg-dark-surface-container-high text-light-on-surface-variant dark:text-dark-on-surface-variant flex items-center justify-center">
              <FileSpreadsheet className="w-5 h-5" aria-hidden="true" />
            </div>
            <h2 className="text-sm font-semibold text-light-on-surface dark:text-dark-on-surface">
              {hasActiveFilters ? 'No matching audit records' : 'No audit activity yet'}
            </h2>
            <p className="text-xs text-light-on-surface-variant dark:text-dark-on-surface-variant">
              {hasActiveFilters
                ? 'Adjust your client, action type, or date filter to view logged changes.'
                : 'Creating clients, editing records, or updating lot counts will appear here.'}
            </p>
            {hasActiveFilters && (
              <button
                type="button"
                onClick={clearAllFilters}
                className="min-h-[40px] px-4 rounded-xl border border-light-outline-variant dark:border-dark-outline-variant text-xs font-semibold text-light-primary dark:text-dark-primary"
              >
                Clear all filters
              </button>
            )}
          </section>
        ) : (
          <section aria-label="Audit timeline" className="flex flex-col gap-2.5 pb-4">
            {pagedLogs.map((log) => (
              <article
                key={log.id}
                className="rounded-xl bg-light-surface-container-lowest dark:bg-dark-surface-container-low border border-light-outline-variant dark:border-dark-outline-variant p-3.5 flex flex-col gap-1"
              >
                <div className="flex items-center justify-between gap-2">
                  <span className="text-sm font-semibold text-light-on-surface dark:text-dark-on-surface truncate">
                    {log.clientName}
                  </span>
                  <AuditActionText action={log.action} />
                </div>

                <p className="text-xs font-semibold text-light-on-surface dark:text-dark-on-surface font-mono tabular-nums">
                  {formatAuditSummary(log)}
                </p>

                {log.note && (
                  <p className="text-xs text-light-on-surface-variant dark:text-dark-on-surface-variant">
                    Note: {log.note}
                  </p>
                )}

                <p className="text-[11px] text-light-on-surface-variant dark:text-dark-on-surface-variant font-mono tabular-nums pt-0.5">
                  {formatDateTime(log.timestamp)}
                </p>
              </article>
            ))}

            {hasMore && (
              <button
                type="button"
                onClick={() => setVisibleCount((prev) => prev + PAGE_SIZE)}
                className="min-h-[44px] w-full rounded-xl border border-light-outline-variant dark:border-dark-outline-variant bg-light-surface-container-lowest dark:bg-dark-surface-container-low text-xs font-semibold text-light-primary dark:text-dark-primary hover:bg-light-surface-container-low dark:hover:bg-dark-surface-container transition-colors"
              >
                Load more ({(filteredLogs.length - pagedLogs.length).toLocaleString()} remaining)
              </button>
            )}
          </section>
        )}
      </main>

      {feedback && (
        <div
          role="status"
          className="absolute bottom-4 left-4 right-4 z-30 rounded-xl bg-light-inverse-surface dark:bg-dark-inverse-surface text-light-inverse-on-surface dark:text-dark-inverse-on-surface px-4 py-3 text-xs font-semibold shadow-lg"
        >
          {feedback}
        </div>
      )}
    </div>
  );
}
