import { adminAuthService } from '../data/adminAuth';
import { ClientStore, factoryRepository } from '../data/repository';
import {
  AuditLog,
  Client,
  ClientSummary,
  SortOrder,
  getLotsPending,
} from '../types/models';
import { buildClientConfirmationPdfBytes } from '../utils/clientConfirmationPdf';
import { buildAuditCsv, buildClientsCsv } from '../utils/format';
import { LotUpdateResult } from './lotRules';

export interface AdminGate {
  isAdminSession(): boolean;
}

export interface QualityLotDraft {
  id: string;
  lrNumber: string;
  qualityName: string;
  lotsSentRaw: string;
}

export interface QualityLotRowError {
  qualityName?: string;
  lotsSent?: string;
}

export interface ClientValidationErrors {
  firmName?: string;
  personName?: string;
  lotsSent?: string;
  qualitiesGeneral?: string;
  qualityRows?: Record<number, QualityLotRowError>;
  duplicate?: string;
}

export type ClientMutationResult<T = Client> =
  | { ok: true; value: T }
  | { ok: false; reason: 'UNAUTHORIZED'; message: string }
  | { ok: false; reason: 'NOT_FOUND'; message: string }
  | { ok: false; reason: 'VALIDATION'; errors: ClientValidationErrors };

/**
 * ObserveClients(query, sort): filters active clients by firm or person name
 * and sorts by Name A-Z, Newest first, or Most pending first.
 */
export function observeClients(
  clients: Client[],
  query: string,
  sort: SortOrder,
): Client[] {
  const normalizedQuery = query.trim().toLowerCase();
  const active = clients.filter((c) => !c.isDeleted);
  const filtered = normalizedQuery
    ? active.filter(
        (c) =>
          c.firmName.toLowerCase().includes(normalizedQuery) ||
          c.personName.toLowerCase().includes(normalizedQuery) ||
          (c.lrNumber ?? '').toLowerCase().includes(normalizedQuery) ||
          c.qualityLots.some((q) => q.qualityName.toLowerCase().includes(normalizedQuery)) ||
          (c.ledgerEntries ?? []).some(
            (e) =>
              e.refNumber.toLowerCase().includes(normalizedQuery) ||
              e.marka.toLowerCase().includes(normalizedQuery),
          ),
      )
    : active;

  return [...filtered].sort((a, b) => {
    if (sort === SortOrder.NAME) {
      return a.firmName.localeCompare(b.firmName, undefined, { sensitivity: 'base' });
    }
    if (sort === SortOrder.NEWEST) {
      return b.createdAt - a.createdAt || a.firmName.localeCompare(b.firmName);
    }
    return (
      getLotsPending(b) - getLotsPending(a) ||
      a.firmName.localeCompare(b.firmName, undefined, { sensitivity: 'base' })
    );
  });
}

/**
 * ObserveClientSummary: computes aggregate dashboard metrics across active clients.
 */
export function observeClientSummary(clients: Client[]): ClientSummary {
  return clients.reduce<ClientSummary>(
    (acc, client) => {
      if (client.isDeleted) return acc;
      acc.totalClients += 1;
      acc.totalLotsSent += client.lotsSent;
      acc.totalLotsProcessed += client.lotsProcessed;
      acc.totalLotsPending += getLotsPending(client);
      return acc;
    },
    {
      totalClients: 0,
      totalLotsSent: 0,
      totalLotsProcessed: 0,
      totalLotsPending: 0,
    },
  );
}

export interface CreateClientParams {
  firmName: string;
  personName: string;
  lrNumber?: string;
  createdAt: number;
  qualityLots: Array<{ qualityName: string; lotsSentRaw: string | number; lrNumber?: string }>;
}

