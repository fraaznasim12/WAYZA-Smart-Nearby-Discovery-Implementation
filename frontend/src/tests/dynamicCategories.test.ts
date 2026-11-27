import test from 'node:test';
import assert from 'node:assert/strict';

import {
  syncCategories,
  fetchCategoriesWithRetry,
  getCategoryLabel,
  isDeprecatedCategory,
  DEPRECATED_CATEGORIES,
} from '../services/placesNormalization.ts';
import type { CategoryMeta } from '../types/place.ts';

// Complete 29-category registry matching backend PlaceDiscoveryService
const MOCK_BACKEND_CATEGORIES: CategoryMeta[] = [
  { code: 'HOSPITAL', displayName: 'Hospitals', group: 'HEALTHCARE', icon: 'Hospital' },
  { code: 'CLINIC', displayName: 'Clinics & Polyclinics', group: 'HEALTHCARE', icon: 'Stethoscope' },
  { code: 'DOCTORS', displayName: 'Doctors & Consultations', group: 'HEALTHCARE', icon: 'UserCheck' },
  { code: 'PHARMACY', displayName: 'Pharmacies & Medical Stores', group: 'HEALTHCARE', icon: 'Pill' },
  { code: 'DIAGNOSTIC_CENTRE', displayName: 'Diagnostic & Pathology Labs', group: 'HEALTHCARE', icon: 'Activity' },
  { code: 'MEDICAL_CENTRE', displayName: 'Community Health Centres', group: 'HEALTHCARE', icon: 'HeartPulse' },
  { code: 'SCHOOL', displayName: 'Schools', group: 'EDUCATION', icon: 'School' },
  { code: 'COLLEGE', displayName: 'Colleges & Institutes', group: 'EDUCATION', icon: 'GraduationCap' },
  { code: 'UNIVERSITY', displayName: 'Universities', group: 'EDUCATION', icon: 'BookOpen' },
  { code: 'LIBRARY', displayName: 'Public Libraries', group: 'EDUCATION', icon: 'Library' },
  { code: 'RAILWAY_STATION', displayName: 'Railway Stations', group: 'PUBLIC', icon: 'Train' },
  { code: 'METRO_STATION', displayName: 'Metro Stations', group: 'PUBLIC', icon: 'Subway' },
  { code: 'BUS_STATION', displayName: 'Bus Terminals & Stands', group: 'PUBLIC', icon: 'Bus' },
  { code: 'AIRPORT', displayName: 'Airports & Aviation Terminals', group: 'PUBLIC', icon: 'Plane' },
  { code: 'PUBLIC_TOILET', displayName: 'Public Toilets & Restrooms', group: 'PUBLIC', icon: 'Bath' },
  { code: 'PUBLIC_OFFICE', displayName: 'Government & Municipal Offices', group: 'PUBLIC', icon: 'Landmark' },
  { code: 'COMMUNITY_CENTRE', displayName: 'Community Centres', group: 'PUBLIC', icon: 'Building2' },
  { code: 'PARK', displayName: 'Parks & Public Gardens', group: 'PUBLIC', icon: 'Trees' },
  { code: 'RESTAURANT', displayName: 'Restaurants & Dining', group: 'COMMERCIAL', icon: 'Utensils' },
  { code: 'CAFE', displayName: 'Cafes & Bakeries', group: 'COMMERCIAL', icon: 'Coffee' },
  { code: 'HOTEL', displayName: 'Hotels & Lodging', group: 'COMMERCIAL', icon: 'Bed' },
  { code: 'SHOPPING_MALL', displayName: 'Shopping Malls', group: 'COMMERCIAL', icon: 'Store' },
  { code: 'SUPERMARKET', displayName: 'Supermarkets & Groceries', group: 'COMMERCIAL', icon: 'ShoppingBag' },
  { code: 'MARKET', displayName: 'Markets & Bazaars', group: 'COMMERCIAL', icon: 'Store' },
  { code: 'BANK', displayName: 'Banks', group: 'COMMERCIAL', icon: 'Building' },
  { code: 'ATM', displayName: 'ATMs & Cash Dispensers', group: 'COMMERCIAL', icon: 'CreditCard' },
  { code: 'PARKING', displayName: 'Parking Facilities', group: 'COMMERCIAL', icon: 'Car' },
  { code: 'MUSEUM', displayName: 'Museums & Art Galleries', group: 'PUBLIC', icon: 'Landmark' },
  { code: 'ATTRACTION', displayName: 'Tourist Attractions & Monuments', group: 'PUBLIC', icon: 'Sparkles' },
];

