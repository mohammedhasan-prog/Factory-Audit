import {
  LotUpdateResult,
  validateLotsProcessed,
  validateLotsSent,
} from '../domain/lotRules';
import { AuditAction, AuditLog, Client } from '../types/models';
import { formatShortDate } from '../utils/format';

const STORAGE_KEY_DB = 'factory_audit_db_v1';

interface DatabaseState {
  clients: Client[];
  auditLogs: AuditLog[];
  nextAuditId: number;
}

function createEmptyDatabase(): DatabaseState {
  return {
    clients: [],
    auditLogs: [],
    nextAuditId: 1,
  };
}

function generateUuid(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID();
  }
  return 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, (c) => {
    const r = (Math.random() * 16) | 0;
    const v = c === 'x' ? r : (r & 0x3) | 0x8;
    return v.toString(16);
  });
}

export interface CreateClientRecordInput {
  firmName: string;
  personName: string;
  createdAt: number;
  lotsSent: number;
}

export interface UpdateClientMetadataInput {
  id: string;
  firmName: string;
  personName: string;
  createdAt: number;
}

export interface FactorySnapshot {
  clients: Client[];
  auditLogs: AuditLog[];
}

type RepoListener = (snapshot: FactorySnapshot) => void;

export interface ClientStore {
  getSnapshot(): FactorySnapshot;
  getClientById(id: string): Client | undefined;
  hasActiveDuplicate(firmName: string, personName: string, excludeId?: string): boolean;
  insertClientWithAudit(input: CreateClientRecordInput): Client;
  updateClientWithAudit(input: UpdateClientMetadataInput): Client;
  setLotsProcessedWithAudit(clientId: string, newValue: number, note?: string | null): LotUpdateResult;
  adjustLotsProcessedWithAudit(clientId: string, delta: number, note?: string | null): LotUpdateResult;
  setLotsSentWithAudit(clientId: string, newValue: number, note?: string | null): LotUpdateResult;
  softDeleteClientWithAudit(clientId: string): void;
  subscribe(listener: RepoListener): () => void;
}

export class FactoryRepository implements ClientStore {
  private state: DatabaseState;
  private listeners = new Set<RepoListener>();
  private readonly persistToStorage: boolean;

  constructor(options?: { initialState?: DatabaseState; persistToStorage?: boolean }) {
    this.persistToStorage = options?.persistToStorage ?? true;
    this.state = options?.initialState ?? this.loadState();
  }

  private loadState(): DatabaseState {
    if (!this.persistToStorage || typeof localStorage === 'undefined') {
      return createEmptyDatabase();
    }
    try {
      const raw = localStorage.getItem(STORAGE_KEY_DB);
      if (raw) {
        const parsed = JSON.parse(raw) as Partial<DatabaseState>;
        if (Array.isArray(parsed.clients) && Array.isArray(parsed.auditLogs)) {
          return {
            clients: parsed.clients,
            auditLogs: parsed.auditLogs,
            nextAuditId:
              typeof parsed.nextAuditId === 'number'
                ? parsed.nextAuditId
                : parsed.auditLogs.reduce((max, l) => Math.max(max, l.id), 0) + 1,
          };
        }
      }
    } catch {
      // Fallback to empty state if localStorage is unavailable or corrupted
    }
    const empty = createEmptyDatabase();
    this.persist(empty);
    return empty;
  }

  private persist(nextState: DatabaseState): void {
    if (!this.persistToStorage || typeof localStorage === 'undefined') return;
    try {
      localStorage.setItem(STORAGE_KEY_DB, JSON.stringify(nextState));
    } catch {
      // Ignore storage quota errors
    }
  }

  /**
   * Mirrors Room's @Transaction helper: clones state, executes client mutation and
   * audit insertion atomically, and commits only if both succeed without throwing.
   */
  private runInTransaction<T>(mutator: (draft: DatabaseState) => T): T {
    const draft: DatabaseState = {
      clients: this.state.clients.map((c) => ({ ...c })),
      auditLogs: this.state.auditLogs.map((a) => ({ ...a })),
      nextAuditId: this.state.nextAuditId,
    };

    const result = mutator(draft);

    this.state = draft;
    this.persist(draft);
    this.notify();
    return result;
  }

  private notify(): void {
    const snap = this.getSnapshot();
    this.listeners.forEach((listener) => listener(snap));
  }

