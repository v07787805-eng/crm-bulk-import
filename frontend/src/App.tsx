import { MantineProvider } from '@mantine/core';
import { Notifications } from '@mantine/notifications';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { Suspense, lazy } from 'react';
import { BrowserRouter, Route, Routes } from 'react-router-dom';
import { AppShellLayout } from './components/layout/AppShellLayout';
import { LoadingTableSkeleton } from './components/common/StateViews';
import { LoginPage } from './pages/LoginPage';
import { NotFoundPage } from './pages/NotFoundPage';
import { RegisterPage } from './pages/RegisterPage';
import { ProtectedRoute } from './routes/ProtectedRoute';
import { appTheme } from './styles/theme';

const DashboardPage = lazy(() =>
  import('./pages/DashboardPage').then((m) => ({ default: m.DashboardPage }))
);
const ImportPage = lazy(() =>
  import('./pages/ImportPage').then((m) => ({ default: m.ImportPage }))
);
const ImportJobsPage = lazy(() =>
  import('./pages/ImportJobsPage').then((m) => ({ default: m.ImportJobsPage }))
);
const ImportJobDetailsPage = lazy(() =>
  import('./pages/ImportJobDetailsPage').then((m) => ({
    default: m.ImportJobDetailsPage,
  }))
);
const FailedImportsPage = lazy(() =>
  import('./pages/FailedImportsPage').then((m) => ({
    default: m.FailedImportsPage,
  }))
);
const FieldMappingsPage = lazy(() =>
  import('./pages/FieldMappingsPage').then((m) => ({
    default: m.FieldMappingsPage,
  }))
);
const SettingsPage = lazy(() =>
  import('./pages/SettingsPage').then((m) => ({ default: m.SettingsPage }))
);

const queryClient = new QueryClient({
  defaultOptions: {
    queries: {
      retry: 1,
      staleTime: 10000,
      refetchOnWindowFocus: false,
    },
  },
});

export function App() {
  return (
    <QueryClientProvider client={queryClient}>
      <MantineProvider theme={appTheme} forceColorScheme="light">
        <Notifications position="top-right" />
        <BrowserRouter>
          <Suspense fallback={<LoadingTableSkeleton rows={6} />}>
            <Routes>
              <Route path="/login" element={<LoginPage />} />
              <Route path="/register" element={<RegisterPage />} />

              <Route element={<ProtectedRoute />}>
                <Route element={<AppShellLayout />}>
                  <Route path="/" element={<DashboardPage />} />
                  <Route path="/imports/new" element={<ImportPage />} />
                  <Route path="/imports" element={<ImportJobsPage />} />
                  <Route path="/imports/failed" element={<FailedImportsPage />} />
                  <Route path="/imports/:id" element={<ImportJobDetailsPage />} />
                  <Route path="/mappings" element={<FieldMappingsPage />} />
                  <Route path="/settings" element={<SettingsPage />} />
                </Route>
              </Route>

              <Route path="*" element={<NotFoundPage />} />
            </Routes>
          </Suspense>
        </BrowserRouter>
      </MantineProvider>
    </QueryClientProvider>
  );
}

export default App;