// =============================================================================
// TEST 1: Successful Dynamic Category Fetching & Synchronization
// =============================================================================

test('Dynamic Categories: preserves all 29 categories returned by backend registry', async () => {
  const fetcher = async () => MOCK_BACKEND_CATEGORIES;
  const fetched = await fetchCategoriesWithRetry(fetcher);

  assert.equal(fetched.length, 29);

  const synced = syncCategories(fetched, true);

  // 'ALL' (1) + Backend (29) + Deprecated (3: TRANSIT_STATION, RETAIL, THEATER) = 33 options
  assert.equal(synced.length, 33);
  assert.equal(synced[0].value, 'ALL');
  assert.equal(synced[0].label, 'All Categories');

  // Verify newly registered backend categories retain their display names
  const airport = synced.find((c) => c.value === 'AIRPORT');
  assert.ok(airport);
  assert.equal(airport.label, 'Airports & Aviation Terminals');

  const market = synced.find((c) => c.value === 'MARKET');
  assert.ok(market);
  assert.equal(market.label, 'Markets & Bazaars');

  const museum = synced.find((c) => c.value === 'MUSEUM');
  assert.ok(museum);
  assert.equal(museum.label, 'Museums & Art Galleries');

  const attraction = synced.find((c) => c.value === 'ATTRACTION');
  assert.ok(attraction);
  assert.equal(attraction.label, 'Tourist Attractions & Monuments');
});

// =============================================================================
// TEST 2: Category Selection & Correct Parameter Passed to Discovery
// =============================================================================

test('Category Selection: correctly maps selected category to discovery API parameters', () => {
  const synced = syncCategories(MOCK_BACKEND_CATEGORIES, true);

  // Helper function simulating ExplorePage parameter resolution
  function resolveDiscoveryCategoryParam(selectedValue: string): string | undefined {
    return selectedValue !== 'ALL' ? selectedValue : undefined;
  }

  // 1. 'ALL' passes undefined (searches across all categories)
  assert.equal(resolveDiscoveryCategoryParam('ALL'), undefined);

  // 2. Active category passes exact backend code
  const selectedCat = synced.find((c) => c.value === 'METRO_STATION');
  assert.ok(selectedCat);
  assert.equal(resolveDiscoveryCategoryParam(selectedCat.value), 'METRO_STATION');

  // 3. Deprecated category passes exact identifier
  assert.equal(resolveDiscoveryCategoryParam('TRANSIT_STATION'), 'TRANSIT_STATION');
  assert.equal(resolveDiscoveryCategoryParam('RETAIL'), 'RETAIL');
  assert.equal(resolveDiscoveryCategoryParam('THEATER'), 'THEATER');
});

// =============================================================================
// TEST 3: Empty Category Response Handling
// =============================================================================

test('Empty Category Response: gracefully falls back without inventing arbitrary categories', async () => {
  const emptyFetcher = async () => [];
  const fetched = await fetchCategoriesWithRetry(emptyFetcher);
  assert.equal(fetched.length, 0);

  const synced = syncCategories(fetched, true);

  // Should contain only 'ALL' and the 3 tolerated deprecated categories
  assert.equal(synced.length, 4);
  assert.equal(synced[0].value, 'ALL');
  assert.ok(synced.some((c) => c.value === 'TRANSIT_STATION'));
  assert.ok(synced.some((c) => c.value === 'RETAIL'));
  assert.ok(synced.some((c) => c.value === 'THEATER'));

  // When deprecated is false, contains only 'ALL'
  const syncedNoDeprecated = syncCategories([], false);
  assert.equal(syncedNoDeprecated.length, 1);
  assert.equal(syncedNoDeprecated[0].value, 'ALL');
});

// =============================================================================
// TEST 4: API Failure and Graceful Error Handling
// =============================================================================

