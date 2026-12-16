import {
  LotRuleViolation,
  LotUpdateResult,
} from '../domain/lotRules';
import {
  AuditAction,
  AuditLog,
  Client,
  LedgerEntry,
  LedgerEntryType,
  QualityLot,
} from '../types/models';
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

function deriveClientLrSummary(entries: LedgerEntry[]): string {
  const seen = new Set<string>();
  const refs: string[] = [];
  const sortedInward = entries
    .filter((e) => e.type === LedgerEntryType.INWARD)
    .sort((a, b) => a.date - b.date || a.createdAt - b.createdAt);

  for (const entry of sortedInward) {
    const ref = entry.refNumber.trim();
    if (!ref || ref.toLowerCase() === 'opening stock') continue;
    const key = ref.toLowerCase();
    if (!seen.has(key)) {
      seen.add(key);
      refs.push(ref);
    }
  }
  const joined = refs.join(', ');
  return joined.length > 120 ? `${joined.slice(0, 117)}...` : joined;
}

function rebuildClientFromLedger(client: Client, now: number): Client {
  const existingByMarka = new Map<string, QualityLot>();
  for (const q of client.qualityLots ?? []) {
    const key = q.qualityName.trim().toLowerCase();
    if (key && !existingByMarka.has(key)) {
      existingByMarka.set(key, q);
    }
  }

  const buckets = new Map<
    string,
    { id: string; qualityName: string; lotsSent: number; lotsProcessed: number }
  >();

  const chronological = [...(client.ledgerEntries ?? [])].sort(
    (a, b) =>
      a.date - b.date ||
      (a.type === LedgerEntryType.INWARD ? 0 : 1) -
        (b.type === LedgerEntryType.INWARD ? 0 : 1) ||
      a.createdAt - b.createdAt,
  );

  for (const entry of chronological) {
    const cleanMarka = entry.marka.trim();
    if (!cleanMarka) continue;
    const key = cleanMarka.toLowerCase();
    let bucket = buckets.get(key);
    if (!bucket) {
      const prev = existingByMarka.get(key);
      bucket = {
        id: prev?.id ?? generateUuid(),
        qualityName: prev?.qualityName ?? cleanMarka,
        lotsSent: 0,
        lotsProcessed: 0,
      };
      buckets.set(key, bucket);
    }
    if (entry.type === LedgerEntryType.INWARD) {
      bucket.lotsSent += entry.than;
    } else {
      bucket.lotsProcessed += entry.than;
    }
  }

  const qualityLots: QualityLot[] = Array.from(buckets.values()).map((b) => ({
    id: b.id,
    qualityName: b.qualityName,
    lotsSent: b.lotsSent,
    lotsProcessed: b.lotsProcessed,
    updatedAt: now,
  }));

  const totalSent = qualityLots.reduce((sum, q) => sum + q.lotsSent, 0);
  const totalProcessed = qualityLots.reduce((sum, q) => sum + q.lotsProcessed, 0);

  return {
    ...client,
    lrNumber: deriveClientLrSummary(chronological),
    lotsSent: totalSent,
    lotsProcessed: totalProcessed,
    qualityLots,
    updatedAt: now,
  };
}

function validateLedgerConsistency(
  entries: LedgerEntry[],
): { ok: true } | { ok: false; message: string } {
  const totalsByMarka = new Map<string, { name: string; inward: number; outward: number }>();
  for (const entry of entries) {
    const cleanMarka = entry.marka.trim();
    if (!cleanMarka) continue;
    const key = cleanMarka.toLowerCase();
    const bucket = totalsByMarka.get(key) ?? { name: cleanMarka, inward: 0, outward: 0 };
    if (entry.type === LedgerEntryType.INWARD) {
      bucket.inward += entry.than;
    } else {
      bucket.outward += entry.than;
    }
    totalsByMarka.set(key, bucket);
  }

  for (const bucket of totalsByMarka.values()) {
    if (bucket.outward > bucket.inward) {
      return {
        ok: false,
        message: `Marka "${bucket.name}" has ${bucket.outward} Than dispatched, which exceeds inward stock (${bucket.inward} Than). Update or remove outward challans first.`,
      };
    }
  }
  return { ok: true };
}

