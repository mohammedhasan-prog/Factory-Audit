import { useCallback, useEffect, useState } from 'react';
import { AdminLoginScreen } from './components/AdminLoginScreen';
import { AuditLogScreen } from './components/AuditLogScreen';
import { ChangePinScreen } from './components/ChangePinScreen';
import { ClientDetailScreen } from './components/ClientDetailScreen';
import { ClientFormScreen } from './components/ClientFormScreen';
import { ClientListScreen } from './components/ClientListScreen';
import { AdminAuthSnapshot, adminAuthService } from './data/adminAuth';
import { FactorySnapshot, factoryRepository } from './data/repository';
import {
  addQualityLotUseCase,
  adjustQualityLotsProcessedUseCase,
  createClientUseCase,
  deleteClientUseCase,
  exportAuditLogCsvUseCase,
  exportClientConfirmationPdfUseCase,
  exportClientsCsvUseCase,
  recordInwardEntryUseCase,
  recordOutwardEntryUseCase,
  setQualityLotsProcessedUseCase,
  setQualityLotsSentUseCase,
  updateClientUseCase,
} from './domain/clientUseCases';
import { AppRoute } from './types/models';

const STORAGE_KEY_THEME = 'factory_audit_theme_v1';

function parseHashRoute(): AppRoute {
  const raw = window.location.hash.replace(/^#\/?/, '');
  if (!raw || raw === 'ClientList') return { name: 'ClientList' };
  if (raw === 'AuditLog') return { name: 'AuditLog' };
  if (raw === 'AdminLogin') return { name: 'AdminLogin' };
  if (raw === 'ChangePin') return { name: 'ChangePin' };
  if (raw.startsWith('ClientDetail/')) {
    const id = decodeURIComponent(raw.slice('ClientDetail/'.length));
    if (id) return { name: 'ClientDetail', id };
  }
  if (raw === 'ClientForm' || raw.startsWith('ClientForm?')) {
    const query = raw.includes('?') ? raw.slice(raw.indexOf('?') + 1) : '';
    const params = new URLSearchParams(query);
    const id = params.get('id') || undefined;
    return { name: 'ClientForm', id };
  }
  return { name: 'ClientList' };
}

function serializeRoute(route: AppRoute): string {
  switch (route.name) {
    case 'ClientList':
      return '#/ClientList';
    case 'ClientDetail':
      return `#/ClientDetail/${encodeURIComponent(route.id)}`;
    case 'ClientForm':
      return route.id ? `#/ClientForm?id=${encodeURIComponent(route.id)}` : '#/ClientForm';
    case 'AuditLog':
      return '#/AuditLog';
    case 'AdminLogin':
      return '#/AdminLogin';
    case 'ChangePin':
      return '#/ChangePin';
  }
}

export default function App() {
  const [route, setRoute] = useState<AppRoute>(() => parseHashRoute());
  const [auth, setAuth] = useState<AdminAuthSnapshot>(() => adminAuthService.getSnapshot());
  const [data, setData] = useState<FactorySnapshot>(() => factoryRepository.getSnapshot());
  const [isDark, setIsDark] = useState<boolean>(() => {
    try {
      const saved = localStorage.getItem(STORAGE_KEY_THEME);
      if (saved === 'dark') return true;
      if (saved === 'light') return false;
      return window.matchMedia?.('(prefers-color-scheme: dark)').matches ?? false;
    } catch {
      return false;
    }
  });

  useEffect(() => {
    document.documentElement.classList.toggle('dark', isDark);
    try {
      localStorage.setItem(STORAGE_KEY_THEME, isDark ? 'dark' : 'light');
    } catch {
      // Ignore storage errors
    }
  }, [isDark]);

  useEffect(() => {
    const unsubAuth = adminAuthService.subscribe(setAuth);
    const unsubData = factoryRepository.subscribe(setData);
    return () => {
      unsubAuth();
      unsubData();
    };
  }, []);

  useEffect(() => {
    const onHashChange = () => setRoute(parseHashRoute());
    window.addEventListener('hashchange', onHashChange);
    return () => window.removeEventListener('hashchange', onHashChange);
  }, []);

  const navigate = useCallback((next: AppRoute) => {
    setRoute(next);
    const targetHash = serializeRoute(next);
    if (window.location.hash !== targetHash) {
      window.location.hash = targetHash;
    }
  }, []);

  const toggleTheme = useCallback(() => setIsDark((prev) => !prev), []);

  // Guard admin-only routes if viewer navigates directly via hash
  useEffect(() => {
    if ((route.name === 'ClientForm' || route.name === 'ChangePin') && !auth.isAdmin) {
      navigate({ name: 'AdminLogin' });
    }
  }, [auth.isAdmin, navigate, route.name]);

  const renderScreen = () => {
    if (route.name === 'AdminLogin') {
      return (
        <AdminLoginScreen
          auth={auth}
          isDark={isDark}
          onToggleTheme={toggleTheme}
          onBack={() => navigate({ name: 'ClientList' })}
          onAuthenticated={() => navigate({ name: 'ClientList' })}
        />
      );
    }

    if (route.name === 'ChangePin') {
      return (
        <ChangePinScreen
          onBack={() => navigate({ name: 'ClientList' })}
          onPinChanged={() => navigate({ name: 'ClientList' })}
        />
      );
    }

    if (route.name === 'AuditLog') {
      return (
        <AuditLogScreen
          auditLogs={data.auditLogs}
          isAdmin={auth.isAdmin}
          onExportCsv={(filteredLogs) => exportAuditLogCsvUseCase(filteredLogs)}
          onBack={() => navigate({ name: 'ClientList' })}
        />
      );
    }

    if (route.name === 'ClientForm') {
      const existingClient = route.id
        ? factoryRepository.getClientById(route.id)
        : undefined;

      return (
        <ClientFormScreen
          existingClient={existingClient}
          onCancel={() =>
            existingClient
              ? navigate({ name: 'ClientDetail', id: existingClient.id })
              : navigate({ name: 'ClientList' })
          }
          onCreate={(formData) => {
            const result = createClientUseCase(formData);
            if (result.ok) {
              navigate({ name: 'ClientDetail', id: result.value.id });
            }
            return result;
          }}
          onUpdate={(formData) => {
            const result = updateClientUseCase(formData);
            if (result.ok) {
              navigate({ name: 'ClientDetail', id: result.value.id });
            }
            return result;
          }}
        />
      );
    }

    if (route.name === 'ClientDetail') {
      const client = data.clients.find((c) => c.id === route.id);
      if (client) {
        const clientLogs = data.auditLogs
          .filter((l) => l.clientId === client.id)
          .slice(0, 10);
        return (
          <ClientDetailScreen
            client={client}
            auditLogs={clientLogs}
            isAdmin={auth.isAdmin}
            isDark={isDark}
            onToggleTheme={toggleTheme}
            onBack={() => navigate({ name: 'ClientList' })}
            onEdit={() => navigate({ name: 'ClientForm', id: client.id })}
            onDelete={() => {
              const result = deleteClientUseCase(client.id);
              if (result.ok) {
                navigate({ name: 'ClientList' });
              }
              return result;
            }}
            onSetQualityLotsProcessed={(qualityLotId, newValue, note) =>
              setQualityLotsProcessedUseCase({
                clientId: client.id,
                qualityLotId,
                newValue,
                note,
              })
            }
            onAdjustQualityLotsProcessed={(qualityLotId, delta, note) =>
              adjustQualityLotsProcessedUseCase({
                clientId: client.id,
                qualityLotId,
                delta,
                note,
              })
            }
            onSetQualityLotsSent={(qualityLotId, newValue, note) =>
              setQualityLotsSentUseCase({
                clientId: client.id,
                qualityLotId,
                newValue,
                note,
              })
            }
            onAddQualityLot={(qualityName, lotsSent, note) =>
              addQualityLotUseCase({
                clientId: client.id,
                qualityName,
                lotsSent,
                note,
              })
            }
            onRecordInwardEntry={(params) =>
              recordInwardEntryUseCase({
                clientId: client.id,
                ...params,
              })
            }
            onRecordOutwardEntry={(params) =>
              recordOutwardEntryUseCase({
                clientId: client.id,
                ...params,
              })
            }
            onExportConfirmationPdf={() => exportClientConfirmationPdfUseCase(client.id)}
          />
        );
      }
    }

    return (
      <ClientListScreen
        clients={data.clients}
        isAdmin={auth.isAdmin}
        isDark={isDark}
        onToggleTheme={toggleTheme}
        onOpenClient={(id) => navigate({ name: 'ClientDetail', id })}
        onOpenAddClient={() => navigate({ name: 'ClientForm' })}
        onOpenAuditLog={() => navigate({ name: 'AuditLog' })}
        onOpenAdminLogin={() => navigate({ name: 'AdminLogin' })}
        onOpenChangePin={() => navigate({ name: 'ChangePin' })}
        onExportClientsCsv={() => exportClientsCsvUseCase()}
        onExportClientPdf={(clientId) => exportClientConfirmationPdfUseCase(clientId)}
        onLogout={() => adminAuthService.logout()}
      />
    );
  };

  return (
    <div className="min-h-screen w-full bg-light-surface-container-highest dark:bg-dark-surface-container-lowest sm:py-4 sm:px-4 flex items-stretch sm:items-center justify-center">
      {/* Native Android Material 3 Mobile App Viewport */}
      <div className="relative w-full sm:max-w-[412px] h-screen sm:h-[min(860px,calc(100vh-2rem))] bg-light-surface dark:bg-dark-surface sm:rounded-[28px] sm:border sm:border-light-outline-variant dark:sm:border-dark-outline-variant sm:shadow-2xl overflow-hidden flex flex-col">
        {renderScreen()}
      </div>
    </div>
  );
}
