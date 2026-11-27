import test from 'node:test';
import assert from 'node:assert/strict';

import {
  isPagedPlacesResponse,
  isDiscoveryResult,
  normalizePagedResponse,
  normalizeDiscoveryResponse,
  normalizeAnyPlacesResponse,
  getCategoryLabel,
  isDeprecatedCategory,
  DEPRECATED_CATEGORIES,
} from '../services/placesNormalization.ts';
import type {
  Place,
  PagedPlacesResponse,
  PlaceDiscoveryResult,
  PageMetadata,
} from '../types/place.ts';
import { DiscoveryStatus } from '../types/place.ts';

// Helper mock place
function createMockPlace(overrides: Partial<Place> = {}): Place {
  return {
    id: 'place-101',
    name: 'Sample Place',
    category: 'HOSPITAL',
    address: '123 Main Road',
    city: 'New Delhi',
    state: 'Delhi',
    country: 'India',
    latitude: 28.6139,
    longitude: 77.2090,
    isActive: true,
    features: [],
    createdAt: '2026-01-01T00:00:00Z',
    updatedAt: '2026-01-01T00:00:00Z',
    ...overrides,
  };
}

// =============================================================================
// TEST 1: PagedPlacesResponse Normalization & Metadata Preservation
// =============================================================================

test('PagedPlacesResponse: preserves authentic Spring PageMetadata without fabrication', () => {
  const springPage: PageMetadata = {
    number: 1,
    size: 20,
    totalElements: 45,
    totalPages: 3,
  };

  const response: PagedPlacesResponse = {
    content: [
      createMockPlace({ id: 'p1', name: 'Venue 1' }),
      createMockPlace({ id: 'p2', name: 'Venue 2' }),
    ],
    page: springPage,
  };

  assert.equal(isPagedPlacesResponse(response), true);
  assert.equal(isDiscoveryResult(response), false);

  const normalized = normalizePagedResponse(response);

  assert.equal(normalized.mode, 'PAGINATED');
  assert.equal(normalized.items.length, 2);
  assert.equal(normalized.totalItems, 45);
  assert.equal(normalized.currentPage, 1);
  assert.equal(normalized.totalPages, 3);
  assert.equal(normalized.pageSize, 20);
  assert.equal(normalized.hasPreviousPage, true);
  assert.equal(normalized.hasNextPage, true);
  assert.deepEqual(normalized.springPage, springPage);
  assert.equal(normalized.discoveryMeta, undefined);
});

// =============================================================================
// TEST 2: DiscoveryResult Normalization & Accurate Client-Side Pagination
// =============================================================================

test('DiscoveryResult: normalizes flat list, slices items accurately, and does not fabricate PageMetadata', () => {
  const places: Place[] = Array.from({ length: 25 }, (_, i) =>
    createMockPlace({ id: `osm-${i + 1}`, name: `Discovered Venue ${i + 1}` })
  );

  const discoveryResult: PlaceDiscoveryResult = {
    places,
    status: DiscoveryStatus.LIVE_RESULTS,
    statusMessage: 'Discovered 25 venues from OpenStreetMap',
    liveCount: 25,
    fallbackCount: 0,
    providerAvailable: true,
  };

  assert.equal(isDiscoveryResult(discoveryResult), true);
  assert.equal(isPagedPlacesResponse(discoveryResult), false);

  // Page 0 (items 0..9)
  const page0 = normalizeDiscoveryResponse(discoveryResult, 0, 10);
  assert.equal(page0.mode, 'DISCOVERY');
  assert.equal(page0.items.length, 10);
  assert.equal(page0.items[0].id, 'osm-1');
  assert.equal(page0.items[9].id, 'osm-10');
  assert.equal(page0.totalItems, 25);
  assert.equal(page0.currentPage, 0);
  assert.equal(page0.totalPages, 3);
  assert.equal(page0.hasPreviousPage, false);
  assert.equal(page0.hasNextPage, true);
  assert.equal(page0.springPage, undefined); // CRITICAL: NO fabricated Spring metadata
  assert.equal(page0.discoveryMeta?.status, DiscoveryStatus.LIVE_RESULTS);
  assert.equal(page0.discoveryMeta?.liveCount, 25);

  // Page 1 (items 10..19)
  const page1 = normalizeDiscoveryResponse(discoveryResult, 1, 10);
  assert.equal(page1.items.length, 10);
  assert.equal(page1.items[0].id, 'osm-11');
  assert.equal(page1.currentPage, 1);
  assert.equal(page1.hasPreviousPage, true);
  assert.equal(page1.hasNextPage, true);

  // Page 2 (items 20..24, remainder 5 items)
  const page2 = normalizeDiscoveryResponse(discoveryResult, 2, 10);
  assert.equal(page2.items.length, 5);
  assert.equal(page2.items[4].id, 'osm-25');
  assert.equal(page2.currentPage, 2);
  assert.equal(page2.hasPreviousPage, true);
  assert.equal(page2.hasNextPage, false);
});

