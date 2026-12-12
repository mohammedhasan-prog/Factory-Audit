import { FormEvent, useMemo, useState } from 'react';
import { AlertCircle, ArrowLeft, Calendar, Layers, Plus, Trash2, Truck } from 'lucide-react';
import {
  ClientMutationResult,
  ClientValidationErrors,
  QualityLotDraft,
} from '../domain/clientUseCases';
import { Client } from '../types/models';
import { formatNumber, fromDateInputValue, toDateInputValue } from '../utils/format';

interface ClientFormScreenProps {
  existingClient?: Client;
  onCancel: () => void;
  onCreate: (data: {
    firmName: string;
    personName: string;
    lrNumber: string;
    createdAt: number;
    qualityLots: Array<{ qualityName: string; lotsSentRaw: string; lrNumber?: string }>;
  }) => ClientMutationResult<Client>;
  onUpdate: (data: {
    id: string;
    firmName: string;
    personName: string;
    lrNumber: string;
    createdAt: number;
  }) => ClientMutationResult<Client>;
}

let draftRowCounter = 1;
function createQualityRow(lrNumber = '', qualityName = '', lotsSentRaw = ''): QualityLotDraft {
  draftRowCounter += 1;
  return {
    id: `qrow-${draftRowCounter}`,
    lrNumber,
    qualityName,
    lotsSentRaw,
  };
}

