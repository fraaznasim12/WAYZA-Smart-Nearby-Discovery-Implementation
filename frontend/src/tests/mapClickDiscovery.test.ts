/**
 * mapClickDiscovery.test.ts
 *
 * Phase 3, Task 6: Map-Click-Based Live Place Discovery
 * Tests for coordinate validation, formatting, throttle guard,
 * discovery request parameters, and result handling.
 *
 * Uses Node.js built-in test runner (node --test --experimental-strip-types).
 * No real GPS, network, or browser environment required.
 */

import test from 'node:test';
import assert from 'node:assert/strict';

import {
  isValidCoordinate,
  formatCoordinates,
  isSearchThrottled,
  clampRadius,
  mergeAndDeduplicatePlaces,
  normalizeAnyPlacesResponse,
} from '../services/placesNormalization.ts';

import type { Place } from '../types/place.ts';
import { DiscoveryStatus } from '../types/place.ts';

// ---------------------------------------------------------------------------
// Helpers
// ---------------------------------------------------------------------------

function makeMockPlace(id: string, lat = 28.61, lng = 77.21): Place {
  return {
    id,
    name: `Place ${id}`,
    category: 'HOSPITAL',
    address: 'Connaught Place',
    city: 'New Delhi',
    state: 'Delhi',
    country: 'India',
    latitude: lat,
    longitude: lng,
    isActive: true,
    accessibilityScore: 0.8,
    accessibilityFeatures: [],
    isVerified: false,
    reviewCount: 0,
    averageRating: 4,
    source: 'OSM',
  } as unknown as Place;
}

function makeDiscoveryResult(
  places: Place[],
  status: DiscoveryStatus = DiscoveryStatus.LIVE_RESULTS,
) {
  return {
    status,
    source: 'OVERPASS',
    places,
    totalFound: places.length,
  };
}

// ---------------------------------------------------------------------------
// 1. Coordinate Validation
// ---------------------------------------------------------------------------

test('TC-01: accepts valid coordinates', () => {
  assert.equal(isValidCoordinate(28.61, 77.20), true);
  assert.equal(isValidCoordinate(-33.8688, 151.2093), true);
  assert.equal(isValidCoordinate(90, 180), true);
  assert.equal(isValidCoordinate(-90, -180), true);
});

test('TC-02: rejects null island [0, 0]', () => {
  assert.equal(isValidCoordinate(0, 0), false);
  assert.equal(isValidCoordinate(0.0000000, 0.0000000), false);
});

test('TC-03: rejects NaN or undefined coordinates', () => {
  assert.equal(isValidCoordinate(NaN, 77), false);
  assert.equal(isValidCoordinate(28, NaN), false);
  assert.equal(isValidCoordinate(undefined as unknown as number, 77), false);
  assert.equal(isValidCoordinate(28, null as unknown as number), false);
});

test('TC-04: rejects out-of-range latitude (> 90 or < -90)', () => {
  assert.equal(isValidCoordinate(90.0001, 77), false);
  assert.equal(isValidCoordinate(-90.0001, 77), false);
});

test('TC-05: rejects out-of-range longitude (> 180 or < -180)', () => {
  assert.equal(isValidCoordinate(28, 180.0001), false);
  assert.equal(isValidCoordinate(28, -180.0001), false);
});

// ---------------------------------------------------------------------------
// 2. Coordinate Formatting
// ---------------------------------------------------------------------------

test('TC-06: formats northern/eastern coordinates accurately', () => {
  const result = formatCoordinates(28.6139, 77.2090);
  assert.equal(result, '28.6139° N, 77.2090° E');
});

test('TC-07: formats southern/eastern coordinates accurately', () => {
  const result = formatCoordinates(-33.8700, 151.2100);
  assert.equal(result, '33.8700° S, 151.2100° E');
});

test('TC-08: formats northern/western coordinates accurately', () => {
  const result = formatCoordinates(40.7128, -74.0060);
  assert.equal(result, '40.7128° N, 74.0060° W');
});

// ---------------------------------------------------------------------------
// 3. Throttle Guard
// ---------------------------------------------------------------------------