// =============================================================================
// TEST 3: Switching Between Paginated and Discovery Modes
// =============================================================================

test('Mode Switching: universal normalizer discriminates between PAGINATED and DISCOVERY cleanly', () => {
  const pagedPayload: PagedPlacesResponse = {
    content: [createMockPlace({ id: 'db-1', name: 'Database Hospital' })],
    page: { number: 0, size: 10, totalElements: 1, totalPages: 1 },
  };

  const discoveryPayload: PlaceDiscoveryResult = {
    places: [createMockPlace({ id: 'osm-1', name: 'OSM Clinic' })],
    status: DiscoveryStatus.LOCAL_FALLBACK,
    statusMessage: 'Using local cache fallback',
    liveCount: 0,
    fallbackCount: 1,
    providerAvailable: false,
  };

  // 1. Initial Paginated search
  const result1 = normalizeAnyPlacesResponse(pagedPayload, 0, 10);
  assert.equal(result1.mode, 'PAGINATED');
  assert.equal(result1.items[0].name, 'Database Hospital');
  assert.notEqual(result1.springPage, undefined);

  // 2. Switch to Discovery result
  const result2 = normalizeAnyPlacesResponse(discoveryPayload, 0, 10);
  assert.equal(result2.mode, 'DISCOVERY');
  assert.equal(result2.items[0].name, 'OSM Clinic');
  assert.equal(result2.springPage, undefined);
  assert.equal(result2.discoveryMeta?.status, DiscoveryStatus.LOCAL_FALLBACK);

  // 3. Switch back to Paginated search
  const result3 = normalizeAnyPlacesResponse(pagedPayload, 0, 10);
  assert.equal(result3.mode, 'PAGINATED');
  assert.equal(result3.discoveryMeta, undefined);
});

// =============================================================================
// TEST 4: Empty Discovery Results
// =============================================================================

test('Empty Discovery: handles 0 discovered places gracefully without errors', () => {
  const emptyDiscovery: PlaceDiscoveryResult = {
    places: [],
    status: DiscoveryStatus.NO_RESULTS,
    statusMessage: 'No matching places found within radius',
    liveCount: 0,
    fallbackCount: 0,
    providerAvailable: true,
  };

  const normalized = normalizeDiscoveryResponse(emptyDiscovery, 0, 10);
  assert.equal(normalized.mode, 'DISCOVERY');
  assert.equal(normalized.items.length, 0);
  assert.equal(normalized.allPlaces.length, 0);
  assert.equal(normalized.totalItems, 0);
  assert.equal(normalized.currentPage, 0);
  assert.equal(normalized.totalPages, 1);
  assert.equal(normalized.hasPreviousPage, false);
  assert.equal(normalized.hasNextPage, false);
  assert.equal(normalized.discoveryMeta?.status, DiscoveryStatus.NO_RESULTS);
});

// =============================================================================
// TEST 5: Deprecated Category Compatibility
// =============================================================================

test('Deprecated Categories: TRANSIT_STATION, RETAIL, and THEATER are recognized and formatted safely', () => {
  // Confirm list of historical categories
  assert.deepEqual(DEPRECATED_CATEGORIES, ['TRANSIT_STATION', 'RETAIL', 'THEATER']);

  // Detection tests
  assert.equal(isDeprecatedCategory('TRANSIT_STATION'), true);
  assert.equal(isDeprecatedCategory('transit_station'), true);
  assert.equal(isDeprecatedCategory('RETAIL'), true);
  assert.equal(isDeprecatedCategory('retail'), true);
  assert.equal(isDeprecatedCategory('THEATER'), true);
  assert.equal(isDeprecatedCategory('theater'), true);

  // Non-deprecated categories return false
  assert.equal(isDeprecatedCategory('HOSPITAL'), false);
  assert.equal(isDeprecatedCategory('METRO_STATION'), false);
  assert.equal(isDeprecatedCategory('SHOPPING_MALL'), false);
  assert.equal(isDeprecatedCategory(null), false);
  assert.equal(isDeprecatedCategory(undefined), false);

  // Label formatting tests (does not throw, returns readable label)
  assert.equal(getCategoryLabel('TRANSIT_STATION'), 'Transit Station (Historical)');
  assert.equal(getCategoryLabel('RETAIL'), 'Retail Store (Historical)');
  assert.equal(getCategoryLabel('THEATER'), 'Theater / Cinema (Historical)');

  // Active primary categories formatting
  assert.equal(getCategoryLabel('PHARMACY'), 'Pharmacy');
  assert.equal(getCategoryLabel('PUBLIC_TOILET'), 'Public Toilet');
  assert.equal(getCategoryLabel('PARKING'), 'Parking Facility');
  assert.equal(getCategoryLabel('MUSEUM'), 'Museum');
  assert.equal(getCategoryLabel('ATTRACTION'), 'Tourist Attraction');
  assert.equal(getCategoryLabel('BANK'), 'Bank');
  assert.equal(getCategoryLabel('ATM'), 'ATM');
});