export function ClientFormScreen({
  existingClient,
  onCancel,
  onCreate,
  onUpdate,
}: ClientFormScreenProps) {
  const isEditing = Boolean(existingClient);

  const [firmName, setFirmName] = useState(existingClient?.firmName ?? '');
  const [personName, setPersonName] = useState(existingClient?.personName ?? '');
  const [lrNumber, setLrNumber] = useState(existingClient?.lrNumber ?? '');
  const [dateStr, setDateStr] = useState(() =>
    toDateInputValue(existingClient?.createdAt ?? Date.now()),
  );
  const [qualityRows, setQualityRows] = useState<QualityLotDraft[]>(() => [
    createQualityRow('', '', ''),
  ]);
  const [fieldErrors, setFieldErrors] = useState<ClientValidationErrors>({});
  const [generalError, setGeneralError] = useState<string | null>(null);

  const totalLotsPreview = useMemo(
    () =>
      qualityRows.reduce((sum, row) => {
        const trimmed = row.lotsSentRaw.trim();
        return sum + (/^\d+$/.test(trimmed) ? Number(trimmed) : 0);
      }, 0),
    [qualityRows],
  );

  const updateQualityRow = (
    index: number,
    patch: Partial<Pick<QualityLotDraft, 'lrNumber' | 'qualityName' | 'lotsSentRaw'>>,
  ) => {
    setQualityRows((prev) => prev.map((row, i) => (i === index ? { ...row, ...patch } : row)));
    setFieldErrors((prev) => {
      if (!prev.qualityRows && !prev.qualitiesGeneral) return prev;
      const nextRows = { ...(prev.qualityRows ?? {}) };
      delete nextRows[index];
      return {
        ...prev,
        qualitiesGeneral: undefined,
        qualityRows: Object.keys(nextRows).length > 0 ? nextRows : undefined,
      };
    });
  };

  const addQualityRow = () => {
    setQualityRows((prev) => [...prev, createQualityRow('', '', '')]);
    setFieldErrors((prev) => ({ ...prev, qualitiesGeneral: undefined }));
  };

  const removeQualityRow = (index: number) => {
    if (qualityRows.length <= 1) return;
    setQualityRows((prev) => prev.filter((_, i) => i !== index));
    setFieldErrors((prev) => ({ ...prev, qualityRows: undefined, qualitiesGeneral: undefined }));
  };

  const handleSubmit = (e: FormEvent) => {
    e.preventDefault();
    setFieldErrors({});
    setGeneralError(null);

    const createdAt = fromDateInputValue(dateStr);
    const result = existingClient
      ? onUpdate({
          id: existingClient.id,
          firmName,
          personName,
          lrNumber,
          createdAt,
        })
      : onCreate({
          firmName,
          personName,
          lrNumber,
          createdAt,
          qualityLots: qualityRows.map((r) => ({
            lrNumber: r.lrNumber,
            qualityName: r.qualityName,
            lotsSentRaw: r.lotsSentRaw,
          })),
        });

    if (!result.ok) {
      if (result.reason === 'VALIDATION') {
        setFieldErrors(result.errors);
      } else {
        setGeneralError(result.message);
      }
    }
  };

  return (
    <div className="h-full flex flex-col bg-light-surface dark:bg-dark-surface">
      <header className="shrink-0 z-20 bg-light-primary dark:bg-dark-primary-container text-light-on-primary dark:text-dark-on-primary-container shadow-sm">
        <div className="px-2 h-14 flex items-center justify-between gap-2">
          <div className="flex items-center gap-1 min-w-0">
            <button
              type="button"
              onClick={onCancel}
              aria-label="Back"
              className="w-11 h-11 rounded-full inline-flex items-center justify-center hover:bg-white/15 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-white/80 transition-colors shrink-0"
            >
              <ArrowLeft className="w-5 h-5" aria-hidden="true" />
            </button>
            <h1 className="text-base font-bold tracking-tight truncate">
              {isEditing ? 'Edit Client' : 'Add Client'}
            </h1>
          </div>

          <span className="mr-2 px-2 py-0.5 rounded-md bg-light-warning-container text-light-on-warning-container text-[11px] font-semibold shrink-0">
            Admin
          </span>
        </div>
      </header>

      <form
        onSubmit={handleSubmit}
        noValidate
        className="flex-1 min-h-0 flex flex-col"
      >
        <main className="flex-1 overflow-y-auto px-4 py-4 flex flex-col gap-4">
          {(generalError || fieldErrors.duplicate) && (
            <div
              role="alert"
              className="rounded-xl bg-light-error-container dark:bg-dark-error-container text-light-on-error-container dark:text-dark-on-error-container px-3.5 py-3 text-xs font-medium flex items-center gap-2.5"
            >
              <AlertCircle className="w-4 h-4 shrink-0" aria-hidden="true" />
              <span>{fieldErrors.duplicate ?? generalError}</span>
            </div>
          )}

          {/* Firm Name */}
          <label className="flex flex-col gap-1.5">
            <span className="text-xs font-semibold text-light-on-surface dark:text-dark-on-surface">
              Firm name *
            </span>
            <input
              type="text"
              value={firmName}
              onChange={(e) => {
                setFirmName(e.target.value);
                setFieldErrors((prev) => ({
                  ...prev,
                  firmName: undefined,
                  duplicate: undefined,
                }));
              }}
              placeholder="e.g. Sharma Textiles"
              aria-invalid={Boolean(fieldErrors.firmName || fieldErrors.duplicate)}
              className={`min-h-[48px] w-full rounded-xl bg-light-surface-container-lowest dark:bg-dark-surface-container px-3.5 py-2.5 text-sm text-light-on-surface dark:text-dark-on-surface focus:outline-none focus:ring-2 ${
                fieldErrors.firmName || fieldErrors.duplicate
                  ? 'border-2 border-light-error dark:border-dark-error focus:ring-light-error-container'
                  : 'border border-light-outline dark:border-dark-outline focus:border-light-primary dark:focus:border-dark-primary focus:ring-light-primary-container dark:focus:ring-dark-primary-container'
              }`}
            />
            {fieldErrors.firmName && (
              <span
                role="alert"
                className="text-xs font-medium text-light-error dark:text-dark-error flex items-center gap-1.5"
              >
                <AlertCircle className="w-3.5 h-3.5 shrink-0" aria-hidden="true" />
                <span>{fieldErrors.firmName}</span>
              </span>
            )}
          </label>

          {/* Person Name */}
          <label className="flex flex-col gap-1.5">
            <span className="text-xs font-semibold text-light-on-surface dark:text-dark-on-surface">
              Person name *
            </span>
            <input
              type="text"
              value={personName}
              onChange={(e) => {
                setPersonName(e.target.value);
                setFieldErrors((prev) => ({
                  ...prev,
                  personName: undefined,
                  duplicate: undefined,
                }));
              }}
              placeholder="e.g. Rajesh Sharma"
              aria-invalid={Boolean(fieldErrors.personName || fieldErrors.duplicate)}
              className={`min-h-[48px] w-full rounded-xl bg-light-surface-container-lowest dark:bg-dark-surface-container px-3.5 py-2.5 text-sm text-light-on-surface dark:text-dark-on-surface focus:outline-none focus:ring-2 ${
                fieldErrors.personName || fieldErrors.duplicate
                  ? 'border-2 border-light-error dark:border-dark-error focus:ring-light-error-container'
                  : 'border border-light-outline dark:border-dark-outline focus:border-light-primary dark:focus:border-dark-primary focus:ring-light-primary-container dark:focus:ring-dark-primary-container'
              }`}
            />
            {fieldErrors.personName && (
              <span
                role="alert"
                className="text-xs font-medium text-light-error dark:text-dark-error flex items-center gap-1.5"
              >
                <AlertCircle className="w-3.5 h-3.5 shrink-0" aria-hidden="true" />
                <span>{fieldErrors.personName}</span>
              </span>
            )}
          </label>

          {/* LR Number (Transport Tracking ID) */}
          <label className="flex flex-col gap-1.5">
            <span className="text-xs font-semibold text-light-on-surface dark:text-dark-on-surface">
              LR number (Transport tracking ID)
            </span>
            <div className="relative flex items-center">
              <Truck
                className="w-4 h-4 absolute left-3.5 text-light-on-surface-variant dark:text-dark-on-surface-variant pointer-events-none"
                aria-hidden="true"
              />
              <input
                type="text"
                value={lrNumber}
                onChange={(e) => setLrNumber(e.target.value)}
                placeholder="e.g. LR-2026-4821"
                className="min-h-[48px] w-full rounded-xl bg-light-surface-container-lowest dark:bg-dark-surface-container border border-light-outline dark:border-dark-outline pl-10 pr-3.5 py-2.5 text-sm text-light-on-surface dark:text-dark-on-surface font-mono focus:border-light-primary dark:focus:border-dark-primary focus:ring-2 focus:ring-light-primary-container dark:focus:ring-dark-primary-container focus:outline-none"
              />
            </div>
            <span className="text-[11px] text-light-on-surface-variant dark:text-dark-on-surface-variant">
              Lorry Receipt / transport tracking number (optional)
            </span>
          </label>

          {/* Creation Date */}
          <label className="flex flex-col gap-1.5">
            <span className="text-xs font-semibold text-light-on-surface dark:text-dark-on-surface">
              Creation date
            </span>
            <div className="relative flex items-center">
              <Calendar
                className="w-4 h-4 absolute left-3.5 text-light-on-surface-variant dark:text-dark-on-surface-variant pointer-events-none"
                aria-hidden="true"
              />
              <input
                type="date"
                value={dateStr}
                onChange={(e) => setDateStr(e.target.value)}
                className="min-h-[48px] w-full rounded-xl bg-light-surface-container-lowest dark:bg-dark-surface-container border border-light-outline dark:border-dark-outline pl-10 pr-3.5 py-2.5 text-sm text-light-on-surface dark:text-dark-on-surface font-mono tabular-nums focus:border-light-primary dark:focus:border-dark-primary focus:ring-2 focus:ring-light-primary-container dark:focus:ring-dark-primary-container focus:outline-none"
              />
            </div>
          </label>

          {/* Initial Inward / Opening Stock rows — Create mode ONLY */}
          {!isEditing && (
            <section className="flex flex-col gap-2.5 pt-1">
              <div className="flex items-center justify-between gap-2">
                <div className="flex items-center gap-1.5">
                  <Layers
                    className="w-4 h-4 text-light-primary dark:text-dark-primary shrink-0"
                    aria-hidden="true"
                  />
                  <span className="text-xs font-bold uppercase tracking-wide text-light-on-surface dark:text-dark-on-surface">
                    Initial Inward / Opening Stock *
                  </span>
                </div>
                <span className="text-xs font-semibold font-mono tabular-nums text-light-primary dark:text-dark-primary">
                  Total: {formatNumber(totalLotsPreview)} Than
                </span>
              </div>

              {fieldErrors.qualitiesGeneral && (
                <div
                  role="alert"
                  className="rounded-xl bg-light-error-container dark:bg-dark-error-container text-light-on-error-container dark:text-dark-on-error-container px-3 py-2 text-xs font-medium flex items-center gap-2"
                >
                  <AlertCircle className="w-4 h-4 shrink-0" aria-hidden="true" />
                  <span>{fieldErrors.qualitiesGeneral}</span>
                </div>
              )}

              <div className="flex flex-col gap-2.5">
                {qualityRows.map((row, index) => {
                  const rowErr = fieldErrors.qualityRows?.[index];
                  return (
                    <div
                      key={row.id}
                      className="rounded-xl bg-light-surface-container-lowest dark:bg-dark-surface-container-low border border-light-outline-variant dark:border-dark-outline-variant p-3 flex flex-col gap-2"
                    >
                      <div className="flex items-center justify-between gap-2">
                        <span className="text-[11px] font-semibold text-light-primary dark:text-dark-primary">
                          Inward Row #{index + 1}
                        </span>
                        <div className="flex items-center gap-1.5">
                          <button
                            type="button"
                            onClick={() => updateQualityRow(index, { lrNumber: 'Opening stock' })}
                            className="px-2 py-1 rounded-md text-[11px] font-semibold bg-light-surface-container-high dark:bg-dark-surface-container-high text-light-on-surface dark:text-dark-on-surface hover:opacity-85 transition-opacity"
                          >
                            Opening stock
                          </button>
                          {qualityRows.length > 1 && (
                            <button
                              type="button"
                              onClick={() => removeQualityRow(index)}
                              aria-label={`Remove inward row ${index + 1}`}
                              className="w-8 h-8 rounded-lg inline-flex items-center justify-center text-light-error dark:text-dark-error hover:bg-light-error-container/50 dark:hover:bg-dark-error-container/50 transition-colors"
                            >
                              <Trash2 className="w-4 h-4" aria-hidden="true" />
                            </button>
                          )}
                        </div>
                      </div>

                      <input
                        type="text"
                        value={row.lrNumber}
                        onChange={(e) =>
                          updateQualityRow(index, { lrNumber: e.target.value })
                        }
                        placeholder="L.R. No. (e.g. Opening stock, 389444 x 8)"
                        aria-label={`Inward row ${index + 1} L.R. number`}
                        className="min-h-[42px] w-full rounded-xl bg-light-surface-container-low dark:bg-dark-surface-container border border-light-outline dark:border-dark-outline px-3 py-2 text-xs font-mono text-light-on-surface dark:text-dark-on-surface focus:border-light-primary dark:focus:border-dark-primary focus:ring-2 focus:ring-light-primary-container dark:focus:ring-dark-primary-container focus:outline-none"
                      />

                      <div className="grid grid-cols-[1fr_104px] gap-2">
                        <div className="flex flex-col gap-1">
                          <input
                            type="text"
                            value={row.qualityName}
                            onChange={(e) =>
                              updateQualityRow(index, { qualityName: e.target.value })
                            }
                            placeholder="Marka / Quality (e.g. CEP, Ali)"
                            aria-label={`Inward row ${index + 1} Marka`}
                            aria-invalid={Boolean(rowErr?.qualityName)}
                            className={`min-h-[44px] w-full rounded-xl bg-light-surface-container-low dark:bg-dark-surface-container px-3 py-2 text-sm text-light-on-surface dark:text-dark-on-surface focus:outline-none focus:ring-2 ${
                              rowErr?.qualityName
                                ? 'border-2 border-light-error dark:border-dark-error focus:ring-light-error-container'
                                : 'border border-light-outline dark:border-dark-outline focus:border-light-primary dark:focus:border-dark-primary focus:ring-light-primary-container dark:focus:ring-dark-primary-container'
                            }`}
                          />
                          {rowErr?.qualityName && (
                            <span
                              role="alert"
                              className="text-[11px] font-medium text-light-error dark:text-dark-error"
                            >
                              {rowErr.qualityName}
                            </span>
                          )}
                        </div>

                        <div className="flex flex-col gap-1">
                          <input
                            type="number"
                            inputMode="numeric"
                            min={0}
                            step={1}
                            value={row.lotsSentRaw}
                            onChange={(e) =>
                              updateQualityRow(index, { lotsSentRaw: e.target.value })
                            }
                            placeholder="Than"
                            aria-label={`Inward row ${index + 1} Than`}
                            aria-invalid={Boolean(rowErr?.lotsSent)}
                            className={`min-h-[44px] w-full rounded-xl bg-light-surface-container-low dark:bg-dark-surface-container px-3 py-2 text-sm font-bold font-mono tabular-nums text-center text-light-on-surface dark:text-dark-on-surface focus:outline-none focus:ring-2 ${
                              rowErr?.lotsSent
                                ? 'border-2 border-light-error dark:border-dark-error focus:ring-light-error-container'
                                : 'border border-light-outline dark:border-dark-outline focus:border-light-primary dark:focus:border-dark-primary focus:ring-light-primary-container dark:focus:ring-dark-primary-container'
                            }`}
                          />
                          {rowErr?.lotsSent && (
                            <span
                              role="alert"
                              className="text-[11px] font-medium text-light-error dark:text-dark-error"
                            >
                              {rowErr.lotsSent}
                            </span>
                          )}
                        </div>
                      </div>
                    </div>
                  );
                })}
              </div>

              <button
                type="button"
                onClick={addQualityRow}
                className="min-h-[44px] w-full px-4 py-2 rounded-xl border border-dashed border-light-primary dark:border-dark-primary text-light-primary dark:text-dark-primary text-xs font-semibold inline-flex items-center justify-center gap-1.5 hover:bg-light-primary-container/40 dark:hover:bg-dark-primary-container/40 transition-colors"
              >
                <Plus className="w-4 h-4" aria-hidden="true" />
                <span>Add another LR / Marka row</span>
              </button>

              <div className="rounded-xl bg-light-primary-container/50 dark:bg-dark-primary-container/50 px-3.5 py-2.5 flex items-center justify-between text-xs font-semibold text-light-on-primary-container dark:text-dark-on-primary-container font-mono tabular-nums">
                <span>
                  {qualityRows.length} {qualityRows.length === 1 ? 'entry' : 'entries'}
                </span>
                <span>Total inward: {formatNumber(totalLotsPreview)} Than</span>
              </div>
            </section>
          )}
        </main>

        {/* Bottom Pinned Material 3 Action Bar */}
        <div className="shrink-0 px-4 py-3 bg-light-surface dark:bg-dark-surface border-t border-light-outline-variant dark:border-dark-outline-variant grid grid-cols-2 gap-3">
          <button
            type="button"
            onClick={onCancel}
            className="min-h-[44px] px-4 py-2.5 rounded-full bg-light-surface-container-lowest dark:bg-dark-surface-container-high border border-light-outline-variant dark:border-dark-outline-variant text-light-primary dark:text-dark-primary text-sm font-semibold hover:bg-light-surface-container-low dark:hover:bg-dark-surface-container transition-colors"
          >
            Cancel
          </button>
          <button
            type="submit"
            className="min-h-[44px] px-4 py-2.5 rounded-full bg-light-primary dark:bg-dark-primary text-light-on-primary dark:text-dark-on-primary text-sm font-semibold hover:opacity-95 transition-opacity"
          >
            {isEditing ? 'Save changes' : 'Save client'}
          </button>
        </div>
      </form>
    </div>
  );
}
