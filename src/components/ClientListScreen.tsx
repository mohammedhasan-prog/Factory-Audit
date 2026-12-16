import { useEffect, useMemo, useRef, useState } from 'react';
import {
  ArrowUpDown,
  Check,
  Download,
  Factory,
  FileDown,
  History,
  KeyRound,
  Lock,
  LogOut,
  Moon,
  MoreVertical,
  PackageOpen,
  Plus,
  Search,
  SearchX,
  Sun,
} from 'lucide-react';
import {
  CsvExportResult,
  PdfExportResult,
  observeClientSummary,
  observeClients,
} from '../domain/clientUseCases';
import {
  Client,
  SortOrder,
  getClientStatus,
  getCompletionPercent,
  getLotsPending,
} from '../types/models';
import { downloadPdfFile } from '../utils/clientConfirmationPdf';
import { downloadCsvFile, formatNumber, formatShortDate } from '../utils/format';
import { ClientStatusBadge, getStatusBarClass } from './StatusIndicator';

interface ClientListScreenProps {
  clients: Client[];
  isAdmin: boolean;
  isDark: boolean;
  onToggleTheme: () => void;
  onOpenClient: (id: string) => void;
  onOpenAddClient: () => void;
  onOpenAuditLog: () => void;
  onOpenAdminLogin: () => void;
  onOpenChangePin: () => void;
  onExportClientsCsv: () => CsvExportResult;
  onExportClientPdf: (clientId: string) => PdfExportResult;
  onLogout: () => void;
}

const SORT_OPTIONS: { value: SortOrder; label: string }[] = [
  { value: SortOrder.NAME, label: 'Name (A–Z)' },
  { value: SortOrder.NEWEST, label: 'Newest first' },
  { value: SortOrder.MOST_PENDING, label: 'Most pending first' },
];

const PAGE_CHUNK_SIZE = 50;
const SESSION_KEY_SEARCH = 'factory_audit_list_search_v1';
const SESSION_KEY_SORT = 'factory_audit_list_sort_v1';

function getSortShortLabel(sort: SortOrder): string {
  switch (sort) {
    case SortOrder.NAME:
      return 'Name';
    case SortOrder.NEWEST:
      return 'Newest';
    case SortOrder.MOST_PENDING:
      return 'Pending';
  }
}