  getSnapshot(): FactorySnapshot {
    return {
      clients: this.state.clients.filter((c) => !c.isDeleted),
      auditLogs: [...this.state.auditLogs].sort((a, b) => b.timestamp - a.timestamp || b.id - a.id),
    };
  }

  getClientById(id: string): Client | undefined {
    return this.state.clients.find((c) => c.id === id && !c.isDeleted);
  }

  hasActiveDuplicate(firmName: string, personName: string, excludeId?: string): boolean {
    const targetFirm = firmName.trim().toLowerCase();
    const targetPerson = personName.trim().toLowerCase();
    return this.state.clients.some(
      (c) =>
        !c.isDeleted &&
        c.id !== excludeId &&
        c.firmName.trim().toLowerCase() === targetFirm &&
        c.personName.trim().toLowerCase() === targetPerson,
    );
  }

  subscribe(listener: RepoListener): () => void {
    this.listeners.add(listener);
    return () => {
      this.listeners.delete(listener);
    };
  }

  insertClientWithAudit(input: CreateClientRecordInput): Client {
    return this.runInTransaction((draft) => {
      const now = Date.now();
      const client: Client = {
        id: generateUuid(),
        firmName: input.firmName,
        personName: input.personName,
        createdAt: input.createdAt || now,
        lotsSent: input.lotsSent,
        lotsProcessed: 0,
        isDeleted: false,
        updatedAt: now,
      };
      draft.clients.push(client);
      draft.auditLogs.push({
        id: draft.nextAuditId++,
        clientId: client.id,
        clientName: client.firmName,
        action: AuditAction.CLIENT_CREATED,
        oldValue: '0',
        newValue: String(input.lotsSent),
        note: `Initial intake from ${input.personName}`,
        timestamp: now,
      });
      return client;
    });
  }

  updateClientWithAudit(input: UpdateClientMetadataInput): Client {
    return this.runInTransaction((draft) => {
      const idx = draft.clients.findIndex((c) => c.id === input.id && !c.isDeleted);
      if (idx === -1) throw new Error('Client not found.');

      const prev = draft.clients[idx];
      const now = Date.now();
      const updated: Client = {
        ...prev,
        firmName: input.firmName,
        personName: input.personName,
        createdAt: input.createdAt,
        updatedAt: now,
      };
      draft.clients[idx] = updated;

      const oldParts: string[] = [];
      const newParts: string[] = [];
      if (prev.firmName !== input.firmName) {
        oldParts.push(`Firm: ${prev.firmName}`);
        newParts.push(`Firm: ${input.firmName}`);
      }
      if (prev.personName !== input.personName) {
        oldParts.push(`Person: ${prev.personName}`);
        newParts.push(`Person: ${input.personName}`);
      }
      if (formatShortDate(prev.createdAt) !== formatShortDate(input.createdAt)) {
        oldParts.push(`Date: ${formatShortDate(prev.createdAt)}`);
        newParts.push(`Date: ${formatShortDate(input.createdAt)}`);
      }

      if (oldParts.length > 0) {
        draft.auditLogs.push({
          id: draft.nextAuditId++,
          clientId: updated.id,
          clientName: updated.firmName,
          action: AuditAction.CLIENT_EDITED,
          oldValue: oldParts.join(' · '),
          newValue: newParts.join(' · '),
          note: null,
          timestamp: now,
        });
      }

      return updated;
    });
  }

  setLotsProcessedWithAudit(
    clientId: string,
    newValue: number,
    note?: string | null,
  ): LotUpdateResult {
    return this.runInTransaction<LotUpdateResult>((draft) => {
      const idx = draft.clients.findIndex((c) => c.id === clientId && !c.isDeleted);
      if (idx === -1) {
        return { ok: false, reason: 'NOT_FOUND', message: 'Client record could not be found.' };
      }
      const prev = draft.clients[idx];
      const violation = validateLotsProcessed(newValue, prev.lotsSent);
      if (violation) {
        return {
          ok: false,
          reason: 'RULE_VIOLATION',
          violation: violation.violation,
          message: violation.message,
        };
      }
      if (newValue === prev.lotsProcessed) {
        return { ok: true, client: prev, changed: false };
      }

      const now = Date.now();
      const updated: Client = {
        ...prev,
        lotsProcessed: newValue,
        updatedAt: now,
      };
      draft.clients[idx] = updated;
      const cleanNote = note?.trim() || null;
      draft.auditLogs.push({
        id: draft.nextAuditId++,
        clientId: updated.id,
        clientName: updated.firmName,
        action: AuditAction.LOTS_PROCESSED_CHANGED,
        oldValue: String(prev.lotsProcessed),
        newValue: String(newValue),
        note: cleanNote,
        timestamp: now,
      });
      return { ok: true, client: updated, changed: true };
    });
  }

