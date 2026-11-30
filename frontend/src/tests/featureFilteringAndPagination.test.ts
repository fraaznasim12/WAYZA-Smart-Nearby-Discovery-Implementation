import test from 'node:test';
import assert from 'node:assert/strict';

import {
  filterPlacesByFeatures,
  normalizeDiscoveryResponse,
  applyDiscoveryFiltersAndPagination,
} from '../services/placesNormalization.ts';
import type { Place, PlaceDiscoveryResult } from '../types/place.ts';
import { DiscoveryStatus } from '../types/place.ts';

function makePlace(
  id: string,
  features: Array<{ featureType: string; status: 'AVAILABLE' | 'NOT_AVAILABLE' | 'UNKNOWN' | 'NOT_VERIFIED' }>
): Place {
  return {
    id,
    name: `Venue ${id}`,
    category: 'HOSPITAL',
    address: 'Main Road',
    city: 'Patna',
    state: 'Bihar',
    country: 'India',
    latitude: 25.6,
    longitude: 85.1,
    isActive: true,
    features: features.map((f, idx) => ({
      id: `${id}-f-${idx}`,
      featureType: f.featureType as Place['features'][number]['featureType'],
      status: f.status,
    })),
    createdAt: '2026-01-01T00:00:00Z',
    updatedAt: '2026-01-01T00:00:00Z',
  };
}

test('Workstream C: filterPlacesByFeatures matches only AVAILABLE and rejects UNKNOWN, NOT_AVAILABLE, NOT_VERIFIED', () => {
  const places: Place[] = [
    makePlace('avail', [{ featureType: 'WHEELCHAIR_ACCESSIBLE_ENTRANCE', status: 'AVAILABLE' }]),
    makePlace('unknown', [{ featureType: 'WHEELCHAIR_ACCESSIBLE_ENTRANCE', status: 'UNKNOWN' }]),
    makePlace('not-avail', [{ featureType: 'WHEELCHAIR_ACCESSIBLE_ENTRANCE', status: 'NOT_AVAILABLE' }]),
    makePlace('not-verified', [{ featureType: 'WHEELCHAIR_ACCESSIBLE_ENTRANCE', status: 'NOT_VERIFIED' }]),
    makePlace('empty', []),
  ];

  const filtered = filterPlacesByFeatures(places, ['WHEELCHAIR_ACCESSIBLE_ENTRANCE']);
  assert.deepEqual(
    filtered.map((p) => p.id),
    ['avail']
  );

  // Original Four-State data must remain unmutated
  assert.equal(places[1].features[0].status, 'UNKNOWN');
  assert.equal(places[2].features[0].status, 'NOT_AVAILABLE');
  assert.equal(places[3].features[0].status, 'NOT_VERIFIED');
});

test('Workstream C: multiple feature filters use strict AND semantics', () => {
  const places: Place[] = [
    makePlace('both', [
      { featureType: 'WHEELCHAIR_ACCESSIBLE_ENTRANCE', status: 'AVAILABLE' },
      { featureType: 'ACCESSIBLE_RESTROOM', status: 'AVAILABLE' },
    ]),
    makePlace('only-entrance', [
      { featureType: 'WHEELCHAIR_ACCESSIBLE_ENTRANCE', status: 'AVAILABLE' },
      { featureType: 'ACCESSIBLE_RESTROOM', status: 'UNKNOWN' },
    ]),
    makePlace('only-restroom', [
      { featureType: 'WHEELCHAIR_ACCESSIBLE_ENTRANCE', status: 'NOT_AVAILABLE' },
      { featureType: 'ACCESSIBLE_RESTROOM', status: 'AVAILABLE' },
    ]),
  ];

  const filtered = filterPlacesByFeatures(places, [
    'WHEELCHAIR_ACCESSIBLE_ENTRANCE',
    'ACCESSIBLE_RESTROOM',
  ]);
  assert.deepEqual(
    filtered.map((p) => p.id),
    ['both']
  );
});

test('Workstream E: normalizeDiscoveryResponse and applyDiscoveryFiltersAndPagination paginate filtered results without losing allPlaces', () => {
  const places: Place[] = Array.from({ length: 15 }, (_, i) =>
    makePlace(`p-${i + 1}`, [
      {
        featureType: 'ELEVATOR_AVAILABILITY',
        status: i < 12 ? 'AVAILABLE' : 'UNKNOWN',
      },
    ])
  );

  const discovery: PlaceDiscoveryResult = {
    places,
    status: DiscoveryStatus.LOCAL_FALLBACK,
    statusMessage: 'Serving local cache',
    liveCount: 0,
    fallbackCount: 15,
    providerAvailable: true,
  };

  const page0 = normalizeDiscoveryResponse(discovery, 0, 10, ['ELEVATOR_AVAILABILITY']);
  assert.equal(page0.mode, 'DISCOVERY');
  assert.equal(page0.allPlaces.length, 15);
  assert.equal(page0.totalItems, 12);
  assert.equal(page0.totalPages, 2);
  assert.equal(page0.items.length, 10);
  assert.equal(page0.hasNextPage, true);
  assert.equal(page0.hasPreviousPage, false);

  const page1 = applyDiscoveryFiltersAndPagination(page0, ['ELEVATOR_AVAILABILITY'], 1, 10);
  assert.equal(page1.currentPage, 1);
  assert.equal(page1.items.length, 2);
  assert.equal(page1.items[0].id, 'p-11');
  assert.equal(page1.items[1].id, 'p-12');
  assert.equal(page1.hasNextPage, false);
  assert.equal(page1.hasPreviousPage, true);
});
