import test from 'node:test';
import assert from 'node:assert/strict';

import {
  clampRadius,
  computeBoundingBoxCenterAndRadius,
  mergeAndDeduplicatePlaces,
  normalizeDiscoveryResponse,
} from '../services/placesNormalization.ts';
import type { Place, PlaceDiscoveryResult } from '../types/place.ts';
import { DiscoveryStatus } from '../types/place.ts';

function createMockPlace(overrides: Partial<Place> = {}): Place {
  return {
    id: 'place-gps-1',
    name: 'Nearby Venue',
    category: 'HOSPITAL',
    address: 'Near Connaught Place',
    city: 'New Delhi',
    state: 'Delhi',
    country: 'India',
    latitude: 28.6328,
    longitude: 77.2197,
    isActive: true,
    features: [],
    createdAt: '2026-01-01T00:00:00Z',
    updatedAt: '2026-01-01T00:00:00Z',
    ...overrides,
  };
}

// =============================================================================
// TEST 1: Radius Clamping to Backend Valid Range (50m to 50,000m)
// =============================================================================

test('clampRadius: enforces backend limits (50m <= radius <= 50,000m)', () => {
  // Valid within range
  assert.equal(clampRadius(5000), 5000);
  assert.equal(clampRadius(50), 50);
  assert.equal(clampRadius(50000), 50000);

  // Below lower threshold clamps to 50
  assert.equal(clampRadius(10), 50);
  assert.equal(clampRadius(0), 50);
  assert.equal(clampRadius(-500), 50);

  // Above upper threshold clamps to 50,000
  assert.equal(clampRadius(50001), 50000);
  assert.equal(clampRadius(100000), 50000);

  // Invalid / non-numeric falls back to default
  assert.equal(clampRadius(undefined), 5000);
  assert.equal(clampRadius(null), 5000);
  assert.equal(clampRadius(NaN), 5000);
  assert.equal(clampRadius(Infinity), 5000);
});

// =============================================================================
// TEST 2: Viewport Bounding Box Center & Radius Computation
// =============================================================================

test('computeBoundingBoxCenterAndRadius: accurately derives center coords and clamped radius', () => {
  // New Delhi bounding box
  const bounds = {
    north: 28.70,
    south: 28.50,
    east: 77.30,
    west: 77.10,
  };

  const computed = computeBoundingBoxCenterAndRadius(bounds);

  // Center should be arithmetic midpoint
  assert.equal(computed.lat, 28.60);
  assert.equal(computed.lng, 77.20);

  // Radius should be positive and clamped within [50, 50000]
  assert.ok(computed.radiusMeters >= 50 && computed.radiusMeters <= 50000);
  // ~0.2 deg lat is ~22km, half-diagonal should be around 15-20km
  assert.ok(computed.radiusMeters > 10000 && computed.radiusMeters < 25000);
});

// =============================================================================
// TEST 3: Place Merging & Deduplication by ID
// =============================================================================

test('mergeAndDeduplicatePlaces: combines lists without duplicates and preserves order', () => {
  const p1 = createMockPlace({ id: 'p1', name: 'Venue 1' });
  const p2 = createMockPlace({ id: 'p2', name: 'Venue 2' });
  const p3 = createMockPlace({ id: 'p3', name: 'Venue 3' });
  const duplicateP2 = createMockPlace({ id: 'p2', name: 'Venue 2 (Updated)' });

  const primary = [p1, p2];
  const secondary = [duplicateP2, p3];

  const merged = mergeAndDeduplicatePlaces(primary, secondary);

  assert.equal(merged.length, 3);
  assert.equal(merged[0].id, 'p1');
  assert.equal(merged[1].id, 'p2');
  assert.equal(merged[1].name, 'Venue 2'); // Preserves primary version
  assert.equal(merged[2].id, 'p3');
});

// =============================================================================
// TEST 4: GPS Live Discovery Normalization & Coordinate Integrity
// =============================================================================

test('GPS Discovery: preserves real-world coordinates and provenance metadata', () => {
  const discoveredPlaces: Place[] = [
    createMockPlace({
      id: 'osm-node-12345',
      name: 'AIIMS Hospital',
      category: 'HOSPITAL',
      latitude: 28.5672,
      longitude: 77.2100,
      sourceName: 'OpenStreetMap',
      externalSourceId: 'node/12345',
      distanceMeters: 450,
    }),
    createMockPlace({
      id: 'osm-way-67890',
      name: 'Safdarjung Hospital',
      category: 'HOSPITAL',
      latitude: 28.5700,
      longitude: 77.2070,
      sourceName: 'OpenStreetMap',
      externalSourceId: 'way/67890',
      distanceMeters: 820,
    }),
  ];

  const discoveryResult: PlaceDiscoveryResult = {
    places: discoveredPlaces,
    status: DiscoveryStatus.LIVE_RESULTS,
    statusMessage: 'Discovered 2 live venues via OpenStreetMap',
    liveCount: 2,
    fallbackCount: 0,
    providerAvailable: true,
  };

  const normalized = normalizeDiscoveryResponse(discoveryResult, 0, 10);

  assert.equal(normalized.mode, 'DISCOVERY');
  assert.equal(normalized.items.length, 2);
  assert.equal(normalized.items[0].latitude, 28.5672);
  assert.equal(normalized.items[0].longitude, 77.2100);
  assert.equal(normalized.items[0].sourceName, 'OpenStreetMap');
  assert.equal(normalized.items[0].distanceMeters, 450);
  assert.equal(normalized.discoveryMeta?.status, DiscoveryStatus.LIVE_RESULTS);
  assert.equal(normalized.discoveryMeta?.liveCount, 2);
  assert.equal(normalized.discoveryMeta?.providerAvailable, true);
});
