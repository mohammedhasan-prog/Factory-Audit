import { CheckCircle2, Clock, LoaderCircle } from 'lucide-react';
import { AuditAction, ClientStatus } from '../types/models';
import { getActionLabel } from '../utils/format';

export function ClientStatusBadge({ status }: { status: ClientStatus }) {
  if (status === ClientStatus.COMPLETED) {
    return (
      <span className="inline-flex items-center gap-1.5 text-xs font-semibold text-light-success dark:text-dark-success whitespace-nowrap shrink-0">
        <CheckCircle2 className="w-4 h-4 shrink-0" aria-hidden="true" />
        <span>Completed</span>
      </span>
    );
  }
  if (status === ClientStatus.IN_PROGRESS) {
    return (
      <span className="inline-flex items-center gap-1.5 text-xs font-semibold text-light-warning dark:text-dark-warning whitespace-nowrap shrink-0">
        <LoaderCircle className="w-4 h-4 shrink-0" aria-hidden="true" />
        <span>In progress</span>
      </span>
    );
  }
  return (
    <span className="inline-flex items-center gap-1.5 text-xs font-semibold text-light-on-surface-variant dark:text-dark-on-surface-variant whitespace-nowrap shrink-0">
      <Clock className="w-4 h-4 shrink-0" aria-hidden="true" />
      <span>Not started</span>
    </span>
  );
}

export function getStatusBarClass(status: ClientStatus): string {
  switch (status) {
    case ClientStatus.COMPLETED:
      return 'bg-status-completed dark:bg-dark-success';
    case ClientStatus.IN_PROGRESS:
      return 'bg-status-in-progress dark:bg-dark-warning';
    case ClientStatus.NOT_STARTED:
      return 'bg-status-not-started dark:bg-dark-outline';
  }
}

export function getStatusStrokeClass(status: ClientStatus): string {
  switch (status) {
    case ClientStatus.COMPLETED:
      return 'text-status-completed dark:text-dark-success';
    case ClientStatus.IN_PROGRESS:
      return 'text-status-in-progress dark:text-dark-warning';
    case ClientStatus.NOT_STARTED:
      return 'text-status-not-started dark:text-dark-outline';
  }
}

export function AuditActionText({ action }: { action: AuditAction }) {
  const colorClass = (() => {
    switch (action) {
      case AuditAction.LOTS_PROCESSED_CHANGED:
        return 'text-light-warning dark:text-dark-warning';
      case AuditAction.LOTS_SENT_CHANGED:
        return 'text-light-secondary dark:text-dark-secondary';
      case AuditAction.CLIENT_CREATED:
        return 'text-light-primary dark:text-dark-primary';
      case AuditAction.CLIENT_EDITED:
        return 'text-light-success dark:text-dark-success';
      case AuditAction.CLIENT_DELETED:
        return 'text-light-error dark:text-dark-error';
    }
  })();

  return (
    <span className={`text-xs font-semibold whitespace-nowrap shrink-0 ${colorClass}`}>
      {getActionLabel(action)}
    </span>
  );
}
