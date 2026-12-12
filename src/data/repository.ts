import {
  LotRuleViolation,
  LotUpdateResult,
  validateLotsProcessed,
  validateLotsSent,
} from '../domain/lotRules';
import { AuditAction, AuditLog, Client, LedgerEntry, LedgerEntryType, QualityLot } from '../types/models';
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

function normalizeClient(
  raw: Client & { qualityLots?: QualityLot[]; ledgerEntries?: LedgerEntry[]; lrNumber?: string },
): Client {
  const qualityLots: QualityLot[] =
    Array.isArray(raw.qualityLots) && raw.qualityLots.length > 0
      ? raw.qualityLots.map((q) => ({ ...q }))
      : [
          {
            id: `${raw.id}-standard`,
            qualityName: 'Standard',
            lotsSent: raw.lotsSent,
            lotsProcessed: raw.lotsProcessed,
            updatedAt: raw.updatedAt,
          },
        ];
  const lrNumber = typeof raw.lrNumber === 'string' ? raw.lrNumber : '';
  const ledgerEntries: LedgerEntry[] = Array.isArray(raw.ledgerEntries)
    ? raw.ledgerEntries.map((e) => ({ ...e }))
    : qualityLots.flatMap((q) => {
        const backfilled: LedgerEntry[] = [];
        if (q.lotsSent > 0) {
          backfilled.push({
            id: `${q.id}-in`,
            type: LedgerEntryType.INWARD,
            date: raw.createdAt,
            refNumber: lrNumber || 'Opening stock',
            marka: q.qualityName,
            than: q.lotsSent,
            note: null,
            createdAt: raw.createdAt,
          });
        }
        if (q.lotsProcessed > 0) {
          backfilled.push({
            id: `${q.id}-out`,
            type: LedgerEntryType.OUTWARD,
            date: q.updatedAt || raw.updatedAt,
            refNumber: 'Opening dispatch',
            marka: q.qualityName,
            than: q.lotsProcessed,
            note: null,
            createdAt: q.updatedAt || raw.updatedAt,
          });
        }
        return backfilled;
      });
  const totalSent = qualityLots.reduce((sum, q) => sum + q.lotsSent, 0);
  const totalProcessed = qualityLots.reduce((sum, q) => sum + q.lotsProcessed, 0);
  return {
    ...raw,
    lrNumber,
    lotsSent: totalSent,
    lotsProcessed: totalProcessed,
    qualityLots,
    ledgerEntries,
  };
}

export interface CreateQualityLotRecordInput {
  qualityName: string;
  lotsSent: number;
  lrNumber?: string;
}

export interface CreateClientRecordInput {
  firmName: string;
  personName: string;
  lrNumber: string;
  createdAt: number;
  qualityLots: CreateQualityLotRecordInput[];
}

export interface UpdateClientMetadataInput {
  id: string;
  firmName: string;
  personName: string;
  lrNumber: string;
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
  setQualityLotsProcessedWithAudit(
    clientId: string,
    qualityLotId: string,
    newValue: number,
    note?: string | null,
  ): LotUpdateResult;
  adjustQualityLotsProcessedWithAudit(
    clientId: string,
    qualityLotId: string,
    delta: number,
    note?: string | null,
  ): LotUpdateResult;
  setQualityLotsSentWithAudit(
    clientId: string,
    qualityLotId: string,
    newValue: number,
    note?: string | null,
  ): LotUpdateResult;
  addQualityLotWithAudit(
    clientId: string,
    qualityName: string,
    lotsSent: number,
    note?: string | null,
  ): LotUpdateResult;
  recordInwardEntryWithAudit(
    clientId: string,
    entryDate: number,
    lrNumber: string,
    marka: string,
    than: number,
    note?: string | null,
  ): LotUpdateResult;
  recordOutwardEntryWithAudit(
    clientId: string,
    entryDate: number,
    challanNumber: string,
    marka: string,
    than: number,
    note?: string | null,
  ): LotUpdateResult;
  softDeleteClientWithAudit(clientId: string): void;
  subscribe(listener: RepoListener): () => void;
}

