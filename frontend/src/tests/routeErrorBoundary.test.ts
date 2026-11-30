import { test } from 'node:test';
import assert from 'node:assert/strict';
import {
  isChunkLoadError,
  canAttemptHardReload,
  recordHardReloadAttempt,
} from '../components/common/routeErrorUtils.ts';

test('isChunkLoadError: detects Vite and Webpack dynamic import / chunk failures', () => {
  assert.equal(isChunkLoadError(new Error('Failed to fetch dynamically imported module: https://app.example/assets/ExplorePage-abc.js')), true);
  assert.equal(isChunkLoadError(new Error('Importing a module script failed.')), true);
  assert.equal(isChunkLoadError(new Error('error loading dynamically imported module')), true);
  assert.equal(isChunkLoadError(new Error('Unable to preload CSS for /assets/ExplorePage.css')), true);

  const namedChunkErr = new Error('Loading chunk 42 failed.');
  namedChunkErr.name = 'ChunkLoadError';
  assert.equal(isChunkLoadError(namedChunkErr), true);
});

test('isChunkLoadError: returns false for standard runtime or null errors', () => {
  assert.equal(isChunkLoadError(null), false);
  assert.equal(isChunkLoadError(undefined), false);
  assert.equal(isChunkLoadError(new Error('Cannot read properties of undefined')), false);
  assert.equal(isChunkLoadError(new TypeError('Invalid argument')), false);
});

test('canAttemptHardReload: allows first reload and blocks immediate repeat within cooldown window', () => {
  const store = new Map<string, string>();
  const mockStorage = {
    getItem: (k: string) => store.get(k) ?? null,
    setItem: (k: string, v: string) => {
      store.set(k, v);
    },
  };
  const key = 'accessmap_chunk_reload:/explore';
  const t0 = 1_700_000_000_000;

  // First attempt allowed
  assert.equal(canAttemptHardReload(mockStorage, key, t0), true);
  recordHardReloadAttempt(mockStorage, key, t0);

  // 5 seconds later: blocked to prevent infinite reload loop
  assert.equal(canAttemptHardReload(mockStorage, key, t0 + 5_000), false);

  // 29.9 seconds later: still blocked
  assert.equal(canAttemptHardReload(mockStorage, key, t0 + 29_999), false);

  // 30+ seconds later: allowed again
  assert.equal(canAttemptHardReload(mockStorage, key, t0 + 30_000), true);
});

test('canAttemptHardReload: safely handles null or throwing storage without crashing', () => {
  assert.equal(canAttemptHardReload(null, 'key', 1000), false);
  const throwingStorage = {
    getItem: () => {
      throw new Error('SecurityError');
    },
    setItem: () => {
      throw new Error('SecurityError');
    },
  };
  assert.equal(canAttemptHardReload(throwingStorage, 'key', 1000), false);
  assert.doesNotThrow(() => recordHardReloadAttempt(throwingStorage, 'key', 1000));
});