// =============================================================================
// TEST 6: Missing Optional Fields Handling
// =============================================================================

test('Missing Fields: handles places with null optional attributes safely', () => {
  const minimalPlace = createMockPlace({
    address: '',
    city: undefined,
    state: undefined,
    postalCode: undefined,
    phone: undefined,
    website: undefined,
    description: undefined,
    distanceMeters: null,
    sourceName: undefined,
    externalSourceId: null,
  });

  const response: PagedPlacesResponse = {
    content: [minimalPlace],
    page: { number: 0, size: 10, totalElements: 1, totalPages: 1 },
  };

  const normalized = normalizePagedResponse(response);
  assert.equal(normalized.items.length, 1);
  const p = normalized.items[0];
  assert.equal(p.city, undefined);
  assert.equal(p.phone, undefined);
  assert.equal(p.website, undefined);
  assert.equal(p.distanceMeters, null);
});

// =============================================================================
// TEST 7: Invalid or Unexpected API Response Structures
// =============================================================================

test('Malformed Payloads: returns safe empty normalized structure without crashing', () => {
  // Test null
  const resNull = normalizeAnyPlacesResponse(null);
  assert.equal(resNull.items.length, 0);
  assert.equal(resNull.totalItems, 0);

  // Test undefined
  const resUndef = normalizeAnyPlacesResponse(undefined);
  assert.equal(resUndef.items.length, 0);

  // Test empty object
  const resEmptyObj = normalizeAnyPlacesResponse({});
  assert.equal(resEmptyObj.items.length, 0);

  // Test arbitrary string/number
  const resString = normalizeAnyPlacesResponse('Invalid string response');
  assert.equal(resString.items.length, 0);

  // Test object missing content or page
  const resBrokenPaged = normalizeAnyPlacesResponse({ content: 'not-an-array' });
  assert.equal(resBrokenPaged.items.length, 0);

  // Test discovery object with null places
  const resNullPlaces = normalizeDiscoveryResponse(null);
  assert.equal(resNullPlaces.items.length, 0);
  assert.equal(resNullPlaces.mode, 'DISCOVERY');
});

// =============================================================================
// TEST 8: Pagination Controls Boundary Behavior in Both Modes
// =============================================================================

test('Pagination Boundaries: hasPreviousPage and hasNextPage are accurate at edges', () => {
  // 1. Single page in PAGINATED mode
  const singlePagePaged: PagedPlacesResponse = {
    content: [createMockPlace()],
    page: { number: 0, size: 10, totalElements: 1, totalPages: 1 },
  };
  const normSinglePaged = normalizePagedResponse(singlePagePaged);
  assert.equal(normSinglePaged.hasPreviousPage, false);
  assert.equal(normSinglePaged.hasNextPage, false);

  // 2. Out-of-bounds clientPage in DISCOVERY mode clamps safely
  const discoveryData: PlaceDiscoveryResult = {
    places: [createMockPlace({ id: '1' }), createMockPlace({ id: '2' })],
    status: DiscoveryStatus.LIVE_RESULTS,
    liveCount: 2,
    fallbackCount: 0,
    providerAvailable: true,
  };

  // Requesting page 999 when only 1 page exists
  const clampedPage = normalizeDiscoveryResponse(discoveryData, 999, 10);
  assert.equal(clampedPage.currentPage, 0); // clamped to totalPages - 1 (0)
  assert.equal(clampedPage.totalPages, 1);
  assert.equal(clampedPage.hasPreviousPage, false);
  assert.equal(clampedPage.hasNextPage, false);

  // Requesting negative page number clamps to 0
  const negativePage = normalizeDiscoveryResponse(discoveryData, -5, 10);
  assert.equal(negativePage.currentPage, 0);
});