test('API Failure: fetcher throws and propagates error cleanly to caller', async () => {
  const failingFetcher = async () => {
    throw new Error('500 Internal Server Error: Gateway timeout');
  };

  await assert.rejects(
    async () => {
      await fetchCategoriesWithRetry(failingFetcher, 1, 10);
    },
    {
      name: 'Error',
      message: '500 Internal Server Error: Gateway timeout',
    }
  );
});

// =============================================================================
// TEST 5: Retry Behavior
// =============================================================================

test('Retry Behavior: succeeds when transient failure resolves within maxRetries', async () => {
  let callCount = 0;
  const transientFetcher = async () => {
    callCount++;
    if (callCount < 2) {
      throw new Error('Network glitch');
    }
    return MOCK_BACKEND_CATEGORIES;
  };

  const result = await fetchCategoriesWithRetry(transientFetcher, 2, 20);
  assert.equal(callCount, 2);
  assert.equal(result.length, 29);
});

// =============================================================================
// TEST 6: Deprecated Category Compatibility
// =============================================================================

test('Deprecated Category Compatibility: TRANSIT_STATION, RETAIL, THEATER preserved and labeled', () => {
  assert.equal(isDeprecatedCategory('TRANSIT_STATION'), true);
  assert.equal(isDeprecatedCategory('RETAIL'), true);
  assert.equal(isDeprecatedCategory('THEATER'), true);

  assert.equal(getCategoryLabel('TRANSIT_STATION'), 'Transit Station (Historical)');
  assert.equal(getCategoryLabel('RETAIL'), 'Retail Store (Historical)');
  assert.equal(getCategoryLabel('THEATER'), 'Theater / Cinema (Historical)');

  for (const dep of DEPRECATED_CATEGORIES) {
    assert.ok(['TRANSIT_STATION', 'RETAIL', 'THEATER'].includes(dep));
  }
});

// =============================================================================
// TEST 7: Duplicate Category Handling
// =============================================================================

test('Duplicate Category Handling: deduplicates categories by code case-insensitively', () => {
  const duplicatesWithCases: CategoryMeta[] = [
    { code: 'HOSPITAL', displayName: 'Hospitals', group: 'HEALTHCARE', icon: 'Hospital' },
    { code: 'hospital', displayName: 'Hospitals Duplicate', group: 'HEALTHCARE', icon: 'Hospital' },
    { code: 'Hospital', displayName: 'Hospitals Mixed Case', group: 'HEALTHCARE', icon: 'Hospital' },
    { code: 'PHARMACY', displayName: 'Pharmacies', group: 'HEALTHCARE', icon: 'Pill' },
    { code: 'PHARMACY', displayName: 'Pharmacies Exact Duplicate', group: 'HEALTHCARE', icon: 'Pill' },
  ];

  const synced = syncCategories(duplicatesWithCases, false);

  // 'ALL' (1) + 'HOSPITAL' (1) + 'PHARMACY' (1) = 3 options
  assert.equal(synced.length, 3);
  assert.equal(synced[0].value, 'ALL');
  assert.equal(synced[1].value, 'HOSPITAL');
  assert.equal(synced[1].label, 'Hospitals');
  assert.equal(synced[2].value, 'PHARMACY');
  assert.equal(synced[2].label, 'Pharmacies');
});

// =============================================================================
// TEST 8: Unrecognized / Novel Backend Categories Preservation
// =============================================================================

test('Novel Backend Categories: does not silently discard newly added backend categories', () => {
  const novelCategories: CategoryMeta[] = [
    ...MOCK_BACKEND_CATEGORIES,
    { code: 'EV_CHARGING', displayName: 'EV Charging Stations', group: 'TRANSIT', icon: 'Zap' },
    { code: 'VETERINARY_CLINIC', displayName: 'Veterinary Clinics', group: 'HEALTHCARE', icon: 'Activity' },
  ];

  const synced = syncCategories(novelCategories, true);

  // 1 (ALL) + 31 (Backend: 29 + 2) + 3 (Deprecated) = 35
  assert.equal(synced.length, 35);

  const evOption = synced.find((c) => c.value === 'EV_CHARGING');
  assert.ok(evOption);
  assert.equal(evOption.label, 'EV Charging Stations');

  const vetOption = synced.find((c) => c.value === 'VETERINARY_CLINIC');
  assert.ok(vetOption);
  assert.equal(vetOption.label, 'Veterinary Clinics');
});
