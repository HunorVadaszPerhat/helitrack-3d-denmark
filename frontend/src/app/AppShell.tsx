import type { ReactNode } from 'react';
import { NavLink } from 'react-router';
import { SignedInAs, SignInEnded } from '../auth/SignInBar';
import { OffshoreAlarms } from '../features/offshore/OffshoreAlarms';
import { TerrainWarnings } from '../features/terrain/TerrainWarnings';

interface AppShellProps {
  children: ReactNode;
}

/**
 * Top-level operator console layout with accessible navigation and non-navigation notice
 * (Sub-Task 1.5.3).
 */
export function AppShell({ children }: AppShellProps) {
  return (
    <div className="ht-shell">
      <a className="ht-skip-link" href="#main-content">
        Skip to main content
      </a>

      <header className="ht-header">
        <div className="ht-brand">
          <span className="ht-brand-title">HeliTrack 3D Denmark</span>
          <span className="ht-badge ht-badge-notice">TRAINING ONLY · NOT FOR NAVIGATION</span>
        </div>

        <nav className="ht-nav" aria-label="Primary views">
          <NavLink
            to="/traffic"
            className={({ isActive }) => (isActive ? 'ht-nav-link ht-nav-link-active' : 'ht-nav-link')}
          >
            Traffic
          </NavLink>
          <NavLink
            to="/globe"
            className={({ isActive }) => (isActive ? 'ht-nav-link ht-nav-link-active' : 'ht-nav-link')}
          >
            3D Globe
          </NavLink>
          <NavLink
            to="/offshore"
            className={({ isActive }) => (isActive ? 'ht-nav-link ht-nav-link-active' : 'ht-nav-link')}
          >
            Offshore
          </NavLink>
          <NavLink
            to="/feeds"
            className={({ isActive }) => (isActive ? 'ht-nav-link ht-nav-link-active' : 'ht-nav-link')}
          >
            Feed Status
          </NavLink>
        </nav>

        <SignedInAs />
      </header>

      <SignInEnded />
      <OffshoreAlarms />
      <TerrainWarnings />

      <main id="main-content" className="ht-main" tabIndex={-1}>
        {children}
      </main>
    </div>
  );
}
