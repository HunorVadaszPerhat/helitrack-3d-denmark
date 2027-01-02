import { useContext, useState } from 'react';
import { AccessContext } from './access';
import { signInAgain, signOut, useSignIn } from './signIn';

/** Says who is signed in. This name is in the log for everything that is done here. */
export function SignedInAs() {
  const { name, state } = useSignIn();
  const role = useContext(AccessContext).view?.role;
  const [failed, setFailed] = useState(false);
  if (state === 'ENDED') return null;
  return (
    <div className="ht-signed-in">
      <span>
        Signed in as <strong>{name}</strong>
        {role && ` (${role.toLowerCase()})`}
      </span>
      <button
        type="button"
        className="ht-button"
        onClick={() => void signOut().catch(() => setFailed(true))}
      >
        Sign out
      </button>
      {failed && <span role="alert">[!] Not signed out: no answer from the sign-in service</span>}
    </div>
  );
}

/** Does not leave the page by itself: what somebody is typing would be lost. */
export function SignInEnded() {
  const { state } = useSignIn();
  const [failed, setFailed] = useState(false);
  return (
    <div role="alert">
      {state === 'INTERRUPTED' && (
        <p className="ht-terrain-warning">
          [!] The sign-in service does not answer. Until it does, new data and alarms do not arrive.
          This page keeps trying
        </p>
      )}
      {state === 'ENDED' && (
        <p className="ht-terrain-warning">
          [!] You are signed out. This page shows nothing new and no alarms. Copy what you have
          typed before you leave it{' '}
          <button
            type="button"
            className="ht-button"
            onClick={() => void signInAgain().catch(() => setFailed(true))}
          >
            Sign in
          </button>
          {failed && ' [!] No answer from the sign-in service'}
        </p>
      )}
    </div>
  );
}

/** Instead of the page, if nobody could sign in. */
export function SignInFailed({ reason }: { reason: string }) {
  return (
    <main className="ht-main">
      <section role="alert" className="ht-error-panel">
        <h1>
          <span aria-hidden="true">[!] </span>Sign-in did not work
        </h1>
        <p className="ht-error-detail">{reason}</p>
        <p>
          Is the sign-in service running? <code>docker compose ps keycloak</code> shows it.
        </p>
        <button type="button" className="ht-button" onClick={() => window.location.assign('/')}>
          Try again
        </button>
      </section>
    </main>
  );
}
