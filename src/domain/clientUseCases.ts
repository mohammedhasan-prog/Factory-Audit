import { adminAuthService } from '../data/adminAuth';
import { ClientStore, factoryRepository } from '../data/repository';
import {
  AuditLog,
  Client,
  ClientSummary,
  SortOrder,
  getLotsPending,
} from '../types/models';
import { buildAuditCsv, buildClientsCsv } from '../utils/format';
import { LotUpdateResult } from './lotRules';

export interface AdminGate {
  isAdminSession(): boolean;
}

export interface ClientValidationErrors {
  firmName?: string;
  personName?: string;
  lotsSent?: string;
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
          c.personName.toLowerCase().includes(normalizedQuery),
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
  createdAt: number;
  lotsSentRaw: string | number;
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

  const rawStr = String(params.lotsSentRaw).trim();
  const parsedLots = /^\d+$/.test(rawStr) ? Number(rawStr) : NaN;
  if (!Number.isInteger(parsedLots) || parsedLots < 0) {
    errors.lotsSent = 'Enter a whole number of lots (0 or greater).';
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
    createdAt: params.createdAt,
    lotsSent: parsedLots,
  });

  return { ok: true, value: created };
}

export interface UpdateClientParams {
  id: string;
  firmName: string;
  personName: string;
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