function normalizeClient(
  raw: Client & { qualityLots?: QualityLot[]; ledgerEntries?: LedgerEntry[]; lrNumber?: string },
): Client {
  const legacyQualityLots: QualityLot[] =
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
  const rawLr = typeof raw.lrNumber === 'string' ? raw.lrNumber : '';
  const ledgerEntries: LedgerEntry[] = Array.isArray(raw.ledgerEntries)
    ? raw.ledgerEntries.map((e) => ({ ...e }))
    : legacyQualityLots.flatMap((q) => {
        const backfilled: LedgerEntry[] = [];
        if (q.lotsSent > 0) {
          backfilled.push({
            id: `${q.id}-in`,
            type: LedgerEntryType.INWARD,
            date: raw.createdAt,
            refNumber: rawLr || 'Opening stock',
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

  const baseClient: Client = {
    ...raw,
    lrNumber: rawLr,
    qualityLots: legacyQualityLots,
    ledgerEntries,
  };
  return rebuildClientFromLedger(baseClient, raw.updatedAt || raw.createdAt);
}

export interface CreateQualityLotRecordInput {
  qualityName: string;
  lotsSent: number;
  lrNumber: string;
}

export interface CreateClientRecordInput {
  firmName: string;
  personName: string;
  createdAt: number;
  qualityLots: CreateQualityLotRecordInput[];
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
  recordInwardEntryWithAudit(
    clientId: string,
    entryDate: number,
    lrNumber: string,
    marka: string,
    than: number,
    note?: string | null,
  ): LotUpdateResult;
  updateInwardEntryWithAudit(
    clientId: string,
    entryId: string,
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
  updateOutwardEntryWithAudit(
    clientId: string,
    entryId: string,
    entryDate: number,
    challanNumber: string,
    marka: string,
    than: number,
    note?: string | null,
  ): LotUpdateResult;
  deleteLedgerEntryWithAudit(clientId: string, entryId: string): LotUpdateResult;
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
      const canonicalNames = new Map<string, string>();
      const ledgerEntries: LedgerEntry[] = [];

      input.qualityLots.forEach((row, index) => {
        const cleanMarka = row.qualityName.trim();
        const key = cleanMarka.toLowerCase();
        const canonical = canonicalNames.get(key) ?? cleanMarka;
        canonicalNames.set(key, canonical);
        const refNumber = row.lrNumber.trim() || 'Opening stock';
        ledgerEntries.push({
          id: generateUuid(),
          type: LedgerEntryType.INWARD,
          date: entryDate,
          refNumber,
          marka: canonical,
          than: row.lotsSent,
          note: null,
          createdAt: now + index,
        });
      });

      const rebuilt = rebuildClientFromLedger(
        {
          id: clientId,
          firmName: input.firmName,
          personName: input.personName,
          lrNumber: '',
          createdAt: entryDate,
          lotsSent: 0,
          lotsProcessed: 0,
          qualityLots: [],
          ledgerEntries,
          isDeleted: false,
          updatedAt: now,
        },
        now,
      );
      draft.clients.push(rebuilt);

      const breakdown = rebuilt.qualityLots
        .map((q) => `${q.qualityName}: ${q.lotsSent}`)
        .join(', ');
      const lrSuffix = rebuilt.lrNumber ? ` · LR: ${rebuilt.lrNumber}` : '';
      draft.auditLogs.push({
        id: draft.nextAuditId++,
        clientId: rebuilt.id,
        clientName: rebuilt.firmName,
        action: AuditAction.CLIENT_CREATED,
        oldValue: '0',
        newValue: String(rebuilt.lotsSent),
        note: `Initial intake from ${input.personName}${lrSuffix}${breakdown ? ` · ${breakdown}` : ''}`,
        timestamp: now,
      });
      return rebuilt;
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
      const prevClient = draft.clients[cIdx];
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
      const existingBucket = prevClient.qualityLots.find(
        (q) => q.qualityName.trim().toLowerCase() === cleanMarka.toLowerCase(),
      );
      const displayMarka = existingBucket?.qualityName ?? cleanMarka;
      const oldSent = existingBucket?.lotsSent ?? 0;
      const cleanRef = lrNumber.trim() || 'Opening stock';
      const cleanNote = note?.trim() || null;

      prevClient.ledgerEntries.push({
        id: generateUuid(),
        type: LedgerEntryType.INWARD,
        date: entryDate,
        refNumber: cleanRef,
        marka: displayMarka,
        than,
        note: cleanNote,
        createdAt: now,
      });

      const rebuilt = rebuildClientFromLedger(prevClient, now);
      draft.clients[cIdx] = rebuilt;

      const auditNote = cleanNote
        ? `Inward LR ${cleanRef} (+${than} Than) · ${cleanNote}`
        : `Inward LR ${cleanRef} (+${than} Than)`;

      draft.auditLogs.push({
        id: draft.nextAuditId++,
        clientId: rebuilt.id,
        clientName: rebuilt.firmName,
        action: AuditAction.LOTS_SENT_CHANGED,
        oldValue: `${displayMarka}: ${oldSent}`,
        newValue: `${displayMarka}: ${oldSent + than}`,
        note: auditNote,
        timestamp: now,
      });

      return { ok: true, client: rebuilt, changed: true };
    });
  }

  updateInwardEntryWithAudit(
    clientId: string,
    entryId: string,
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
      const prevClient = draft.clients[cIdx];
      const eIdx = prevClient.ledgerEntries.findIndex(
        (e) => e.id === entryId && e.type === LedgerEntryType.INWARD,
      );
      if (eIdx === -1) {
        return { ok: false, reason: 'NOT_FOUND', message: 'Inward entry could not be found.' };
      }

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

      const oldEntry = prevClient.ledgerEntries[eIdx];
      const existingBucket = prevClient.qualityLots.find(
        (q) => q.qualityName.trim().toLowerCase() === cleanMarka.toLowerCase(),
      );
      const displayMarka = existingBucket?.qualityName ?? cleanMarka;
      const cleanRef = lrNumber.trim() || 'Opening stock';
      const cleanNote = note?.trim() || null;

      const candidateEntries = prevClient.ledgerEntries.map((e) =>
        e.id === entryId
          ? {
              ...e,
              date: entryDate,
              refNumber: cleanRef,
              marka: displayMarka,
              than,
              note: cleanNote,
            }
          : e,
      );

      const validation = validateLedgerConsistency(candidateEntries);
      if (!validation.ok) {
        return {
          ok: false,
          reason: 'RULE_VIOLATION',
          violation: LotRuleViolation.EXCEEDS_LOTS_SENT,
          message: validation.message,
        };
      }

      const now = Date.now();
      prevClient.ledgerEntries = candidateEntries;
      const rebuilt = rebuildClientFromLedger(prevClient, now);
      draft.clients[cIdx] = rebuilt;

      const notePrefix = `Edited Inward LR ${cleanRef}`;
      draft.auditLogs.push({
        id: draft.nextAuditId++,
        clientId: rebuilt.id,
        clientName: rebuilt.firmName,
        action: AuditAction.LOTS_SENT_CHANGED,
        oldValue: `${oldEntry.marka} (${oldEntry.refNumber}): ${oldEntry.than}`,
        newValue: `${displayMarka} (${cleanRef}): ${than}`,
        note: cleanNote ? `${notePrefix} · ${cleanNote}` : notePrefix,
        timestamp: now,
      });

      return { ok: true, client: rebuilt, changed: true };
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
      const prevClient = draft.clients[cIdx];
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

      const quality = prevClient.qualityLots.find(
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
      const cleanNote = note?.trim() || null;

      prevClient.ledgerEntries.push({
        id: generateUuid(),
        type: LedgerEntryType.OUTWARD,
        date: entryDate,
        refNumber: cleanChallan,
        marka: quality.qualityName,
        than,
        note: cleanNote,
        createdAt: now,
      });

      const rebuilt = rebuildClientFromLedger(prevClient, now);
      draft.clients[cIdx] = rebuilt;

      const auditNote = cleanNote
        ? `Outward CH #${cleanChallan} (${than} Than) · ${cleanNote}`
        : `Outward CH #${cleanChallan} (${than} Than)`;

      draft.auditLogs.push({
        id: draft.nextAuditId++,
        clientId: rebuilt.id,
        clientName: rebuilt.firmName,
        action: AuditAction.LOTS_PROCESSED_CHANGED,
        oldValue: `${quality.qualityName}: ${oldProcessed}`,
        newValue: `${quality.qualityName}: ${oldProcessed + than}`,
        note: auditNote,
        timestamp: now,
      });

      return { ok: true, client: rebuilt, changed: true };
    });
  }

  updateOutwardEntryWithAudit(
    clientId: string,
    entryId: string,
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
      const prevClient = draft.clients[cIdx];
      const eIdx = prevClient.ledgerEntries.findIndex(
        (e) => e.id === entryId && e.type === LedgerEntryType.OUTWARD,
      );
      if (eIdx === -1) {
        return { ok: false, reason: 'NOT_FOUND', message: 'Outward challan could not be found.' };
      }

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

      const quality = prevClient.qualityLots.find(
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

      const oldEntry = prevClient.ledgerEntries[eIdx];
      const cleanNote = note?.trim() || null;
      const candidateEntries = prevClient.ledgerEntries.map((e) =>
        e.id === entryId
          ? {
              ...e,
              date: entryDate,
              refNumber: cleanChallan,
              marka: quality.qualityName,
              than,
              note: cleanNote,
            }
          : e,
      );

      const validation = validateLedgerConsistency(candidateEntries);
      if (!validation.ok) {
        return {
          ok: false,
          reason: 'RULE_VIOLATION',
          violation: LotRuleViolation.EXCEEDS_LOTS_SENT,
          message: validation.message,
        };
      }

      const now = Date.now();
      prevClient.ledgerEntries = candidateEntries;
      const rebuilt = rebuildClientFromLedger(prevClient, now);
      draft.clients[cIdx] = rebuilt;

      const notePrefix = `Edited Outward CH #${cleanChallan}`;
      draft.auditLogs.push({
        id: draft.nextAuditId++,
        clientId: rebuilt.id,
        clientName: rebuilt.firmName,
        action: AuditAction.LOTS_PROCESSED_CHANGED,
        oldValue: `${oldEntry.marka} (CH #${oldEntry.refNumber}): ${oldEntry.than}`,
        newValue: `${quality.qualityName} (CH #${cleanChallan}): ${than}`,
        note: cleanNote ? `${notePrefix} · ${cleanNote}` : notePrefix,
        timestamp: now,
      });

      return { ok: true, client: rebuilt, changed: true };
    });
  }

  deleteLedgerEntryWithAudit(clientId: string, entryId: string): LotUpdateResult {
    return this.runInTransaction<LotUpdateResult>((draft) => {
      const cIdx = draft.clients.findIndex((c) => c.id === clientId && !c.isDeleted);
      if (cIdx === -1) {
        return { ok: false, reason: 'NOT_FOUND', message: 'Client record could not be found.' };
      }
      const prevClient = draft.clients[cIdx];
      const target = prevClient.ledgerEntries.find((e) => e.id === entryId);
      if (!target) {
        return { ok: false, reason: 'NOT_FOUND', message: 'Register entry could not be found.' };
      }

      const candidateEntries = prevClient.ledgerEntries.filter((e) => e.id !== entryId);
      const validation = validateLedgerConsistency(candidateEntries);
      if (!validation.ok) {
        return {
          ok: false,
          reason: 'RULE_VIOLATION',
          violation: LotRuleViolation.EXCEEDS_LOTS_SENT,
          message: validation.message,
        };
      }

      const now = Date.now();
      prevClient.ledgerEntries = candidateEntries;
      const rebuilt = rebuildClientFromLedger(prevClient, now);
      draft.clients[cIdx] = rebuilt;

      const isInward = target.type === LedgerEntryType.INWARD;
      draft.auditLogs.push({
        id: draft.nextAuditId++,
        clientId: rebuilt.id,
        clientName: rebuilt.firmName,
        action: isInward ? AuditAction.LOTS_SENT_CHANGED : AuditAction.LOTS_PROCESSED_CHANGED,
        oldValue: `${target.marka} (${isInward ? 'LR ' : 'CH #'}${target.refNumber}): ${target.than}`,
        newValue: `${target.marka}: Deleted`,
        note: isInward
          ? `Deleted Inward LR ${target.refNumber}`
          : `Deleted Outward CH #${target.refNumber}`,
        timestamp: now,
      });

      return { ok: true, client: rebuilt, changed: true };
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
