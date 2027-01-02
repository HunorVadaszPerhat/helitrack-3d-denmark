import { StrictMode, type ReactNode } from 'react';
import { createRoot } from 'react-dom/client';
import { App } from './app/App';
import { SignInFailed } from './auth/SignInBar';
import { startSignIn } from './auth/signIn';
import './app/styles.css';

const rootElement = document.getElementById('root');
if (!rootElement) {
  throw new Error('Root element #root not found in document');
}

const root = createRoot(rootElement);
const show = (content: ReactNode) => root.render(<StrictMode>{content}</StrictMode>);

// Nothing of the console before somebody has signed in (Sub-Task 3.6.1).
show(<p className="ht-main">Signing in…</p>);
startSignIn()
  .then((signedIn) => {
    if (signedIn) show(<App />);
  })
  .catch((error: unknown) => {
    show(<SignInFailed reason={error instanceof Error ? error.message : String(error)} />);
  });
