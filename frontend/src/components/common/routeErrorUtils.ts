import React from 'react';

export const RELOAD_COOLDOWN_MS = 30_000;
export const RELOAD_STORAGE_PREFIX = 'accessmap_chunk_reload:';

/**
 * Wraps a dynamic import factory so that if it rejects, unmounting and remounting
 * via RouteErrorBoundary creates a fresh React.lazy instance and genuinely retries
 * the import instead of hitting React.lazy's cached rejected state.
 */
export function lazyWithRetry<T extends React.ComponentType<any>>(
  factory: () => Promise<{ default: T }>
): React.FC<React.ComponentPropsWithoutRef<T>> {
  let resolvedComponent: T | null = null;

  return function RetryableLazyRoute(props: React.ComponentPropsWithoutRef<T>) {
    const Component = React.useMemo<React.ComponentType<any>>(() => {
      if (resolvedComponent) {
        return resolvedComponent;
      }
      return React.lazy(() =>
        factory().then((mod) => {
          resolvedComponent = mod.default;
          return mod;
        })
      );
    }, []);

    return React.createElement(Component, props);
  };
}

/**
 * Determines whether an error was caused by a failed dynamic import / stale deployment chunk.
 */
export function isChunkLoadError(error: Error | null | undefined): boolean {
  if (!error) return false;
  const message = (error.message || '').toLowerCase();
  const name = (error.name || '').toLowerCase();
  return (
    name === 'chunkloaderror' ||
    message.includes('failed to fetch dynamically imported module') ||
    message.includes('importing a module script failed') ||
    message.includes('error loading dynamically imported module') ||
    message.includes('loading chunk') ||
    message.includes('unable to preload css')
  );
}

/**
 * Checks whether a hard page reload is permitted without creating an infinite reload loop.
 */
export function canAttemptHardReload(
  storage: Pick<Storage, 'getItem'> | null | undefined,
  storageKey: string,
  nowMs: number = Date.now(),
  cooldownMs: number = RELOAD_COOLDOWN_MS
): boolean {
  if (!storage) return false;
  try {
    const raw = storage.getItem(storageKey);
    if (!raw) return true;
    const lastReloadMs = Number(raw);
    if (!Number.isFinite(lastReloadMs)) return true;
    return nowMs - lastReloadMs >= cooldownMs;
  } catch {
    return false;
  }
}

/**
 * Records the timestamp of a hard page reload attempt in session storage.
 */
export function recordHardReloadAttempt(
  storage: Pick<Storage, 'setItem'> | null | undefined,
  storageKey: string,
  nowMs: number = Date.now()
): void {
  if (!storage) return;
  try {
    storage.setItem(storageKey, String(nowMs));
  } catch {
    // Ignore storage quota or privacy-mode errors
  }
}
