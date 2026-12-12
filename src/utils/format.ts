import {
  AuditAction,
  AuditLog,
  Client,
  ClientStatus,
  getClientStatus,
  getLotsPending,
} from '../types/models';

export const UTF8_BOM = '\uFEFF';

const numberFormatter = new Intl.NumberFormat(undefined);
const dateFormatter = new Intl.DateTimeFormat(undefined, { dateStyle: 'medium' });
const dateTimeFormatter = new Intl.DateTimeFormat(undefined, {
  dateStyle: 'medium',
  timeStyle: 'short',
});
const compactDateTimeFormatter = new Intl.DateTimeFormat(undefined, {
  month: 'short',
  day: 'numeric',
  hour: 'numeric',
  minute: '2-digit',
});

export function formatNumber(value: number): string {
  return numberFormatter.format(value);
}

export function formatShortDate(timestamp: number): string {
  return dateFormatter.format(new Date(timestamp));
}

export function formatDateTime(timestamp: number): string {
  return dateTimeFormatter.format(new Date(timestamp));
}

export function formatCompactDateTime(timestamp: number): string {
  return compactDateTimeFormatter.format(new Date(timestamp));
}

export function toDateInputValue(timestamp: number): string {
  const d = new Date(timestamp);
  const year = d.getFullYear();
  const month = String(d.getMonth() + 1).padStart(2, '0');
  const day = String(d.getDate()).padStart(2, '0');
  return `${year}-${month}-${day}`;
}

export function fromDateInputValue(dateStr: string): number {
  const [year, month, day] = dateStr.split('-').map((n) => parseInt(n, 10));
  if (!year || !month || !day) return Date.now();
  return new Date(year, month - 1, day, 9, 0, 0).getTime();
}

export function getActionLabel(action: AuditAction): string {
  switch (action) {
    case AuditAction.CLIENT_CREATED:
      return 'Client created';
    case AuditAction.CLIENT_EDITED:
      return 'Client edited';
    case AuditAction.LOTS_SENT_CHANGED:
      return 'Lots sent changed';
    case AuditAction.LOTS_PROCESSED_CHANGED:
      return 'Lots processed changed';
    case AuditAction.CLIENT_DELETED:
      return 'Client deleted';
  }
}

export function getStatusLabel(status: ClientStatus): string {
  switch (status) {
    case ClientStatus.NOT_STARTED:
      return 'Not started';
    case ClientStatus.IN_PROGRESS:
      return 'In progress';
    case ClientStatus.COMPLETED:
      return 'Completed';
  }
}

export function formatAuditSummary(log: AuditLog): string {
  switch (log.action) {
    case AuditAction.LOTS_PROCESSED_CHANGED:
      return `Processed: ${log.oldValue ?? '0'} → ${log.newValue ?? '0'}`;
    case AuditAction.LOTS_SENT_CHANGED:
      return `Lots sent: ${log.oldValue ?? '0'} → ${log.newValue ?? '0'}`;
    case AuditAction.CLIENT_CREATED:
      return `Lots sent: ${log.oldValue ?? '0'} → ${log.newValue ?? '0'}`;
    case AuditAction.CLIENT_EDITED:
      if (log.oldValue && log.newValue && log.oldValue !== log.newValue) {
        return `Updated: ${log.oldValue} → ${log.newValue}`;
      }
      return 'Client details updated';
    case AuditAction.CLIENT_DELETED:
      return `Final count: ${log.oldValue ?? '0 / 0 lots'}`;
  }
}

export function escapeCsvCell(value: string | number | null | undefined): string {
  const str = String(value ?? '');
  if (!str) return '';
  // Guard against spreadsheet formula injection (=, +, -, @, tab, CR)
  const neutralized = /^[=+\-@\t\r]/.test(str) ? `'${str}` : str;
  if (/[",\n\r]/.test(neutralized)) {
    return `"${neutralized.replace(/"/g, '""')}"`;
  }
  return neutralized;
}

export function buildClientsCsv(clients: Client[]): string {
  const headers = [
    'Firm',
    'Person',
    'LR Number',
    'Created Date',
    'Lots Sent',
    'Lots Processed',
    'Lots Pending',
    'Status',
    'Quality Breakdown',
  ];
  const rows = clients
    .filter((c) => !c.isDeleted)
    .map((client) => {
      const pending = getLotsPending(client);
      const status = getStatusLabel(getClientStatus(client));
      const createdDate = new Date(client.createdAt).toISOString().slice(0, 10);
      const breakdown = (client.qualityLots ?? [])
        .map((q) => `${q.qualityName}: ${q.lotsProcessed}/${q.lotsSent}`)
        .join('; ');
      return [
        client.firmName,
        client.personName,
        client.lrNumber ?? '',
        createdDate,
        client.lotsSent,
        client.lotsProcessed,
        pending,
        status,
        breakdown,
      ]
        .map(escapeCsvCell)
        .join(',');
    });
  return `${UTF8_BOM}${[headers.join(','), ...rows].join('\r\n')}\r\n`;
}

export function buildAuditCsv(logs: AuditLog[]): string {
  const headers = ['ID', 'Timestamp', 'Client', 'Action', 'Old Value', 'New Value', 'Note'];
  const rows = logs.map((log) =>
    [
      log.id,
      new Date(log.timestamp).toISOString(),
      log.clientName,
      getActionLabel(log.action),
      log.oldValue ?? '',
      log.newValue ?? '',
      log.note ?? '',
    ]
      .map(escapeCsvCell)
      .join(','),
  );
  return `${UTF8_BOM}${[headers.join(','), ...rows].join('\r\n')}\r\n`;
}

export function downloadCsvFile(csvContent: string, filename: string): void {
  const contentWithBom = csvContent.startsWith(UTF8_BOM) ? csvContent : `${UTF8_BOM}${csvContent}`;
  const blob = new Blob([contentWithBom], { type: 'text/csv;charset=utf-8;' });
  const url = URL.createObjectURL(blob);
  const link = document.createElement('a');
  link.href = url;
  link.setAttribute('download', filename);
  document.body.appendChild(link);
  link.click();
  document.body.removeChild(link);
  URL.revokeObjectURL(url);
}
