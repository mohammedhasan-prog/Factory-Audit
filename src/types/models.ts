export enum AuditAction {
  CLIENT_CREATED = 'CLIENT_CREATED',
  CLIENT_EDITED = 'CLIENT_EDITED',
  LOTS_SENT_CHANGED = 'LOTS_SENT_CHANGED',
  LOTS_PROCESSED_CHANGED = 'LOTS_PROCESSED_CHANGED',
  CLIENT_DELETED = 'CLIENT_DELETED',
}

export enum LedgerEntryType {
  INWARD = 'INWARD',
  OUTWARD = 'OUTWARD',
}

export interface LedgerEntry {
  id: string;
  type: LedgerEntryType;
  date: number;
  refNumber: string;
  marka: string;
  than: number;
  note?: string | null;
  createdAt: number;
}

export interface QualityLot {
  id: string;
  qualityName: string;
  lotsSent: number;
  lotsProcessed: number;
  updatedAt: number;
}

export interface Client {
  id: string;
  firmName: string;
  personName: string;
  lrNumber: string;
  createdAt: number;
  lotsSent: number;
  lotsProcessed: number;
  qualityLots: QualityLot[];
  ledgerEntries: LedgerEntry[];
  isDeleted: boolean;
  updatedAt: number;
}

export interface AuditLog {
  id: number;
  clientId: string;
  clientName: string;
  action: AuditAction;
  oldValue?: string | null;
  newValue?: string | null;
  note?: string | null;
  timestamp: number;
}

export interface ClientSummary {
  totalClients: number;
  totalLotsSent: number;
  totalLotsProcessed: number;
  totalLotsPending: number;
}

export enum ClientStatus {
  NOT_STARTED = 'NOT_STARTED',
  IN_PROGRESS = 'IN_PROGRESS',
  COMPLETED = 'COMPLETED',
}

export enum SortOrder {
  NAME = 'NAME',
  NEWEST = 'NEWEST',
  MOST_PENDING = 'MOST_PENDING',
}

export type AppRoute =
  | { name: 'ClientList' }
  | { name: 'ClientDetail'; id: string }
  | { name: 'ClientForm'; id?: string }
  | { name: 'AuditLog' }
  | { name: 'AdminLogin' }
  | { name: 'ChangePin' };

export function getLotsPending(client: Pick<Client, 'lotsSent' | 'lotsProcessed'>): number {
  return Math.max(0, client.lotsSent - client.lotsProcessed);
}

export function getCompletionPercent(client: Pick<Client, 'lotsSent' | 'lotsProcessed'>): number {
  if (client.lotsSent <= 0) return 0;
  return Math.min(100, Math.round((client.lotsProcessed / client.lotsSent) * 100));
}

export function getClientStatus(client: Pick<Client, 'lotsSent' | 'lotsProcessed'>): ClientStatus {
  if (client.lotsProcessed <= 0) return ClientStatus.NOT_STARTED;
  if (client.lotsSent > 0 && client.lotsProcessed >= client.lotsSent) return ClientStatus.COMPLETED;
  return ClientStatus.IN_PROGRESS;
}
