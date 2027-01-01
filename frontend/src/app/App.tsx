import { lazy, Suspense } from 'react';
import { BrowserRouter, Navigate, Route, Routes } from 'react-router';
import { FeedsPage } from '../features/feeds/FeedsPage';
import { OffshorePage } from '../features/offshore/OffshorePage';
import { TrafficPage } from '../features/traffic/TrafficPage';
import { AppShell } from './AppShell';
import { ErrorBoundary } from './ErrorBoundary';

/**
 * Lazy-loaded 3D globe route so CesiumJS/Resium (added in Feature 1.6) is never pulled into the
 * initial startup bundle (Sub-Task 1.5.3).
 */
const GlobePage = lazy(() => import('../features/globe/GlobePage'));

export function App() {
  return (
    <ErrorBoundary scope="application">
      <BrowserRouter>
        <AppShell>
          <Routes>
            <Route path="/" element={<Navigate to="/traffic" replace />} />
            <Route
              path="/traffic"
              element={
                <ErrorBoundary scope="traffic view">
                  <TrafficPage />
                </ErrorBoundary>
              }
            />
            <Route
              path="/globe"
              element={
                <ErrorBoundary scope="3D globe">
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
                </ErrorBoundary>
              }
            />
            <Route
              path="/offshore"
              element={
                <ErrorBoundary scope="offshore flights">
                  <OffshorePage />
                </ErrorBoundary>
              }
            />
            <Route
              path="/feeds"
              element={
                <ErrorBoundary scope="feed status">
                  <FeedsPage />
                </ErrorBoundary>
              }
            />
            <Route path="*" element={<Navigate to="/traffic" replace />} />
          </Routes>
        </AppShell>
      </BrowserRouter>
    </ErrorBoundary>
  );
}
