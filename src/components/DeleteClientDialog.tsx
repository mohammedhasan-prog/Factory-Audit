import { AlertTriangle } from 'lucide-react';
import { Client } from '../types/models';

interface DeleteClientDialogProps {
  client: Client;
  onCancel: () => void;
  onConfirm: () => void;
}

export function DeleteClientDialog({
  client,
  onCancel,
  onConfirm,
}: DeleteClientDialogProps) {
  return (
    <div className="absolute inset-0 z-50 flex items-center justify-center p-4">
      <div
        className="absolute inset-0 bg-black/55 backdrop-blur-[1px]"
        onClick={onCancel}
        aria-hidden="true"
      />

      <section
        role="alertdialog"
        aria-modal="true"
        aria-labelledby="delete-dialog-title"
        aria-describedby="delete-dialog-desc"
        className="relative z-10 w-full max-w-[340px] rounded-3xl bg-light-surface-container-lowest dark:bg-dark-surface-container-low border border-light-outline-variant dark:border-dark-outline-variant p-6 shadow-2xl flex flex-col gap-4"
      >
        <div className="w-12 h-12 rounded-full bg-light-error-container dark:bg-dark-error-container text-light-on-error-container dark:text-dark-on-error-container flex items-center justify-center mx-auto">
          <AlertTriangle className="w-6 h-6" aria-hidden="true" />
        </div>

        <div className="flex flex-col gap-1.5 text-center">
          <h2
            id="delete-dialog-title"
            className="text-lg font-bold text-light-on-surface dark:text-dark-on-surface text-balance"
          >
            Delete {client.firmName}?
          </h2>
          <p
            id="delete-dialog-desc"
            className="text-sm text-light-on-surface-variant dark:text-dark-on-surface-variant"
          >
            This removes the client and its{' '}
            <span className="font-mono tabular-nums font-semibold">{client.lotsSent}</span> lot
            records from active tracking. The deletion will still be recorded in the Audit Log.
          </p>
        </div>

        <div className="grid grid-cols-2 gap-3 pt-1">
          <button
            type="button"
            onClick={onCancel}
            className="min-h-[46px] px-4 py-2.5 rounded-full bg-light-surface-container-lowest dark:bg-dark-surface-container-high border border-light-outline-variant dark:border-dark-outline-variant text-light-primary dark:text-dark-primary text-sm font-semibold hover:bg-light-surface-container-low dark:hover:bg-dark-surface-container transition-colors"
          >
            Cancel
          </button>
          <button
            type="button"
            onClick={onConfirm}
            className="min-h-[46px] px-4 py-2.5 rounded-full bg-light-error dark:bg-dark-error text-light-on-error dark:text-dark-on-error text-sm font-semibold hover:opacity-95 transition-opacity"
          >
            Delete
          </button>
        </div>
      </section>
    </div>
  );
}
