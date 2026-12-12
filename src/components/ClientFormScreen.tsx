import { FormEvent, useState } from 'react';
import { AlertCircle, ArrowLeft, Calendar } from 'lucide-react';
import {
  ClientMutationResult,
  ClientValidationErrors,
} from '../domain/clientUseCases';
import { Client } from '../types/models';
import { fromDateInputValue, toDateInputValue } from '../utils/format';

interface ClientFormScreenProps {
  existingClient?: Client;
  onCancel: () => void;
  onCreate: (data: {
    firmName: string;
    personName: string;
    createdAt: number;
    lotsSentRaw: string;
  }) => ClientMutationResult<Client>;
  onUpdate: (data: {
    id: string;
    firmName: string;
    personName: string;
    createdAt: number;
  }) => ClientMutationResult<Client>;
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
  const [dateStr, setDateStr] = useState(() =>
    toDateInputValue(existingClient?.createdAt ?? Date.now()),
  );
  const [lotsSentStr, setLotsSentStr] = useState('0');
  const [fieldErrors, setFieldErrors] = useState<ClientValidationErrors>({});
  const [generalError, setGeneralError] = useState<string | null>(null);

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
          createdAt,
        })
      : onCreate({
          firmName,
          personName,
          createdAt,
          lotsSentRaw: lotsSentStr,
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

          {/* Lots Sent — Create mode ONLY (editing lots happens in next feature) */}
          {!isEditing && (
            <label className="flex flex-col gap-1.5">
              <span className="text-xs font-semibold text-light-on-surface dark:text-dark-on-surface">
                Lots sent (maal) *
              </span>
              <input
                type="number"
                inputMode="numeric"
                min={0}
                step={1}
                value={lotsSentStr}
                onChange={(e) => {
                  setLotsSentStr(e.target.value);
                  setFieldErrors((prev) => ({ ...prev, lotsSent: undefined }));
                }}
                placeholder="0"
                aria-invalid={Boolean(fieldErrors.lotsSent)}
                className={`min-h-[48px] w-full rounded-xl bg-light-surface-container-lowest dark:bg-dark-surface-container px-3.5 py-2.5 text-lg font-bold font-mono tabular-nums text-light-on-surface dark:text-dark-on-surface focus:outline-none focus:ring-2 ${
                  fieldErrors.lotsSent
                    ? 'border-2 border-light-error dark:border-dark-error focus:ring-light-error-container'
                    : 'border border-light-outline dark:border-dark-outline focus:border-light-primary dark:focus:border-dark-primary focus:ring-light-primary-container dark:focus:ring-dark-primary-container'
                }`}
              />
              {fieldErrors.lotsSent && (
                <span
                  role="alert"
                  className="text-xs font-medium text-light-error dark:text-dark-error flex items-center gap-1.5"
                >
                  <AlertCircle className="w-3.5 h-3.5 shrink-0" aria-hidden="true" />
                  <span>{fieldErrors.lotsSent}</span>
                </span>
              )}
            </label>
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
