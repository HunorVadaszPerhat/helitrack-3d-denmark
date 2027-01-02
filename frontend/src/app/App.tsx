import { lazy, Suspense, type ReactNode } from 'react';
import { BrowserRouter, Navigate, Route, Routes } from 'react-router';
import { AccessProvider } from '../auth/access';
import { AuditPage } from '../features/audit/AuditPage';
import { FeedsPage } from '../features/feeds/FeedsPage';
import { OffshorePage } from '../features/offshore/OffshorePage';
import { TrafficPage } from '../features/traffic/TrafficPage';
import { AppShell } from './AppShell';
import { ErrorBoundary } from './ErrorBoundary';
import { useViews } from './views';

/**
 * Lazy-loaded 3D globe route so CesiumJS/Resium (added in Feature 1.6) is never pulled into the
 * initial startup bundle (Sub-Task 1.5.3).
 */
const GlobePage = lazy(() => import('../features/globe/GlobePage'));

const PAGES: Record<string, { scope: string; page: ReactNode }> = {
  '/traffic': { scope: 'traffic view', page: <TrafficPage /> },
  '/globe': {
    scope: '3D globe',
    page: (
      <Suspense
        fallback={
          <section className="ht-panel" aria-busy="true">
            <h1>3D Globe</h1>
            <p>Loading 3D airspace globe module on demand…</p>
          </section>
        }
      >
        <GlobePage />
      </Suspense>
    ),
  },
  '/offshore': { scope: 'offshore flights', page: <OffshorePage /> },
  '/feeds': { scope: 'feed status', page: <FeedsPage /> },
  '/audit': { scope: 'audit trail', page: <AuditPage /> },
};

export function App() {
  return (
    <ErrorBoundary scope="application">
      <BrowserRouter>
        <AccessProvider>
          <AppShell>
            <Views />
          </AppShell>
        </AccessProvider>
      </BrowserRouter>
    </ErrorBoundary>
  );
}

/** An address that is of no use to this user leads to the first page that is. */
function Views() {
  const views = useViews();
  return (
    <Routes>
      {views.map(({ path }) => (
        <Route
          key={path}
          path={path}
          element={<ErrorBoundary scope={PAGES[path]!.scope}>{PAGES[path]!.page}</ErrorBoundary>}
        />
      ))}
      <Route path="*" element={<Navigate to={views[0]!.path} replace />} />
    </Routes>
  );
}
