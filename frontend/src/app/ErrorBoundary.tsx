import { Component, type ErrorInfo, type ReactNode } from 'react';

interface ErrorBoundaryProps {
  children: ReactNode;
  scope?: string;
}

interface ErrorBoundaryState {
  hasError: boolean;
  errorMessage: string;
}

/**
 * React error boundary isolating UI crashes so one failed feature panel never blanks the entire
 * operator console (Sub-Task 1.5.3, HT-HMI-02: never uses colour alone to indicate an error).
 */
export class ErrorBoundary extends Component<ErrorBoundaryProps, ErrorBoundaryState> {
  public override state: ErrorBoundaryState = {
    hasError: false,
    errorMessage: '',
  };

  public static getDerivedStateFromError(error: Error): ErrorBoundaryState {
    return {
      hasError: true,
      errorMessage: error.message || 'Unexpected rendering error',
    };
  }

  public override componentDidCatch(error: Error, info: ErrorInfo): void {
    console.error(`[ErrorBoundary:${this.props.scope ?? 'app'}]`, error, info.componentStack);
  }

  private readonly handleReset = (): void => {
    this.setState({ hasError: false, errorMessage: '' });
  };

  public override render(): ReactNode {
    if (this.state.hasError) {
      return (
        <section role="alert" aria-live="assertive" className="ht-error-panel">
          <h2>
            <span aria-hidden="true">[!] </span>
            Display fault in {this.props.scope ?? 'console'}
          </h2>
          <p className="ht-error-detail">{this.state.errorMessage}</p>
          <button type="button" className="ht-button" onClick={this.handleReset}>
            Retry view
          </button>
        </section>
      );
    }

    return this.props.children;
  }
}