export function createClientUseCase(
  params: CreateClientParams,
  deps: { store: ClientStore; auth: AdminGate } = {
    store: factoryRepository,
    auth: adminAuthService,
  },
): ClientMutationResult<Client> {
  if (!deps.auth.isAdminSession()) {
    return {
      ok: false,
      reason: 'UNAUTHORIZED',
      message: 'Admin login is required to create clients.',
    };
  }

  const firmName = params.firmName.trim();
  const personName = params.personName.trim();
  const errors: ClientValidationErrors = {};

  if (!firmName) {
    errors.firmName = 'Firm name is required.';
  }
  if (!personName) {
    errors.personName = 'Contact person name is required.';
  }

  const rowErrors: Record<number, QualityLotRowError> = {};
  const validatedQualities: Array<{ qualityName: string; lotsSent: number; lrNumber?: string }> = [];

  if (!params.qualityLots || params.qualityLots.length === 0) {
    errors.qualitiesGeneral = 'Add at least one inward / Marka entry.';
  } else {
    params.qualityLots.forEach((row, index) => {
      const qName = row.qualityName.trim();
      const rawStr = String(row.lotsSentRaw).trim();
      const parsedLots = /^\d+$/.test(rawStr) ? Number(rawStr) : NaN;
      const err: QualityLotRowError = {};

      if (!qName) {
        err.qualityName = 'Enter a Marka / quality name.';
      }

      if (!Number.isInteger(parsedLots) || parsedLots < 0) {
        err.lotsSent = 'Enter 0 or more.';
      }

      if (err.qualityName || err.lotsSent) {
        rowErrors[index] = err;
      } else {
        validatedQualities.push({
          qualityName: qName,
          lotsSent: parsedLots,
          lrNumber: row.lrNumber?.trim() || '',
        });
      }
    });
  }

  if (Object.keys(rowErrors).length > 0) {
    errors.qualityRows = rowErrors;
  }

  if (Object.keys(errors).length > 0) {
    return { ok: false, reason: 'VALIDATION', errors };
  }

  if (deps.store.hasActiveDuplicate(firmName, personName)) {
    return {
      ok: false,
      reason: 'VALIDATION',
      errors: {
        duplicate: `A client for "${firmName}" (${personName}) already exists.`,
      },
    };
  }

  const created = deps.store.insertClientWithAudit({
    firmName,
    personName,
    lrNumber: (params.lrNumber ?? '').trim(),
    createdAt: params.createdAt,
    qualityLots: validatedQualities,
  });

  return { ok: true, value: created };
}

export interface UpdateClientParams {
  id: string;
  firmName: string;
  personName: string;
  lrNumber?: string;
  createdAt: number;
}

export function updateClientUseCase(
  params: UpdateClientParams,
  deps: { store: ClientStore; auth: AdminGate } = {
    store: factoryRepository,
    auth: adminAuthService,
  },
): ClientMutationResult<Client> {
  if (!deps.auth.isAdminSession()) {
    return {
      ok: false,
      reason: 'UNAUTHORIZED',
      message: 'Admin login is required to edit clients.',
    };
  }

  const existing = deps.store.getClientById(params.id);
  if (!existing) {
    return {
      ok: false,
      reason: 'NOT_FOUND',
      message: 'Client record could not be found.',
    };
  }

  const firmName = params.firmName.trim();
  const personName = params.personName.trim();
  const errors: ClientValidationErrors = {};

  if (!firmName) {
    errors.firmName = 'Firm name is required.';
  }
  if (!personName) {
    errors.personName = 'Contact person name is required.';
  }

  if (Object.keys(errors).length > 0) {
    return { ok: false, reason: 'VALIDATION', errors };
  }

  if (deps.store.hasActiveDuplicate(firmName, personName, params.id)) {
    return {
      ok: false,
      reason: 'VALIDATION',
      errors: {
        duplicate: `Another active client for "${firmName}" (${personName}) already exists.`,
      },
    };
  }

  const updated = deps.store.updateClientWithAudit({
    id: params.id,
    firmName,
    personName,
    lrNumber: (params.lrNumber ?? '').trim(),
    createdAt: params.createdAt,
  });

  return { ok: true, value: updated };
}

export function deleteClientUseCase(
  clientId: string,
  deps: { store: ClientStore; auth: AdminGate } = {
    store: factoryRepository,
    auth: adminAuthService,
  },
): ClientMutationResult<void> {
  if (!deps.auth.isAdminSession()) {
    return {
      ok: false,
      reason: 'UNAUTHORIZED',
      message: 'Admin login is required to delete clients.',
    };
  }

  const existing = deps.store.getClientById(clientId);
  if (!existing) {
    return {
      ok: false,
      reason: 'NOT_FOUND',
      message: 'Client record could not be found.',
    };
  }

  deps.store.softDeleteClientWithAudit(clientId);
  return { ok: true, value: undefined };
}