  adjustLotsProcessedWithAudit(
    clientId: string,
    delta: number,
    note?: string | null,
  ): LotUpdateResult {
    return this.runInTransaction<LotUpdateResult>((draft) => {
      const idx = draft.clients.findIndex((c) => c.id === clientId && !c.isDeleted);
      if (idx === -1) {
        return { ok: false, reason: 'NOT_FOUND', message: 'Client record could not be found.' };
      }
      const prev = draft.clients[idx];
      if (!Number.isInteger(delta)) {
        return {
          ok: false,
          reason: 'RULE_VIOLATION',
          violation: validateLotsProcessed(-1, prev.lotsSent)!.violation,
          message: 'Adjustment must be a whole number.',
        };
      }
      if (delta === 0) {
        return { ok: true, client: prev, changed: false };
      }

      const targetValue = prev.lotsProcessed + delta;
      const violation = validateLotsProcessed(targetValue, prev.lotsSent);
      if (violation) {
        return {
          ok: false,
          reason: 'RULE_VIOLATION',
          violation: violation.violation,
          message: violation.message,
        };
      }

      const now = Date.now();
      const updated: Client = {
        ...prev,
        lotsProcessed: targetValue,
        updatedAt: now,
      };
      draft.clients[idx] = updated;
      const cleanNote = note?.trim() || null;
      draft.auditLogs.push({
        id: draft.nextAuditId++,
        clientId: updated.id,
        clientName: updated.firmName,
        action: AuditAction.LOTS_PROCESSED_CHANGED,
        oldValue: String(prev.lotsProcessed),
        newValue: String(targetValue),
        note: cleanNote,
        timestamp: now,
      });
      return { ok: true, client: updated, changed: true };
    });
  }

  setLotsSentWithAudit(
    clientId: string,
    newValue: number,
    note?: string | null,
  ): LotUpdateResult {
    return this.runInTransaction<LotUpdateResult>((draft) => {
      const idx = draft.clients.findIndex((c) => c.id === clientId && !c.isDeleted);
      if (idx === -1) {
        return { ok: false, reason: 'NOT_FOUND', message: 'Client record could not be found.' };
      }
      const prev = draft.clients[idx];
      const violation = validateLotsSent(newValue, prev.lotsProcessed);
      if (violation) {
        return {
          ok: false,
          reason: 'RULE_VIOLATION',
          violation: violation.violation,
          message: violation.message,
        };
      }
      if (newValue === prev.lotsSent) {
        return { ok: true, client: prev, changed: false };
      }

      const now = Date.now();
      const updated: Client = {
        ...prev,
        lotsSent: newValue,
        updatedAt: now,
      };
      draft.clients[idx] = updated;
      const cleanNote = note?.trim() || null;
      draft.auditLogs.push({
        id: draft.nextAuditId++,
        clientId: updated.id,
        clientName: updated.firmName,
        action: AuditAction.LOTS_SENT_CHANGED,
        oldValue: String(prev.lotsSent),
        newValue: String(newValue),
        note: cleanNote,
        timestamp: now,
      });
      return { ok: true, client: updated, changed: true };
    });
  }

  softDeleteClientWithAudit(clientId: string): void {
    this.runInTransaction((draft) => {
      const idx = draft.clients.findIndex((c) => c.id === clientId && !c.isDeleted);
      if (idx === -1) throw new Error('Client not found.');

      const prev = draft.clients[idx];
      const now = Date.now();
      draft.clients[idx] = {
        ...prev,
        isDeleted: true,
        updatedAt: now,
      };
      draft.auditLogs.push({
        id: draft.nextAuditId++,
        clientId: prev.id,
        clientName: prev.firmName,
        action: AuditAction.CLIENT_DELETED,
        oldValue: `${prev.lotsProcessed} / ${prev.lotsSent} lots`,
        newValue: null,
        note: 'Removed from active tracking',
        timestamp: now,
      });
    });
  }
}

export const factoryRepository = new FactoryRepository();
