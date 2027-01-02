import type { ReactNode } from 'react';
import { NavLink } from 'react-router';
import { OnlyWithRole, useMay } from '../auth/access';
import { EmergencyAccessBar } from '../auth/EmergencyAccessBar';
import { SignedInAs, SignInEnded } from '../auth/SignInBar';
import { OffshoreAlarms } from '../features/offshore/OffshoreAlarms';
import { TerrainWarnings } from '../features/terrain/TerrainWarnings';
import { useViews } from './views';

interface AppShellProps {
  children: ReactNode;
}

/**
 * Top-level operator console layout with accessible navigation and non-navigation notice
 * (Sub-Task 1.5.3).
 */
export function AppShell({ children }: AppShellProps) {
  const seesPicture = useMay('SEE_PICTURE');
  const seesRestricted = useMay('SEE_RESTRICTED');
  const views = useViews();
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
          {views.map(({ path, name }) => (
            <NavLink
              key={path}
              to={path}
              className={({ isActive }) =>
                isActive ? 'ht-nav-link ht-nav-link-active' : 'ht-nav-link'
              }
            >
              {name}
            </NavLink>
          ))}
        </nav>

        <SignedInAs />
      </header>

      <SignInEnded />
      <EmergencyAccessBar />
      {seesPicture && (
        <>
          <OffshoreAlarms />
          <TerrainWarnings />
          {/* Always, so that it never tells whether there is something right now. */}
          {!seesRestricted && (
            <p className="ht-release-note">
              You see open data only. There may be more aircraft and areas than these pages show.
            </p>
          )}
        </>
      )}

      <main id="main-content" className="ht-main" tabIndex={-1}>
        <OnlyWithRole>{children}</OnlyWithRole>
      </main>
    </div>
  );
}