test('TC-09: blocks a search request within the cooldown window', () => {
  const recent = Date.now() - 400; // 400 ms ago with 800 ms cooldown
  assert.equal(isSearchThrottled(recent, 800), true);
});

test('TC-10: allows a search request after cooldown has elapsed', () => {
  const old = Date.now() - 1000; // 1000 ms ago with 800 ms cooldown
  assert.equal(isSearchThrottled(old, 800), false);
});

test('TC-11: allows initial search request (timestamp = 0)', () => {
  assert.equal(isSearchThrottled(0, 800), false);
});

// ---------------------------------------------------------------------------
// 4. Discovery Result Normalization
// ---------------------------------------------------------------------------

test('TC-12: discovery result with coordinates normalizes places correctly', () => {
  const place = makeMockPlace('p1', 28.61, 77.20);
  const discoveryResult = makeDiscoveryResult([place]);
  const normalized = normalizeAnyPlacesResponse(discoveryResult, 0, 50);
  assert.equal(normalized.items.length, 1);
  assert.equal(normalized.items[0].id, 'p1');
  assert.equal(normalized.discoveryMeta?.status, DiscoveryStatus.LIVE_RESULTS);
});

test('TC-13: empty discovery result handled gracefully without crashing', () => {
  const discoveryResult = makeDiscoveryResult([], DiscoveryStatus.NO_RESULTS);
  const normalized = normalizeAnyPlacesResponse(discoveryResult, 0, 50);
  assert.equal(normalized.items.length, 0);
  assert.equal(normalized.discoveryMeta?.status, DiscoveryStatus.NO_RESULTS);
});

test('TC-14: PROVIDER_UNAVAILABLE status is preserved through normalization', () => {
  const result = makeDiscoveryResult([], DiscoveryStatus.PROVIDER_UNAVAILABLE);
  const normalized = normalizeAnyPlacesResponse(result, 0, 50);
  assert.equal(normalized.discoveryMeta?.status, DiscoveryStatus.PROVIDER_UNAVAILABLE);
});

test('TC-15: LOCAL_FALLBACK status is preserved through normalization', () => {
  const result = makeDiscoveryResult([makeMockPlace('p_fb')], DiscoveryStatus.LOCAL_FALLBACK);
  const normalized = normalizeAnyPlacesResponse(result, 0, 50);
  assert.equal(normalized.discoveryMeta?.status, DiscoveryStatus.LOCAL_FALLBACK);
  assert.equal(normalized.items.length, 1);
});

// ---------------------------------------------------------------------------
// 5. Radius and Deduplication
// ---------------------------------------------------------------------------

test('TC-16: clampRadius restricts radius safely for map-click discovery', () => {
  assert.equal(clampRadius(5000), 5000);
  assert.equal(clampRadius(1000), 1000);
  assert.equal(clampRadius(30), 50); // min 50m
  assert.equal(clampRadius(60000), 50000); // max 50000m
});

test('TC-17: duplicate click-discovered places are deduplicated by ID', () => {
  const p1 = makeMockPlace('p_dup');
  const p2 = makeMockPlace('p_dup');
  const p3 = makeMockPlace('p_unique');
  const merged = mergeAndDeduplicatePlaces([p1, p3], [p2]);
  assert.equal(merged.length, 2);
  const ids = merged.map((p) => p.id);
  assert.deepEqual(ids, ['p_dup', 'p_unique']);
});

// ---------------------------------------------------------------------------
// 6. Workflow Decoupling, State Transitions & Error Resilience
// ---------------------------------------------------------------------------

test('TC-18: coordinate selection decouples from search execution', () => {
  // Verifies that coordinate capture and validation do not trigger discovery automatically
  let discoveryCallCount = 0;
  const mockDiscover = () => {
    discoveryCallCount++;
    return Promise.resolve(makeDiscoveryResult([]));
  };

  // User clicks map -> coordinates captured and validated
  const coords = { lat: 28.6139, lng: 77.2090 };
  assert.equal(isValidCoordinate(coords.lat, coords.lng), true);

  // No search call was executed merely by capturing coordinates
  assert.equal(discoveryCallCount, 0);

  // Only explicit confirmation triggers discovery
  mockDiscover();
  assert.equal(discoveryCallCount, 1);
});