export function setLotsProcessedUseCase(
  params: { clientId: string; newValue: number; note?: string | null },
  deps: { store: ClientStore; auth: AdminGate } = {
    store: factoryRepository,
    auth: adminAuthService,
  },
): LotUpdateResult {
  if (!deps.auth.isAdminSession()) {
    return {
      ok: false,
      reason: 'UNAUTHORIZED',
      message: 'Admin login is required to update processed lots.',
    };
  }
  return deps.store.setLotsProcessedWithAudit(params.clientId, params.newValue, params.note);
}

export function adjustLotsProcessedUseCase(
  params: { clientId: string; delta: number; note?: string | null },
  deps: { store: ClientStore; auth: AdminGate } = {
    store: factoryRepository,
    auth: adminAuthService,
  },
): LotUpdateResult {
  if (!deps.auth.isAdminSession()) {
    return {
      ok: false,
      reason: 'UNAUTHORIZED',
      message: 'Admin login is required to adjust processed lots.',
    };
  }
  return deps.store.adjustLotsProcessedWithAudit(params.clientId, params.delta, params.note);
}

export function setLotsSentUseCase(
  params: { clientId: string; newValue: number; note?: string | null },
  deps: { store: ClientStore; auth: AdminGate } = {
    store: factoryRepository,
    auth: adminAuthService,
  },
): LotUpdateResult {
  if (!deps.auth.isAdminSession()) {
    return {
      ok: false,
      reason: 'UNAUTHORIZED',
      message: 'Admin login is required to update lots sent.',
    };
  }
  return deps.store.setLotsSentWithAudit(params.clientId, params.newValue, params.note);
}

export function setQualityLotsProcessedUseCase(
  params: { clientId: string; qualityLotId: string; newValue: number; note?: string | null },
  deps: { store: ClientStore; auth: AdminGate } = {
    store: factoryRepository,
    auth: adminAuthService,
  },
): LotUpdateResult {
  if (!deps.auth.isAdminSession()) {
    return {
      ok: false,
      reason: 'UNAUTHORIZED',
      message: 'Admin login is required to update processed lots.',
    };
  }
  return deps.store.setQualityLotsProcessedWithAudit(
    params.clientId,
    params.qualityLotId,
    params.newValue,
    params.note,
  );
}

export function adjustQualityLotsProcessedUseCase(
  params: { clientId: string; qualityLotId: string; delta: number; note?: string | null },
  deps: { store: ClientStore; auth: AdminGate } = {
    store: factoryRepository,
    auth: adminAuthService,
  },
): LotUpdateResult {
  if (!deps.auth.isAdminSession()) {
    return {
      ok: false,
      reason: 'UNAUTHORIZED',
      message: 'Admin login is required to adjust processed lots.',
    };
  }
  return deps.store.adjustQualityLotsProcessedWithAudit(
    params.clientId,
    params.qualityLotId,
    params.delta,
    params.note,
  );
}

export function setQualityLotsSentUseCase(
  params: { clientId: string; qualityLotId: string; newValue: number; note?: string | null },
  deps: { store: ClientStore; auth: AdminGate } = {
    store: factoryRepository,
    auth: adminAuthService,
  },
): LotUpdateResult {
  if (!deps.auth.isAdminSession()) {
    return {
      ok: false,
      reason: 'UNAUTHORIZED',
      message: 'Admin login is required to update lots sent.',
    };
  }
  return deps.store.setQualityLotsSentWithAudit(
    params.clientId,
    params.qualityLotId,
    params.newValue,
    params.note,
  );
}

export function addQualityLotUseCase(
  params: { clientId: string; qualityName: string; lotsSent: number; note?: string | null },
  deps: { store: ClientStore; auth: AdminGate } = {
    store: factoryRepository,
    auth: adminAuthService,
  },
): LotUpdateResult {
  if (!deps.auth.isAdminSession()) {
    return {
      ok: false,
      reason: 'UNAUTHORIZED',
      message: 'Admin login is required to add a quality lot.',
    };
  }
  return deps.store.addQualityLotWithAudit(
    params.clientId,
    params.qualityName,
    params.lotsSent,
    params.note,
  );
}

export function recordInwardEntryUseCase(
  params: {
    clientId: string;
    entryDate: number;
    lrNumber: string;
    marka: string;
    than: number;
    note?: string | null;
  },
  deps: { store: ClientStore; auth: AdminGate } = {
    store: factoryRepository,
    auth: adminAuthService,
  },
): LotUpdateResult {
  if (!deps.auth.isAdminSession()) {
    return {
      ok: false,
      reason: 'UNAUTHORIZED',
      message: 'Admin login is required to record inward LR entries.',
    };
  }
  return deps.store.recordInwardEntryWithAudit(
    params.clientId,
    params.entryDate,
    params.lrNumber,
    params.marka,
    params.than,
    params.note,
  );
}