export function ClientListScreen({
  clients,
  isAdmin,
  isDark,
  onToggleTheme,
  onOpenClient,
  onOpenAddClient,
  onOpenAuditLog,
  onOpenAdminLogin,
  onOpenChangePin,
  onExportClientsCsv,
  onExportClientPdf,
  onLogout,
}: ClientListScreenProps) {
  const [searchInput, setSearchInput] = useState(() => {
    try {
      return sessionStorage.getItem(SESSION_KEY_SEARCH) ?? '';
    } catch {
      return '';
    }
  });
  const [debouncedQuery, setDebouncedQuery] = useState(searchInput);
  const [sortOrder, setSortOrder] = useState<SortOrder>(() => {
    try {
      const saved = sessionStorage.getItem(SESSION_KEY_SORT);
      if (saved === SortOrder.NEWEST || saved === SortOrder.MOST_PENDING) return saved;
      return SortOrder.NAME;
    } catch {
      return SortOrder.NAME;
    }
  });
  const [sortMenuOpen, setSortMenuOpen] = useState(false);
  const [adminMenuOpen, setAdminMenuOpen] = useState(false);
  const [showLogoutConfirm, setShowLogoutConfirm] = useState(false);
  const [feedback, setFeedback] = useState<string | null>(null);
  const [visibleLimit, setVisibleLimit] = useState(PAGE_CHUNK_SIZE);

  const sortMenuRef = useRef<HTMLDivElement>(null);
  const adminMenuRef = useRef<HTMLDivElement>(null);
  const scrollContainerRef = useRef<HTMLElement>(null);
  const sentinelRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    try {
      sessionStorage.setItem(SESSION_KEY_SEARCH, searchInput);
    } catch {
      // Ignore storage errors
    }
    const timer = window.setTimeout(() => {
      setDebouncedQuery(searchInput);
      setVisibleLimit(PAGE_CHUNK_SIZE);
    }, 250);
    return () => window.clearTimeout(timer);
  }, [searchInput]);

  useEffect(() => {
    try {
      sessionStorage.setItem(SESSION_KEY_SORT, sortOrder);
    } catch {
      // Ignore storage errors
    }
  }, [sortOrder]);

  useEffect(() => {
    if (!sortMenuOpen && !adminMenuOpen) return;
    const onPointerDown = (e: MouseEvent) => {
      if (sortMenuOpen && sortMenuRef.current && !sortMenuRef.current.contains(e.target as Node)) {
        setSortMenuOpen(false);
      }
      if (
        adminMenuOpen &&
        adminMenuRef.current &&
        !adminMenuRef.current.contains(e.target as Node)
      ) {
        setAdminMenuOpen(false);
      }
    };
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        setSortMenuOpen(false);
        setAdminMenuOpen(false);
      }
    };
    window.addEventListener('mousedown', onPointerDown);
    window.addEventListener('keydown', onKeyDown);
    return () => {
      window.removeEventListener('mousedown', onPointerDown);
      window.removeEventListener('keydown', onKeyDown);
    };
  }, [sortMenuOpen, adminMenuOpen]);

  const summary = useMemo(() => observeClientSummary(clients), [clients]);
  const filteredClients = useMemo(
    () => observeClients(clients, debouncedQuery, sortOrder),
    [clients, debouncedQuery, sortOrder],
  );

  const displayedClients = useMemo(
    () => filteredClients.slice(0, visibleLimit),
    [filteredClients, visibleLimit],
  );
  const hasMoreToRender = displayedClients.length < filteredClients.length;

  useEffect(() => {
    if (!hasMoreToRender || !sentinelRef.current) return;
    const observer = new IntersectionObserver(
      (entries) => {
        if (entries[0]?.isIntersecting) {
          setVisibleLimit((prev) => Math.min(filteredClients.length, prev + PAGE_CHUNK_SIZE));
        }
      },
      { root: scrollContainerRef.current, rootMargin: '240px' },
    );
    observer.observe(sentinelRef.current);
    return () => observer.disconnect();
  }, [hasMoreToRender, filteredClients.length]);

  const handleSelectSort = (next: SortOrder) => {
    setSortOrder(next);
    setVisibleLimit(PAGE_CHUNK_SIZE);
    setSortMenuOpen(false);
  };

  const handleExportClients = () => {
    setAdminMenuOpen(false);
    const result = onExportClientsCsv();
    if (result.ok) {
      downloadCsvFile(result.csv, result.filename);
      setFeedback(`Exported ${formatNumber(result.rowCount)} client(s) to CSV.`);
    } else {
      setFeedback(result.message);
    }
    window.setTimeout(() => setFeedback(null), 3000);
  };

  const handleExportClientPdf = (client: Client) => {
    const result = onExportClientPdf(client.id);
    if (result.ok) {
      downloadPdfFile(result.pdfBytes, result.filename);
      setFeedback(`Downloaded confirmation PDF for ${client.firmName}.`);
    } else {
      setFeedback(result.message);
    }
    window.setTimeout(() => setFeedback(null), 3200);
  };

  return (
    <div className="relative h-full flex flex-col bg-light-surface dark:bg-dark-surface">
      {/* Android Material 3 Top App Bar */}
      <header className="shrink-0 z-20 bg-light-primary dark:bg-dark-primary-container text-light-on-primary dark:text-dark-on-primary-container px-3 h-14 flex items-center justify-between gap-2 shadow-sm">
        <div className="flex items-center gap-2 min-w-0">
          <Factory className="w-5 h-5 shrink-0" aria-hidden="true" />
          <h1 className="text-[17px] font-bold tracking-tight truncate">
            Factory Audit
          </h1>
          {isAdmin && (
            <span className="px-2 py-0.5 rounded-full bg-light-warning-container text-light-on-warning-container text-[11px] font-semibold whitespace-nowrap shrink-0">
              Admin
            </span>
          )}
        </div>

        <div className="flex items-center gap-0.5 shrink-0">
          <button
            type="button"
            onClick={onToggleTheme}
            aria-label={isDark ? 'Switch to light theme' : 'Switch to dark theme'}
            className="w-10 h-10 rounded-full inline-flex items-center justify-center hover:bg-white/15 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-white/80 transition-colors"
          >
            {isDark ? (
              <Sun className="w-[18px] h-[18px]" aria-hidden="true" />
            ) : (
              <Moon className="w-[18px] h-[18px]" aria-hidden="true" />
            )}
          </button>

          <button
            type="button"
            onClick={onOpenAuditLog}
            aria-label="Open Audit Log"
            title="Audit Log"
            className="w-10 h-10 rounded-full inline-flex items-center justify-center hover:bg-white/15 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-white/80 transition-colors"
          >
            <History className="w-[18px] h-[18px]" aria-hidden="true" />
          </button>

          {isAdmin ? (
            <div className="relative" ref={adminMenuRef}>
              <button
                type="button"
                onClick={() => setAdminMenuOpen((prev) => !prev)}
                aria-label="Admin menu"
                aria-haspopup="menu"
                aria-expanded={adminMenuOpen}
                className="w-10 h-10 rounded-full inline-flex items-center justify-center hover:bg-white/15 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-white/80 transition-colors"
              >
                <MoreVertical className="w-5 h-5" aria-hidden="true" />
              </button>

              {adminMenuOpen && (
                <div
                  role="menu"
                  className="absolute right-0 mt-1.5 w-52 rounded-xl bg-light-surface-container-lowest dark:bg-dark-surface-container-low border border-light-outline-variant dark:border-dark-outline-variant shadow-xl py-1 z-40 text-light-on-surface dark:text-dark-on-surface"
                >
                  <button
                    type="button"
                    role="menuitem"
                    onClick={handleExportClients}
                    className="w-full min-h-[44px] px-3.5 py-2 text-left text-sm flex items-center gap-2.5 hover:bg-light-surface-container-low dark:hover:bg-dark-surface-container transition-colors"
                  >
                    <Download className="w-4 h-4 shrink-0" aria-hidden="true" />
                    <span>Export Clients CSV</span>
                  </button>
                  <button
                    type="button"
                    role="menuitem"
                    onClick={() => {
                      setAdminMenuOpen(false);
                      onOpenChangePin();
                    }}
                    className="w-full min-h-[44px] px-3.5 py-2 text-left text-sm flex items-center gap-2.5 hover:bg-light-surface-container-low dark:hover:bg-dark-surface-container transition-colors"
                  >
                    <KeyRound className="w-4 h-4 shrink-0" aria-hidden="true" />
                    <span>Change PIN</span>
                  </button>
                  <div className="my-1 border-t border-light-outline-variant dark:border-dark-outline-variant" />
                  <button
                    type="button"
                    role="menuitem"
                    onClick={() => {
                      setAdminMenuOpen(false);
                      setShowLogoutConfirm(true);
                    }}
                    className="w-full min-h-[44px] px-3.5 py-2 text-left text-sm flex items-center gap-2.5 text-light-error dark:text-dark-error hover:bg-light-surface-container-low dark:hover:bg-dark-surface-container transition-colors"
                  >
                    <LogOut className="w-4 h-4 shrink-0" aria-hidden="true" />
                    <span>Logout</span>
                  </button>
                </div>
              )}
            </div>
          ) : (
            <button
              type="button"
              onClick={onOpenAdminLogin}
              aria-label="Admin Login"
              title="Admin Login"
              className="h-9 px-2.5 rounded-full bg-white/15 hover:bg-white/25 inline-flex items-center justify-center gap-1.5 text-xs font-semibold focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-white/80 transition-colors whitespace-nowrap shrink-0"
            >
              <Lock className="w-3.5 h-3.5 shrink-0" aria-hidden="true" />
              <span>Admin</span>
            </button>
          )}
        </div>
      </header>

      {/* Scrollable Android LazyColumn Content */}
      <main
        ref={scrollContainerRef}
        className={`flex-1 overflow-y-auto px-4 pt-4 flex flex-col gap-4 ${isAdmin ? 'pb-24' : 'pb-6'}`}
      >
        {/* 2x2 Summary Cards */}
        <section aria-label="Factory summary" className="grid grid-cols-2 gap-2.5">
          <article className="rounded-xl bg-light-surface-container-lowest dark:bg-dark-surface-container-low border border-light-outline-variant dark:border-dark-outline-variant p-3 flex flex-col justify-between gap-1">
            <span className="text-xs font-semibold text-light-on-surface-variant dark:text-dark-on-surface-variant">
              Total Parties
            </span>
            <span className="text-[22px] leading-7 font-bold text-light-on-surface dark:text-dark-on-surface font-mono tabular-nums">
              {formatNumber(summary.totalClients)}
            </span>
          </article>

          <article className="rounded-xl bg-light-surface-container-lowest dark:bg-dark-surface-container-low border border-light-outline-variant dark:border-dark-outline-variant p-3 flex flex-col justify-between gap-1">
            <span className="text-xs font-semibold text-light-on-surface-variant dark:text-dark-on-surface-variant">
              Inward Than
            </span>
            <span className="text-[22px] leading-7 font-bold text-light-primary dark:text-dark-primary font-mono tabular-nums">
              {formatNumber(summary.totalLotsSent)}
            </span>
          </article>

          <article className="rounded-xl bg-light-surface-container-lowest dark:bg-dark-surface-container-low border border-light-outline-variant dark:border-dark-outline-variant p-3 flex flex-col justify-between gap-1">
            <span className="text-xs font-semibold text-light-on-surface-variant dark:text-dark-on-surface-variant">
              Outward Than
            </span>
            <span className="text-[22px] leading-7 font-bold text-light-success dark:text-dark-success font-mono tabular-nums">
              {formatNumber(summary.totalLotsProcessed)}
            </span>
          </article>

          <article className="rounded-xl bg-light-surface-container-lowest dark:bg-dark-surface-container-low border border-light-outline-variant dark:border-dark-outline-variant p-3 flex flex-col justify-between gap-1">
            <span className="text-xs font-semibold text-light-on-surface-variant dark:text-dark-on-surface-variant">
              Balance Than
            </span>
            <span className="text-[22px] leading-7 font-bold text-light-warning dark:text-dark-warning font-mono tabular-nums">
              {formatNumber(summary.totalLotsPending)}
            </span>
          </article>
        </section>

        {/* Search Input + Sort Menu */}
        <section aria-label="Search and sort" className="flex items-center gap-2">
          <label className="relative flex-1 flex items-center">
            <span className="sr-only">Search clients</span>
            <Search
              className="w-4 h-4 absolute left-3.5 text-light-on-surface-variant dark:text-dark-on-surface-variant pointer-events-none"
              aria-hidden="true"
            />
            <input
              type="search"
              value={searchInput}
              onChange={(e) => setSearchInput(e.target.value)}
              placeholder="Search firm, contact, or LR..."
              className="min-h-[48px] w-full rounded-full bg-light-surface-container-lowest dark:bg-dark-surface-container-low border border-light-outline-variant dark:border-dark-outline-variant pl-10 pr-3.5 py-2 text-sm text-light-on-surface dark:text-dark-on-surface placeholder:text-light-on-surface-variant dark:placeholder:text-dark-on-surface-variant focus:border-light-primary dark:focus:border-dark-primary focus:ring-2 focus:ring-light-primary-container dark:focus:ring-dark-primary-container focus:outline-none"
            />
          </label>

          <div className="relative shrink-0" ref={sortMenuRef}>
            <button
              type="button"
              onClick={() => setSortMenuOpen((prev) => !prev)}
              aria-haspopup="menu"
              aria-expanded={sortMenuOpen}
              className="min-h-[48px] px-3.5 py-2 rounded-full bg-light-surface-container-lowest dark:bg-dark-surface-container-high border border-light-outline-variant dark:border-dark-outline-variant text-light-on-surface dark:text-dark-on-surface text-xs font-semibold inline-flex items-center gap-1.5 hover:bg-light-surface-container-low dark:hover:bg-dark-surface-container transition-colors whitespace-nowrap"
            >
              <ArrowUpDown
                className="w-3.5 h-3.5 text-light-primary dark:text-dark-primary shrink-0"
                aria-hidden="true"
              />
              <span>{getSortShortLabel(sortOrder)}</span>
            </button>

            {sortMenuOpen && (
              <div
                role="menu"
                className="absolute right-0 mt-1.5 w-48 rounded-xl bg-light-surface-container-lowest dark:bg-dark-surface-container-low border border-light-outline-variant dark:border-dark-outline-variant shadow-xl py-1 z-30"
              >
                {SORT_OPTIONS.map((option) => {
                  const selected = option.value === sortOrder;
                  return (
                    <button
                      key={option.value}
                      type="button"
                      role="menuitemradio"
                      aria-checked={selected}
                      onClick={() => handleSelectSort(option.value)}
                      className={`w-full min-h-[44px] px-3.5 py-2 text-left text-sm flex items-center justify-between gap-2 transition-colors ${
                        selected
                          ? 'bg-light-primary-container/60 dark:bg-dark-primary-container/60 text-light-primary dark:text-dark-primary font-semibold'
                          : 'text-light-on-surface dark:text-dark-on-surface hover:bg-light-surface-container-low dark:hover:bg-dark-surface-container'
                      }`}
                    >
                      <span>{option.label}</span>
                      {selected && <Check className="w-4 h-4 shrink-0" aria-hidden="true" />}
                    </button>
                  );
                })}
              </div>
            )}
          </div>
        </section>

        {/* Single-Column Mobile Client List / Empty / No-Results */}
        {clients.length === 0 ? (
          <section className="rounded-xl bg-light-surface-container-lowest dark:bg-dark-surface-container-low border border-light-outline-variant dark:border-dark-outline-variant p-6 flex flex-col items-center text-center gap-3">
            <div className="w-12 h-12 rounded-full bg-light-primary-container dark:bg-dark-primary-container text-light-on-primary-container dark:text-dark-on-primary-container flex items-center justify-center">
              <PackageOpen className="w-6 h-6" aria-hidden="true" />
            </div>
            <div className="flex flex-col gap-1">
              <h2 className="text-base font-semibold text-light-on-surface dark:text-dark-on-surface">
                No clients yet
              </h2>
              <p className="text-sm text-light-on-surface-variant dark:text-dark-on-surface-variant">
                Add your first factory client to start tracking lots sent and processed.
              </p>
            </div>
            {isAdmin && (
              <button
                type="button"
                onClick={onOpenAddClient}
                className="min-h-[48px] px-5 py-2.5 rounded-xl bg-light-primary dark:bg-dark-primary text-light-on-primary dark:text-dark-on-primary text-sm font-semibold inline-flex items-center gap-1.5"
              >
                <Plus className="w-4 h-4" aria-hidden="true" />
                <span>Add client</span>
              </button>
            )}
          </section>
        ) : filteredClients.length === 0 ? (
          <section className="rounded-xl bg-light-surface-container-lowest dark:bg-dark-surface-container-low border border-light-outline-variant dark:border-dark-outline-variant p-6 flex flex-col items-center text-center gap-3">
            <div className="w-12 h-12 rounded-full bg-light-surface-container-high dark:bg-dark-surface-container-high text-light-on-surface-variant dark:text-dark-on-surface-variant flex items-center justify-center">
              <SearchX className="w-6 h-6" aria-hidden="true" />
            </div>
            <div className="flex flex-col gap-1">
              <h2 className="text-base font-semibold text-light-on-surface dark:text-dark-on-surface">
                No matching clients
              </h2>
              <p className="text-sm text-light-on-surface-variant dark:text-dark-on-surface-variant">
                No firms or contacts matched &ldquo;{searchInput.trim()}&rdquo;.
              </p>
            </div>
            <button
              type="button"
              onClick={() => {
                setSearchInput('');
                setDebouncedQuery('');
              }}
              className="min-h-[48px] px-5 py-2 rounded-full bg-light-surface-container-lowest dark:bg-dark-surface-container-high border border-light-outline-variant dark:border-dark-outline-variant text-light-primary dark:text-dark-primary text-sm font-semibold"
            >
              Clear search
            </button>
          </section>
        ) : (
          <section aria-label="Clients" className="flex flex-col gap-3">
            {displayedClients.map((client) => {
              const status = getClientStatus(client);
              const pending = getLotsPending(client);
              const percent = getCompletionPercent(client);

              return (
                <article
                  key={client.id}
                  className="w-full rounded-xl bg-light-surface-container-lowest dark:bg-dark-surface-container-low border border-light-outline-variant dark:border-dark-outline-variant p-4 hover:bg-light-surface-container-low dark:hover:bg-dark-surface-container transition-colors flex flex-col gap-2.5"
                >
                  <button
                    type="button"
                    onClick={() => onOpenClient(client.id)}
                    className="text-left w-full flex flex-col gap-2 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-light-primary dark:focus-visible:ring-dark-primary rounded-lg"
                  >
                    <div className="flex items-start justify-between gap-2">
                      <div className="flex flex-col gap-0.5 min-w-0">
                        <h2 className="text-[15px] font-semibold text-light-on-surface dark:text-dark-on-surface truncate">
                          {client.firmName}
                        </h2>
                        <p className="text-xs text-light-on-surface-variant dark:text-dark-on-surface-variant truncate">
                          {client.personName} ·{' '}
                          <span className="tabular-nums">{formatShortDate(client.createdAt)}</span>
                          {client.lrNumber ? (
                            <span className="font-mono text-light-primary dark:text-dark-primary">
                              {' '}
                              · LR {client.lrNumber}
                            </span>
                          ) : null}
                        </p>
                      </div>
                      <ClientStatusBadge status={status} />
                    </div>
                  </button>

                  <div className="flex items-center justify-between gap-2">
                    <button
                      type="button"
                      onClick={() => onOpenClient(client.id)}
                      className="text-left flex-1 min-w-0 text-[13px] font-semibold text-light-on-surface dark:text-dark-on-surface font-mono tabular-nums"
                    >
                      Inward {formatNumber(client.lotsSent)} · Outward{' '}
                      {formatNumber(client.lotsProcessed)} · Bal{' '}
                      {client.lotsSent > 0 && pending === 0 ? 'NIL' : formatNumber(pending)}
                    </button>
                    {isAdmin && (
                      <button
                        type="button"
                        onClick={() => handleExportClientPdf(client)}
                        aria-label={`Download confirmation PDF for ${client.firmName}`}
                        title="Download confirmation PDF"
                        className="w-10 h-10 rounded-full shrink-0 inline-flex items-center justify-center text-light-primary dark:text-dark-primary hover:bg-light-primary-container/60 dark:hover:bg-dark-primary-container/60 transition-colors"
                      >
                        <FileDown className="w-[18px] h-[18px]" aria-hidden="true" />
                      </button>
                    )}
                  </div>

                  {client.qualityLots && client.qualityLots.length > 0 && (
                    <button
                      type="button"
                      onClick={() => onOpenClient(client.id)}
                      className="text-left text-[11px] font-medium text-light-on-surface-variant dark:text-dark-on-surface-variant font-mono tabular-nums truncate"
                    >
                      {client.qualityLots
                        .slice(0, 3)
                        .map((q) => {
                          const qBal = Math.max(0, q.lotsSent - q.lotsProcessed);
                          const balLabel = q.lotsSent > 0 && qBal === 0 ? 'NIL' : `${formatNumber(qBal)} Than`;
                          return `${q.qualityName}: ${formatNumber(q.lotsProcessed)}/${formatNumber(q.lotsSent)} (${balLabel})`;
                        })
                        .join(' · ')}
                      {client.qualityLots.length > 3
                        ? ` · +${client.qualityLots.length - 3} more`
                        : ''}
                    </button>
                  )}

                  <button
                    type="button"
                    onClick={() => onOpenClient(client.id)}
                    aria-label={`Open ${client.firmName} progress details`}
                    className="w-full h-2 rounded-full bg-light-surface-container-high dark:bg-dark-surface-container-highest overflow-hidden"
                  >
                    <div
                      className={`h-full rounded-full transition-all duration-200 ${getStatusBarClass(status)}`}
                      style={{ width: `${percent}%` }}
                    />
                  </button>
                </article>
              );
            })}

            {hasMoreToRender && (
              <div
                ref={sentinelRef}
                className="py-3 text-center text-xs text-light-on-surface-variant dark:text-dark-on-surface-variant font-mono tabular-nums"
              >
                Showing {formatNumber(displayedClients.length)} of{' '}
                {formatNumber(filteredClients.length)} clients…
              </div>
            )}
          </section>
        )}
      </main>

      {/* Android Material 3 Extended FAB pinned inside app frame */}
      {isAdmin && (
        <div className="absolute bottom-4 right-4 z-30">
          <button
            type="button"
            onClick={onOpenAddClient}
            className="min-h-[52px] px-4 py-3 rounded-2xl bg-light-primary dark:bg-dark-primary text-light-on-primary dark:text-dark-on-primary text-sm font-semibold inline-flex items-center justify-center gap-2 shadow-lg hover:opacity-95 active:scale-95 transition-transform whitespace-nowrap"
          >
            <Plus className="w-5 h-5" aria-hidden="true" />
            <span>Add client</span>
          </button>
        </div>
      )}

      {/* Logout Confirmation Dialog (framed inside mobile viewport) */}
      {showLogoutConfirm && (
        <div
          role="dialog"
          aria-modal="true"
          aria-labelledby="logout-dialog-title"
          className="absolute inset-0 z-50 bg-black/50 flex items-center justify-center p-5"
        >
          <div className="w-full max-w-[320px] rounded-2xl bg-light-surface-container-lowest dark:bg-dark-surface-container-low border border-light-outline-variant dark:border-dark-outline-variant p-5 shadow-2xl flex flex-col gap-3">
            <div className="w-10 h-10 rounded-full bg-light-primary-container dark:bg-dark-primary-container text-light-on-primary-container dark:text-dark-on-primary-container flex items-center justify-center">
              <LogOut className="w-5 h-5" aria-hidden="true" />
            </div>
            <h2
              id="logout-dialog-title"
              className="text-base font-bold text-light-on-surface dark:text-dark-on-surface"
            >
              Log out of Admin mode?
            </h2>
            <p className="text-xs text-light-on-surface-variant dark:text-dark-on-surface-variant leading-relaxed">
              You will return to read-only viewer mode. You can log back in anytime with your admin
              PIN.
            </p>
            <div className="flex items-center justify-end gap-2 pt-2">
              <button
                type="button"
                onClick={() => setShowLogoutConfirm(false)}
                className="min-h-[44px] px-4 rounded-xl text-xs font-semibold text-light-on-surface dark:text-dark-on-surface hover:bg-light-surface-container-low dark:hover:bg-dark-surface-container"
              >
                Cancel
              </button>
              <button
                type="button"
                onClick={() => {
                  setShowLogoutConfirm(false);
                  onLogout();
                }}
                className="min-h-[44px] px-4 rounded-xl bg-light-primary dark:bg-dark-primary text-light-on-primary dark:text-dark-on-primary text-xs font-semibold"
              >
                Logout
              </button>
            </div>
          </div>
        </div>
      )}

      {feedback && (
        <div
          role="status"
          className="absolute bottom-20 left-4 right-4 z-40 rounded-xl bg-light-inverse-surface dark:bg-dark-inverse-surface text-light-inverse-on-surface dark:text-dark-inverse-on-surface px-4 py-3 text-xs font-semibold shadow-lg"
        >
          {feedback}
        </div>
      )}
    </div>
  );
}