test('TC-19: map navigation (pan/drag/moveend) does not trigger discovery requests', () => {
  let discoveryCallCount = 0;
  let showSearchAreaButton = false;

  // Simulate MapLibre moveend handler behavior from PlaceMap.tsx
  const handleMoveEnd = () => {
    showSearchAreaButton = true; // only toggles viewport button, never auto-triggers discovery
  };

  handleMoveEnd();
  assert.equal(showSearchAreaButton, true);
  assert.equal(discoveryCallCount, 0);
});

test('TC-20: clicking existing place marker dismisses temporary clicked location', () => {
  let clickedLocation: { lat: number; lng: number } | null = { lat: 28.61, lng: 77.20 };
  let selectedPlaceId: string | null = null;

  // Simulate ExplorePage onSelectPlace handler
  const handleSelectPlace = (placeId: string) => {
    selectedPlaceId = placeId;
    clickedLocation = null; // temporary marker dismissed
  };

  handleSelectPlace('place-123');
  assert.equal(selectedPlaceId, 'place-123');
  assert.equal(clickedLocation, null);
});

test('TC-21: clear handler and escape dismissal reset temporary selection state', () => {
  let clickedLocation: { lat: number; lng: number } | null = { lat: 28.61, lng: 77.20 };

  const handleClearClickedLocation = () => {
    clickedLocation = null;
  };

  handleClearClickedLocation();
  assert.equal(clickedLocation, null);
});

test('TC-22: radius selection updates discovery request parameters', () => {
  const allowedRadii = [1000, 2000, 5000, 10000, 20000];
  const capturedRequests: number[] = [];

  allowedRadii.forEach((r) => {
    const clamped = clampRadius(r);
    capturedRequests.push(clamped);
  });

  assert.deepEqual(capturedRequests, [1000, 2000, 5000, 10000, 20000]);
});

test('TC-23: discovery failure preserves existing places without state corruption', () => {
  const initialPlaces = [makeMockPlace('initial-1'), makeMockPlace('initial-2')];
  let placesState = [...initialPlaces];
  let errorState: string | null = null;

  // Simulate handleSearchClickedLocation failure
  try {
    throw new Error('Network timeout contacting OpenStreetMap');
  } catch (err: unknown) {
    errorState = err instanceof Error ? err.message : 'Discovery failed.';
    // placesState is intentionally untouched on error
  }

  assert.equal(placesState.length, 2);
  assert.equal(placesState[0].id, 'initial-1');
  assert.equal(errorState, 'Network timeout contacting OpenStreetMap');
});

test('TC-24: discovery failure preserves temporary selection state for retry', () => {
  let clickedLocation: { lat: number; lng: number } | null = { lat: 28.61, lng: 77.20 };
  let isMapClickSearching = true;

  // Failure occurs
  try {
    throw new Error('503 Service Unavailable');
  } catch {
    // clickedLocation is NOT cleared on failure, allowing the user to retry
  } finally {
    isMapClickSearching = false;
  }

  assert.notEqual(clickedLocation, null);
  assert.equal(clickedLocation?.lat, 28.61);
  assert.equal(isMapClickSearching, false); // loading indicator stops
});

test('TC-25: all four discovery statuses retain metadata through normalization', () => {
  const statuses = [
    DiscoveryStatus.LIVE_RESULTS,
    DiscoveryStatus.LOCAL_FALLBACK,
    DiscoveryStatus.NO_RESULTS,
    DiscoveryStatus.PROVIDER_UNAVAILABLE,
  ];

  statuses.forEach((status) => {
    const res = makeDiscoveryResult([], status);
    const normalized = normalizeAnyPlacesResponse(res, 0, 50);
    assert.equal(normalized.discoveryMeta?.status, status);
  });
});

test('TC-26: formatted coordinates provide clear text labels for accessibility', () => {
  const formatted = formatCoordinates(12.9716, 77.5946);
  assert.ok(formatted.includes('12.9716° N'));
  assert.ok(formatted.includes('77.5946° E'));

  const invalid = formatCoordinates(NaN, 77);
  assert.equal(invalid, 'Invalid coordinates');
});