export function recordOutwardEntryUseCase(
  params: {
    clientId: string;
    entryDate: number;
    challanNumber: string;
    marka: string;
    than: number;
    note?: string | null;
  },
  deps: { store: ClientStore; auth: AdminGate } = {
    store: factoryRepository,
    auth: adminAuthService,
  },
): LotUpdateResult {
  if (!deps.auth.isAdminSession()) {
    return {
      ok: false,
      reason: 'UNAUTHORIZED',
      message: 'Admin login is required to record outward challans.',
    };
  }
  return deps.store.recordOutwardEntryWithAudit(
    params.clientId,
    params.entryDate,
    params.challanNumber,
    params.marka,
    params.than,
    params.note,
  );
}

export type CsvExportResult =
  | { ok: true; csv: string; filename: string; rowCount: number }
  | { ok: false; reason: 'UNAUTHORIZED' | 'EMPTY'; message: string };

export function exportClientsCsvUseCase(
  deps: { store: ClientStore; auth: AdminGate } = {
    store: factoryRepository,
    auth: adminAuthService,
  },
): CsvExportResult {
  if (!deps.auth.isAdminSession()) {
    return {
      ok: false,
      reason: 'UNAUTHORIZED',
      message: 'Admin login is required to export clients CSV.',
    };
  }
  const active = deps.store.getSnapshot().clients.filter((c) => !c.isDeleted);
  if (active.length === 0) {
    return {
      ok: false,
      reason: 'EMPTY',
      message: 'No active clients available to export.',
    };
  }
  const stamp = new Date().toISOString().slice(0, 10);
  return {
    ok: true,
    csv: buildClientsCsv(active),
    filename: `factory-audit-clients-${stamp}.csv`,
    rowCount: active.length,
  };
}

export function exportAuditLogCsvUseCase(
  filteredLogs: AuditLog[],
  deps: { auth: AdminGate } = { auth: adminAuthService },
): CsvExportResult {
  if (!deps.auth.isAdminSession()) {
    return {
      ok: false,
      reason: 'UNAUTHORIZED',
      message: 'Admin login is required to export audit log CSV.',
    };
  }
  if (filteredLogs.length === 0) {
    return {
      ok: false,
      reason: 'EMPTY',
      message: 'No audit entries match the current filters.',
    };
  }
  const stamp = new Date().toISOString().slice(0, 10);
  return {
    ok: true,
    csv: buildAuditCsv(filteredLogs),
    filename: `factory-audit-log-${stamp}.csv`,
    rowCount: filteredLogs.length,
  };
}

export type PdfExportResult =
  | { ok: true; pdfBytes: Uint8Array; filename: string; firmName: string; rowCount: number }
  | { ok: false; reason: 'UNAUTHORIZED' | 'NOT_FOUND'; message: string };

export function exportClientConfirmationPdfUseCase(
  clientId: string,
  deps: { store: ClientStore; auth: AdminGate } = {
    store: factoryRepository,
    auth: adminAuthService,
  },
): PdfExportResult {
  if (!deps.auth.isAdminSession()) {
    return {
      ok: false,
      reason: 'UNAUTHORIZED',
      message: 'Admin login is required to download client confirmation PDF.',
    };
  }
  const snapshot = deps.store.getSnapshot();
  const client = snapshot.clients.find((c) => c.id === clientId && !c.isDeleted);
  if (!client) {
    return {
      ok: false,
      reason: 'NOT_FOUND',
      message: 'Client record could not be found.',
    };
  }
  const clientLogs = snapshot.auditLogs.filter((l) => l.clientId === client.id);
  const now = Date.now();
  const stamp = new Date(now).toISOString().slice(0, 10).replace(/-/g, '');
  const slug =
    client.firmName
      .trim()
      .replace(/[^A-Za-z0-9]+/g, '_')
      .replace(/^_+|_+$/g, '')
      .slice(0, 40) || 'client';
  const filename = `Client_Confirmation_${slug}_${stamp}.pdf`;

  return {
    ok: true,
    pdfBytes: buildClientConfirmationPdfBytes(client, clientLogs, now),
    filename,
    firmName: client.firmName,
    rowCount: clientLogs.length,
  };
}