export class FactoryRepository implements ClientStore {
  private state: DatabaseState;
  private listeners = new Set<RepoListener>();
  private readonly persistToStorage: boolean;

  constructor(options?: { initialState?: DatabaseState; persistToStorage?: boolean }) {
    this.persistToStorage = options?.persistToStorage ?? true;
    this.state = options?.initialState
      ? {
          ...options.initialState,
          clients: options.initialState.clients.map(normalizeClient),
        }
      : this.loadState();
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
            clients: parsed.clients.map((c) => normalizeClient(c)),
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
   * Mirrors Room's @Transaction helper: clones state, executes client + quality-lot
   * mutation and audit insertion atomically, and commits only if both succeed.
   */
  private runInTransaction<T>(mutator: (draft: DatabaseState) => T): T {
    const draft: DatabaseState = {
      clients: this.state.clients.map((c) => ({
        ...c,
        qualityLots: c.qualityLots.map((q) => ({ ...q })),
        ledgerEntries: (c.ledgerEntries ?? []).map((e) => ({ ...e })),
      })),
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
      const clientId = generateUuid();
      const entryDate = input.createdAt || now;
      const qualityMap = new Map<string, QualityLot>();
      const ledgerEntries: LedgerEntry[] = [];

      input.qualityLots.forEach((row, index) => {
        const marka = row.qualityName.trim();
        const key = marka.toLowerCase();
        const existing = qualityMap.get(key);
        if (existing) {
          existing.lotsSent += row.lotsSent;
        } else {
          qualityMap.set(key, {
            id: generateUuid(),
            qualityName: marka,
            lotsSent: row.lotsSent,
            lotsProcessed: 0,
            updatedAt: now,
          });
        }
        if (row.lotsSent > 0) {
          const refNumber = (row.lrNumber ?? '').trim() || input.lrNumber.trim() || 'Opening stock';
          ledgerEntries.push({
            id: generateUuid(),
            type: LedgerEntryType.INWARD,
            date: entryDate,
            refNumber,
            marka,
            than: row.lotsSent,
            note: null,
            createdAt: now + index,
          });
        }
      });

      const qualityLots = Array.from(qualityMap.values());
      const totalSent = qualityLots.reduce((sum, q) => sum + q.lotsSent, 0);

      const client: Client = {
        id: clientId,
        firmName: input.firmName,
        personName: input.personName,
        lrNumber: input.lrNumber,
        createdAt: entryDate,
        lotsSent: totalSent,
        lotsProcessed: 0,
        qualityLots,
        ledgerEntries,
        isDeleted: false,
        updatedAt: now,
      };
      draft.clients.push(client);

      const breakdown = qualityLots.map((q) => `${q.qualityName}: ${q.lotsSent}`).join(', ');
      const lrSuffix = input.lrNumber ? ` · LR: ${input.lrNumber}` : '';
      draft.auditLogs.push({
        id: draft.nextAuditId++,
        clientId: client.id,
        clientName: client.firmName,
        action: AuditAction.CLIENT_CREATED,
        oldValue: '0',
        newValue: String(totalSent),
        note: `Initial intake from ${input.personName}${lrSuffix}${breakdown ? ` · ${breakdown}` : ''}`,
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
        lrNumber: input.lrNumber,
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
      if ((prev.lrNumber ?? '') !== input.lrNumber) {
        oldParts.push(`LR: ${prev.lrNumber || '-'}`);
        newParts.push(`LR: ${input.lrNumber || '-'}`);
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
    const client = this.getClientById(clientId);
    if (!client) {
      return { ok: false, reason: 'NOT_FOUND', message: 'Client record could not be found.' };
    }
    if (client.qualityLots.length === 1) {
      return this.setQualityLotsProcessedWithAudit(clientId, client.qualityLots[0].id, newValue, note);
    }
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
    const client = this.getClientById(clientId);
    if (!client) {
      return { ok: false, reason: 'NOT_FOUND', message: 'Client record could not be found.' };
    }
    if (client.qualityLots.length === 1) {
      return this.adjustQualityLotsProcessedWithAudit(clientId, client.qualityLots[0].id, delta, note);
    }
    return this.setLotsProcessedWithAudit(clientId, client.lotsProcessed + delta, note);
  }

  setLotsSentWithAudit(
    clientId: string,
    newValue: number,
    note?: string | null,
  ): LotUpdateResult {
    const client = this.getClientById(clientId);
    if (!client) {
      return { ok: false, reason: 'NOT_FOUND', message: 'Client record could not be found.' };
    }
    if (client.qualityLots.length === 1) {
      return this.setQualityLotsSentWithAudit(clientId, client.qualityLots[0].id, newValue, note);
    }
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

  setQualityLotsProcessedWithAudit(
    clientId: string,
    qualityLotId: string,
    newValue: number,
    note?: string | null,
  ): LotUpdateResult {
    return this.runInTransaction<LotUpdateResult>((draft) => {
      const cIdx = draft.clients.findIndex((c) => c.id === clientId && !c.isDeleted);
      if (cIdx === -1) {
        return { ok: false, reason: 'NOT_FOUND', message: 'Client record could not be found.' };
      }
      const client = draft.clients[cIdx];
      const qIdx = client.qualityLots.findIndex((q) => q.id === qualityLotId);
      if (qIdx === -1) {
        return { ok: false, reason: 'NOT_FOUND', message: 'Quality lot could not be found.' };
      }
      const quality = client.qualityLots[qIdx];
      const violation = validateLotsProcessed(newValue, quality.lotsSent);
      if (violation) {
        return {
          ok: false,
          reason: 'RULE_VIOLATION',
          violation: violation.violation,
          message: `${quality.qualityName}: ${violation.message}`,
        };
      }
      if (newValue === quality.lotsProcessed) {
        return { ok: true, client, changed: false };
      }

      const now = Date.now();
      const oldValue = quality.lotsProcessed;
      client.qualityLots[qIdx] = { ...quality, lotsProcessed: newValue, updatedAt: now };
      client.lotsProcessed = client.qualityLots.reduce((sum, q) => sum + q.lotsProcessed, 0);
      client.lotsSent = client.qualityLots.reduce((sum, q) => sum + q.lotsSent, 0);
      client.updatedAt = now;

      const cleanNote = note?.trim() || null;
      draft.auditLogs.push({
        id: draft.nextAuditId++,
        clientId: client.id,
        clientName: client.firmName,
        action: AuditAction.LOTS_PROCESSED_CHANGED,
        oldValue: `${quality.qualityName}: ${oldValue}`,
        newValue: `${quality.qualityName}: ${newValue}`,
        note: cleanNote,
        timestamp: now,
      });
      return { ok: true, client, changed: true };
    });
  }

  adjustQualityLotsProcessedWithAudit(
    clientId: string,
    qualityLotId: string,
    delta: number,
    note?: string | null,
  ): LotUpdateResult {
    return this.runInTransaction<LotUpdateResult>((draft) => {
      const cIdx = draft.clients.findIndex((c) => c.id === clientId && !c.isDeleted);
      if (cIdx === -1) {
        return { ok: false, reason: 'NOT_FOUND', message: 'Client record could not be found.' };
      }
      const client = draft.clients[cIdx];
      const qIdx = client.qualityLots.findIndex((q) => q.id === qualityLotId);
      if (qIdx === -1) {
        return { ok: false, reason: 'NOT_FOUND', message: 'Quality lot could not be found.' };
      }
      const quality = client.qualityLots[qIdx];
      if (!Number.isInteger(delta)) {
        return {
          ok: false,
          reason: 'RULE_VIOLATION',
          violation: LotRuleViolation.NEGATIVE_PROCESSED,
          message: 'Adjustment must be a whole number.',
        };
      }
      if (delta === 0) {
        return { ok: true, client, changed: false };
      }

      const targetValue = quality.lotsProcessed + delta;
      const violation = validateLotsProcessed(targetValue, quality.lotsSent);
      if (violation) {
        return {
          ok: false,
          reason: 'RULE_VIOLATION',
          violation: violation.violation,
          message: `${quality.qualityName}: ${violation.message}`,
        };
      }

      const now = Date.now();
      const oldValue = quality.lotsProcessed;
      client.qualityLots[qIdx] = { ...quality, lotsProcessed: targetValue, updatedAt: now };
      client.lotsProcessed = client.qualityLots.reduce((sum, q) => sum + q.lotsProcessed, 0);
      client.lotsSent = client.qualityLots.reduce((sum, q) => sum + q.lotsSent, 0);
      client.updatedAt = now;

      const cleanNote = note?.trim() || null;
      draft.auditLogs.push({
        id: draft.nextAuditId++,
        clientId: client.id,
        clientName: client.firmName,
        action: AuditAction.LOTS_PROCESSED_CHANGED,
        oldValue: `${quality.qualityName}: ${oldValue}`,
        newValue: `${quality.qualityName}: ${targetValue}`,
        note: cleanNote,
        timestamp: now,
      });
      return { ok: true, client, changed: true };
    });
  }

  setQualityLotsSentWithAudit(
    clientId: string,
    qualityLotId: string,
    newValue: number,
    note?: string | null,
  ): LotUpdateResult {
    return this.runInTransaction<LotUpdateResult>((draft) => {
      const cIdx = draft.clients.findIndex((c) => c.id === clientId && !c.isDeleted);
      if (cIdx === -1) {
        return { ok: false, reason: 'NOT_FOUND', message: 'Client record could not be found.' };
      }
      const client = draft.clients[cIdx];
      const qIdx = client.qualityLots.findIndex((q) => q.id === qualityLotId);
      if (qIdx === -1) {
        return { ok: false, reason: 'NOT_FOUND', message: 'Quality lot could not be found.' };
      }
      const quality = client.qualityLots[qIdx];
      const violation = validateLotsSent(newValue, quality.lotsProcessed);
      if (violation) {
        return {
          ok: false,
          reason: 'RULE_VIOLATION',
          violation: violation.violation,
          message: `${quality.qualityName}: ${violation.message}`,
        };
      }
      if (newValue === quality.lotsSent) {
        return { ok: true, client, changed: false };
      }

      const now = Date.now();
      const oldValue = quality.lotsSent;
      client.qualityLots[qIdx] = { ...quality, lotsSent: newValue, updatedAt: now };
      client.lotsSent = client.qualityLots.reduce((sum, q) => sum + q.lotsSent, 0);
      client.lotsProcessed = client.qualityLots.reduce((sum, q) => sum + q.lotsProcessed, 0);
      client.updatedAt = now;

      const cleanNote = note?.trim() || null;
      draft.auditLogs.push({
        id: draft.nextAuditId++,
        clientId: client.id,
        clientName: client.firmName,
        action: AuditAction.LOTS_SENT_CHANGED,
        oldValue: `${quality.qualityName}: ${oldValue}`,
        newValue: `${quality.qualityName}: ${newValue}`,
        note: cleanNote,
        timestamp: now,
      });
      return { ok: true, client, changed: true };
    });
  }

  addQualityLotWithAudit(
    clientId: string,
    qualityName: string,
    lotsSent: number,
    note?: string | null,
  ): LotUpdateResult {
    return this.runInTransaction<LotUpdateResult>((draft) => {
      const cIdx = draft.clients.findIndex((c) => c.id === clientId && !c.isDeleted);
      if (cIdx === -1) {
        return { ok: false, reason: 'NOT_FOUND', message: 'Client record could not be found.' };
      }
      const client = draft.clients[cIdx];
      const trimmedName = qualityName.trim();
      if (!trimmedName) {
        return {
          ok: false,
          reason: 'RULE_VIOLATION',
          violation: LotRuleViolation.NEGATIVE_SENT,
          message: 'Quality name is required.',
        };
      }
      if (
        client.qualityLots.some(
          (q) => q.qualityName.trim().toLowerCase() === trimmedName.toLowerCase(),
        )
      ) {
        return {
          ok: false,
          reason: 'RULE_VIOLATION',
          violation: LotRuleViolation.NEGATIVE_SENT,
          message: `Quality "${trimmedName}" already exists for this client.`,
        };
      }
      const violation = validateLotsSent(lotsSent, 0);
      if (violation) {
        return {
          ok: false,
          reason: 'RULE_VIOLATION',
          violation: violation.violation,
          message: violation.message,
        };
      }

      const now = Date.now();
      client.qualityLots.push({
        id: generateUuid(),
        qualityName: trimmedName,
        lotsSent,
        lotsProcessed: 0,
        updatedAt: now,
      });
      client.lotsSent = client.qualityLots.reduce((sum, q) => sum + q.lotsSent, 0);
      client.updatedAt = now;

      const cleanNote = note?.trim() || 'Added quality batch';
      draft.auditLogs.push({
        id: draft.nextAuditId++,
        clientId: client.id,
        clientName: client.firmName,
        action: AuditAction.LOTS_SENT_CHANGED,
        oldValue: `${trimmedName}: 0`,
        newValue: `${trimmedName}: ${lotsSent}`,
        note: cleanNote,
        timestamp: now,
      });
      return { ok: true, client, changed: true };
    });
  }

  recordInwardEntryWithAudit(
    clientId: string,
    entryDate: number,
    lrNumber: string,
    marka: string,
    than: number,
    note?: string | null,
  ): LotUpdateResult {
    return this.runInTransaction<LotUpdateResult>((draft) => {
      const cIdx = draft.clients.findIndex((c) => c.id === clientId && !c.isDeleted);
      if (cIdx === -1) {
        return { ok: false, reason: 'NOT_FOUND', message: 'Client record could not be found.' };
      }
      const client = draft.clients[cIdx];
      const cleanMarka = marka.trim();
      if (!cleanMarka) {
        return {
          ok: false,
          reason: 'RULE_VIOLATION',
          violation: LotRuleViolation.NEGATIVE_SENT,
          message: 'Marka / Quality is required.',
        };
      }
      if (!Number.isInteger(than) || than <= 0) {
        return {
          ok: false,
          reason: 'RULE_VIOLATION',
          violation: LotRuleViolation.NEGATIVE_SENT,
          message: 'Than count must be greater than 0.',
        };
      }

      const now = Date.now();
      const cleanRef = lrNumber.trim() || 'Opening stock';
      const cleanNote = note?.trim() || null;

      let existing = client.qualityLots.find(
        (q) => q.qualityName.trim().toLowerCase() === cleanMarka.toLowerCase(),
      );
      let oldSent = 0;
      let newSent = than;
      let displayMarka = cleanMarka;

      if (existing) {
        oldSent = existing.lotsSent;
        newSent = existing.lotsSent + than;
        displayMarka = existing.qualityName;
        existing.lotsSent = newSent;
        existing.updatedAt = now;
      } else {
        existing = {
          id: generateUuid(),
          qualityName: cleanMarka,
          lotsSent: than,
          lotsProcessed: 0,
          updatedAt: now,
        };
        client.qualityLots.push(existing);
      }

      client.ledgerEntries.push({
        id: generateUuid(),
        type: LedgerEntryType.INWARD,
        date: entryDate,
        refNumber: cleanRef,
        marka: displayMarka,
        than,
        note: cleanNote,
        createdAt: now,
      });

      client.lotsSent = client.qualityLots.reduce((sum, q) => sum + q.lotsSent, 0);
      client.lotsProcessed = client.qualityLots.reduce((sum, q) => sum + q.lotsProcessed, 0);
      client.updatedAt = now;

      const auditNote = cleanNote
        ? `Inward LR ${cleanRef} (+${than} Than) · ${cleanNote}`
        : `Inward LR ${cleanRef} (+${than} Than)`;

      draft.auditLogs.push({
        id: draft.nextAuditId++,
        clientId: client.id,
        clientName: client.firmName,
        action: AuditAction.LOTS_SENT_CHANGED,
        oldValue: `${displayMarka}: ${oldSent}`,
        newValue: `${displayMarka}: ${newSent}`,
        note: auditNote,
        timestamp: now,
      });

      return { ok: true, client, changed: true };
    });
  }

  recordOutwardEntryWithAudit(
    clientId: string,
    entryDate: number,
    challanNumber: string,
    marka: string,
    than: number,
    note?: string | null,
  ): LotUpdateResult {
    return this.runInTransaction<LotUpdateResult>((draft) => {
      const cIdx = draft.clients.findIndex((c) => c.id === clientId && !c.isDeleted);
      if (cIdx === -1) {
        return { ok: false, reason: 'NOT_FOUND', message: 'Client record could not be found.' };
      }
      const client = draft.clients[cIdx];
      const cleanChallan = challanNumber.trim();
      const cleanMarka = marka.trim();
      if (!cleanChallan) {
        return {
          ok: false,
          reason: 'RULE_VIOLATION',
          violation: LotRuleViolation.NEGATIVE_PROCESSED,
          message: 'Challan No. (CH. NO.) is required.',
        };
      }
      if (!cleanMarka) {
        return {
          ok: false,
          reason: 'RULE_VIOLATION',
          violation: LotRuleViolation.NEGATIVE_PROCESSED,
          message: 'Marka / Quality is required.',
        };
      }
      if (!Number.isInteger(than) || than <= 0) {
        return {
          ok: false,
          reason: 'RULE_VIOLATION',
          violation: LotRuleViolation.NEGATIVE_PROCESSED,
          message: 'Than dispatched must be greater than 0.',
        };
      }

      const quality = client.qualityLots.find(
        (q) => q.qualityName.trim().toLowerCase() === cleanMarka.toLowerCase(),
      );
      if (!quality) {
        return {
          ok: false,
          reason: 'RULE_VIOLATION',
          violation: LotRuleViolation.EXCEEDS_LOTS_SENT,
          message: `No inward stock found for Marka "${cleanMarka}".`,
        };
      }
      const available = Math.max(0, quality.lotsSent - quality.lotsProcessed);
      if (than > available) {
        return {
          ok: false,
          reason: 'RULE_VIOLATION',
          violation: LotRuleViolation.EXCEEDS_LOTS_SENT,
          message: `Cannot dispatch ${than} Than; only ${available} Than balance available for ${quality.qualityName}.`,
        };
      }

      const now = Date.now();
      const oldProcessed = quality.lotsProcessed;
      const newProcessed = oldProcessed + than;
      const cleanNote = note?.trim() || null;

      quality.lotsProcessed = newProcessed;
      quality.updatedAt = now;

      client.ledgerEntries.push({
        id: generateUuid(),
        type: LedgerEntryType.OUTWARD,
        date: entryDate,
        refNumber: cleanChallan,
        marka: quality.qualityName,
        than,
        note: cleanNote,
        createdAt: now,
      });

      client.lotsSent = client.qualityLots.reduce((sum, q) => sum + q.lotsSent, 0);
      client.lotsProcessed = client.qualityLots.reduce((sum, q) => sum + q.lotsProcessed, 0);
      client.updatedAt = now;

      const auditNote = cleanNote
        ? `Outward CH #${cleanChallan} (${than} Than) · ${cleanNote}`
        : `Outward CH #${cleanChallan} (${than} Than)`;

      draft.auditLogs.push({
        id: draft.nextAuditId++,
        clientId: client.id,
        clientName: client.firmName,
        action: AuditAction.LOTS_PROCESSED_CHANGED,
        oldValue: `${quality.qualityName}: ${oldProcessed}`,
        newValue: `${quality.qualityName}: ${newProcessed}`,
        note: auditNote,
        timestamp: now,
      });

      return { ok: true, client, changed: true };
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
