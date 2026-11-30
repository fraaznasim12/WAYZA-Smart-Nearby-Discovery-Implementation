import React, { Component, ErrorInfo, ReactNode } from 'react';
import { AlertTriangle, RefreshCw, Home } from 'lucide-react';
import {
  RELOAD_STORAGE_PREFIX,
  isChunkLoadError,
  canAttemptHardReload,
  recordHardReloadAttempt,
} from './routeErrorUtils';

export interface RouteErrorBoundaryProps {
  children: ReactNode;
  locationKey?: string;
}

interface RouteErrorBoundaryState {
  hasError: boolean;
  error: Error | null;
  retryKey: number;
  reloadBlocked: boolean;
}

/**
 * Accessible route-level ErrorBoundary for lazy-loaded pages.
 * Handles dynamic chunk load failures (including stale deployment assets)
 * with loop-protected reload recovery and accessible fallback navigation.
 */
export class RouteErrorBoundary extends Component<RouteErrorBoundaryProps, RouteErrorBoundaryState> {
  constructor(props: RouteErrorBoundaryProps) {
    super(props);
    this.state = {
      hasError: false,
      error: null,
      retryKey: 0,
      reloadBlocked: false,
    };
  }

  static getDerivedStateFromError(error: Error): Partial<RouteErrorBoundaryState> {
    return {
      hasError: true,
      error,
    };
  }

  componentDidCatch(error: Error, errorInfo: ErrorInfo): void {
    console.error('RouteErrorBoundary caught a route rendering or chunk load error:', error, errorInfo);
  }

  componentDidUpdate(prevProps: RouteErrorBoundaryProps): void {
    // Reset error state automatically when the user navigates to a different route
    if (this.state.hasError && prevProps.locationKey !== this.props.locationKey) {
      this.setState({
        hasError: false,
        error: null,
        reloadBlocked: false,
        retryKey: this.state.retryKey + 1,
      });
    }
  }

  private getReloadStorageKey(): string {
    const path = typeof window !== 'undefined' ? window.location.pathname : 'unknown';
    return `${RELOAD_STORAGE_PREFIX}${path}`;
  }

  private handleRetry = (): void => {
    const { error, retryKey } = this.state;

    if (isChunkLoadError(error) && typeof window !== 'undefined') {
      const storage = typeof window.sessionStorage !== 'undefined' ? window.sessionStorage : null;
      const storageKey = this.getReloadStorageKey();

      if (canAttemptHardReload(storage, storageKey)) {
        recordHardReloadAttempt(storage, storageKey);
        window.location.reload();
        return;
      }

      // Already reloaded recently for this route — avoid an infinite reload loop
      this.setState({
        hasError: false,
        error: null,
        reloadBlocked: true,
        retryKey: retryKey + 1,
      });
      return;
    }

    this.setState({
      hasError: false,
      error: null,
      reloadBlocked: false,
      retryKey: retryKey + 1,
    });
  };

  private handleNavigateHome = (): void => {
    this.setState({
      hasError: false,
      error: null,
      reloadBlocked: false,
      retryKey: this.state.retryKey + 1,
    });
    if (typeof window !== 'undefined') {
      window.location.assign('/');
    }
  };

  render(): ReactNode {
    if (this.state.hasError) {
      const chunkError = isChunkLoadError(this.state.error);
      const storage =
        typeof window !== 'undefined' && typeof window.sessionStorage !== 'undefined'
          ? window.sessionStorage
          : null;
      const willReloadOnRetry =
        chunkError &&
        !this.state.reloadBlocked &&
        canAttemptHardReload(storage, this.getReloadStorageKey());

      return (
        <main
          role="alert"
          aria-live="assertive"
          className="min-h-[60vh] flex items-center justify-center px-4 py-12 bg-[#F7F9FC]"
        >
          <div className="max-w-md w-full bg-white rounded-3xl border border-[#D9E2EC] shadow-sm p-8 text-center">
            <div className="w-14 h-14 rounded-2xl bg-amber-50 border border-amber-200 flex items-center justify-center text-amber-700 mx-auto mb-5">
              <AlertTriangle className="w-7 h-7" aria-hidden="true" />
            </div>

            <h1 className="text-xl font-bold text-[#102A43] mb-2">
              {chunkError ? 'Page Update Required' : 'Unable to Load This Page'}
            </h1>

            <p className="text-sm text-[#486581] mb-6 leading-relaxed">
              {chunkError
                ? this.state.reloadBlocked
                  ? 'A page refresh was already attempted, but this section still could not load. Please check your network connection or return home.'
                  : 'A newer version of AccessMap may have been deployed, or your connection was interrupted while loading this page.'
                : 'An unexpected error occurred while displaying this view. You can retry loading the page or return to the home screen.'}
            </p>

            <div className="flex flex-col sm:flex-row items-center justify-center gap-3">
              <button
                type="button"
                onClick={this.handleRetry}
                className="w-full sm:w-auto inline-flex items-center justify-center gap-2 px-5 py-2.5 rounded-xl bg-[#0F766E] hover:bg-[#0D5F59] text-white text-sm font-semibold transition-colors focus:outline-none focus-visible:ring-2 focus-visible:ring-[#0F766E] focus-visible:ring-offset-2 cursor-pointer"
              >
                <RefreshCw className="w-4 h-4" aria-hidden="true" />
                <span>{willReloadOnRetry ? 'Reload Page' : 'Try Again'}</span>
              </button>

              <button
                type="button"
                onClick={this.handleNavigateHome}
                className="w-full sm:w-auto inline-flex items-center justify-center gap-2 px-5 py-2.5 rounded-xl bg-slate-100 hover:bg-slate-200 text-[#102A43] text-sm font-semibold transition-colors focus:outline-none focus-visible:ring-2 focus-visible:ring-[#102A43] focus-visible:ring-offset-2 cursor-pointer"
              >
                <Home className="w-4 h-4" aria-hidden="true" />
                <span>Back to Home</span>
              </button>
            </div>
          </div>
        </main>
      );
    }

    return <React.Fragment key={this.state.retryKey}>{this.props.children}</React.Fragment>;
  }
}

export default RouteErrorBoundary;
