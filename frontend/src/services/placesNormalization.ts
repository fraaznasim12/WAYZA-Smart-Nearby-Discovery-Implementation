import type {
  PagedPlacesResponse,
  PlaceDiscoveryResult,
  NormalizedPlacesResult,
  Place,
  CategoryMeta,
} from '../types/place.ts';
import { DiscoveryStatus } from '../types/place.ts';

/**
 * Historical / Deprecated categories that must remain tolerated for existing database records.
 * These are not deleted, renamed, or rewritten in the data store.
 */
export const DEPRECATED_CATEGORIES = ['TRANSIT_STATION', 'RETAIL', 'THEATER'] as const;

export type DeprecatedCategory = typeof DEPRECATED_CATEGORIES[number];

/**
 * Checks whether a given category string is one of the historical deprecated categories.
 */
export function isDeprecatedCategory(category: string | null | undefined): boolean {
  if (!category) return false;
  return (DEPRECATED_CATEGORIES as readonly string[]).includes(category.toUpperCase());
}

/**
 * Type guard for Spring Boot PagedPlacesResponse.
 */
export function isPagedPlacesResponse(data: unknown): data is PagedPlacesResponse {
  if (!data || typeof data !== 'object') return false;
  const candidate = data as Partial<PagedPlacesResponse>;
  return Array.isArray(candidate.content) && candidate.page !== undefined && typeof candidate.page === 'object';
}

/**
 * Type guard for backend DiscoveryResult.
 */
export function isDiscoveryResult(data: unknown): data is PlaceDiscoveryResult {
  if (!data || typeof data !== 'object') return false;
  const candidate = data as Partial<PlaceDiscoveryResult>;
  return Array.isArray(candidate.places) && typeof candidate.status === 'string';
}

/**
 * Normalizes a standard Spring PagedPlacesResponse into a type-safe NormalizedPlacesResult.
 * Preserves the original Spring PageMetadata without fabrication.
 */
export function normalizePagedResponse(response: PagedPlacesResponse | null | undefined): NormalizedPlacesResult {
  if (!response || !Array.isArray(response.content)) {
    return {
      mode: 'PAGINATED',
      items: [],
      allPlaces: [],
      totalItems: 0,
      currentPage: 0,
      totalPages: 1,
      pageSize: 10,
      hasPreviousPage: false,
      hasNextPage: false,
    };
  }

  const page = response.page;
  const content = response.content;
  const totalItems = typeof page?.totalElements === 'number' ? page.totalElements : content.length;
  const currentPage = typeof page?.number === 'number' ? Math.max(0, page.number) : 0;
  const totalPages = typeof page?.totalPages === 'number' ? Math.max(1, page.totalPages) : 1;
  const pageSize = typeof page?.size === 'number' && page.size > 0 ? page.size : 10;

  return {
    mode: 'PAGINATED',
    items: content,
    allPlaces: content,
    totalItems,
    currentPage,
    totalPages,
    pageSize,
    hasPreviousPage: currentPage > 0,
    hasNextPage: currentPage < totalPages - 1,
    springPage: page,
    discoveryMeta: undefined,
  };
}

/**
 * Filters places by required accessibility feature codes using strict AND semantics:
 * a place matches if and only if EVERY code in `requiredFeatures` has a corresponding
 * feature record with `status === 'AVAILABLE'`.
 *
 * `UNKNOWN`, `NOT_AVAILABLE`, and `NOT_VERIFIED` are never treated as accessible.
 * Does not mutate the input `places` array or any `Place` / feature objects.
 */
export function filterPlacesByFeatures(
  places: Place[],
  requiredFeatures: string[] | null | undefined
): Place[] {
  if (!Array.isArray(places)) return [];
  if (!Array.isArray(requiredFeatures) || requiredFeatures.length === 0) {
    return [...places];
  }

  const normalizedCodes = Array.from(
    new Set(
      requiredFeatures
        .map((c) => (typeof c === 'string' ? c.trim().toUpperCase() : ''))
        .filter((c) => c.length > 0)
    )
  );

  if (normalizedCodes.length === 0) {
    return [...places];
  }

  return places.filter((place) => {
    const features = Array.isArray(place?.features) ? place.features : [];
    return normalizedCodes.every((code) =>
      features.some(
        (f) =>
          typeof f?.featureType === 'string' &&
          f.featureType.toUpperCase() === code &&
          f.status === 'AVAILABLE'
      )
    );
  });
}

/**
 * Normalizes a flat DiscoveryResult into a type-safe NormalizedPlacesResult.
 * Handles client-side feature filtering (AND semantics) and pagination explicitly
 * without mutating `result.places` or fabricating Spring PageMetadata.
 */
export function normalizeDiscoveryResponse(
  result: PlaceDiscoveryResult | null | undefined,
  clientPage = 0,
  pageSize = 10,
  requiredFeatures: string[] = []
): NormalizedPlacesResult {
  if (!result || !Array.isArray(result.places)) {
    return {
      mode: 'DISCOVERY',
      items: [],
      allPlaces: [],
      totalItems: 0,
      currentPage: 0,
      totalPages: 1,
      pageSize: Math.max(1, pageSize),
      hasPreviousPage: false,
      hasNextPage: false,
      discoveryMeta: {
        status: result?.status ?? DiscoveryStatus.NO_RESULTS,
        statusMessage: result?.statusMessage ?? null,
        liveCount: result?.liveCount ?? 0,
        fallbackCount: result?.fallbackCount ?? 0,
        providerAvailable: result?.providerAvailable ?? false,
      },
      springPage: undefined,
    };
  }

  const allPlaces = result.places;
  const filteredPlaces = filterPlacesByFeatures(allPlaces, requiredFeatures);
  const totalItems = filteredPlaces.length;
  const safePageSize = Math.max(1, pageSize);
  const totalPages = Math.max(1, Math.ceil(totalItems / safePageSize));
  const safePage = Math.max(0, Math.min(clientPage, totalPages - 1));

  const startIndex = safePage * safePageSize;
  const paginatedSlice = filteredPlaces.slice(startIndex, startIndex + safePageSize);

  return {
    mode: 'DISCOVERY',
    items: paginatedSlice,
    allPlaces,
    totalItems,
    currentPage: safePage,
    totalPages,
    pageSize: safePageSize,
    hasPreviousPage: safePage > 0,
    hasNextPage: safePage < totalPages - 1,
    discoveryMeta: {
      status: result.status,
      statusMessage: result.statusMessage ?? null,
      liveCount: result.liveCount ?? 0,
      fallbackCount: result.fallbackCount ?? 0,
      providerAvailable: result.providerAvailable ?? true,
    },
    springPage: undefined, // Explicitly no fabricated Spring metadata
  };
}

/**
 * Re-applies feature filtering and client-side pagination to an already-fetched
 * DISCOVERY NormalizedPlacesResult without issuing another network request.
 */
export function applyDiscoveryFiltersAndPagination(
  existing: NormalizedPlacesResult,
  requiredFeatures: string[] = [],
  clientPage = 0,
  pageSize = existing.pageSize || 10
): NormalizedPlacesResult {
  const allPlaces = Array.isArray(existing.allPlaces) ? existing.allPlaces : [];
  const filteredPlaces = filterPlacesByFeatures(allPlaces, requiredFeatures);
  const totalItems = filteredPlaces.length;
  const safePageSize = Math.max(1, pageSize);
  const totalPages = Math.max(1, Math.ceil(totalItems / safePageSize));
  const safePage = Math.max(0, Math.min(clientPage, totalPages - 1));
  const startIndex = safePage * safePageSize;
  const paginatedSlice = filteredPlaces.slice(startIndex, startIndex + safePageSize);

  return {
    ...existing,
    items: paginatedSlice,
    allPlaces,
    totalItems,
    currentPage: safePage,
    totalPages,
    pageSize: safePageSize,
    hasPreviousPage: safePage > 0,
    hasNextPage: safePage < totalPages - 1,
  };
}

/**
 * Universal safe normalizer that automatically discriminates between PagedPlacesResponse,
 * DiscoveryResult, or unexpected malformed payloads.
 */
export function normalizeAnyPlacesResponse(
  data: unknown,
  clientPage = 0,
  pageSize = 10,
  requiredFeatures: string[] = []
): NormalizedPlacesResult {
  if (isPagedPlacesResponse(data)) {
    return normalizePagedResponse(data);
  }

  if (isDiscoveryResult(data)) {
    return normalizeDiscoveryResponse(data, clientPage, pageSize, requiredFeatures);
  }

  // Graceful fallback for unexpected or empty objects
  console.warn('Unknown or malformed places API response format; defaulting to empty view:', data);
  return {
    mode: 'PAGINATED',
    items: [],
    allPlaces: [],
    totalItems: 0,
    currentPage: 0,
    totalPages: 1,
    pageSize: Math.max(1, pageSize),
    hasPreviousPage: false,
    hasNextPage: false,
    springPage: undefined,
    discoveryMeta: undefined,
  };
}

/**
 * Maps any category code (active, historical/deprecated, or fallback) to a user-friendly label.
 * Never throws an error when an unexpected or deprecated category is encountered.
 */
export function getCategoryLabel(category: string | null | undefined): string {
  if (!category) return 'Place';
  const upper = category.toUpperCase().trim();

  switch (upper) {
    // Deprecated categories
    case 'TRANSIT_STATION':
      return 'Transit Station (Historical)';
    case 'RETAIL':
      return 'Retail Store (Historical)';
    case 'THEATER':
      return 'Theater / Cinema (Historical)';

    // Healthcare
    case 'HOSPITAL':
      return 'Hospital';
    case 'CLINIC':
      return 'Clinic';
    case 'DOCTORS':
      return 'Doctor / Clinic';
    case 'PHARMACY':
      return 'Pharmacy';
    case 'MEDICAL_CENTRE':
      return 'Medical Centre';
    case 'DIAGNOSTIC_CENTRE':
      return 'Diagnostic Centre';

    // Education
    case 'SCHOOL':
      return 'School';
    case 'COLLEGE':
      return 'College';
    case 'UNIVERSITY':
      return 'University';
    case 'LIBRARY':
      return 'Library';

    // Transit
    case 'RAILWAY_STATION':
      return 'Railway Station';
    case 'METRO_STATION':
      return 'Metro Station';
    case 'BUS_STATION':
      return 'Bus Station';
    case 'AIRPORT':
      return 'Airport';

    // Food & Hospitality
    case 'RESTAURANT':
      return 'Restaurant';
    case 'CAFE':
      return 'Cafe';
    case 'HOTEL':
      return 'Hotel';

    // Shopping
    case 'SHOPPING_MALL':
      return 'Shopping Mall';
    case 'SUPERMARKET':
      return 'Supermarket';
    case 'MARKET':
      return 'Market';

    // Civic & Amenities
    case 'PUBLIC_TOILET':
      return 'Public Toilet';
    case 'PARK':
      return 'Public Park';
    case 'PUBLIC_OFFICE':
      return 'Government Office';
    case 'COMMUNITY_CENTRE':
      return 'Community Centre';
    case 'PARKING':
      return 'Parking Facility';

    // Culture & Tourism
    case 'MUSEUM':
      return 'Museum';
    case 'ATTRACTION':
      return 'Tourist Attraction';

    // Banking
    case 'BANK':
      return 'Bank';
    case 'ATM':
      return 'ATM';

    // Auxiliary
    case 'PUBLIC_BUILDING':
      return 'Public Building';
    case 'EDUCATIONAL_INSTITUTION':
      return 'Educational Institution';
    case 'PUBLIC_TRANSPORT_TERMINAL':
      return 'Transport Terminal';

    default:
      // Return formatted string from SNAKE_CASE without throwing
      return upper
        .split('_')
        .map((w) => w.charAt(0) + w.slice(1).toLowerCase())
        .join(' ');
  }
}

/**
 * Merges secondary list of places into primary without duplicates, keyed by place ID.
 */
export function mergeAndDeduplicatePlaces(primary: Place[], secondary: Place[]): Place[] {
  if (!Array.isArray(primary) && !Array.isArray(secondary)) return [];
  if (!Array.isArray(primary)) return secondary || [];
  if (!Array.isArray(secondary)) return primary || [];

  const seen = new Set<string>();
  const result: Place[] = [];

  for (const p of primary) {
    if (p && p.id && !seen.has(p.id)) {
      seen.add(p.id);
      result.push(p);
    }
  }

  for (const p of secondary) {
    if (p && p.id && !seen.has(p.id)) {
      seen.add(p.id);
      result.push(p);
    }
  }

  return result;
}

/**
 * Clamps a search radius in meters to backend acceptable boundaries (50m to 50,000m).
 */
export function clampRadius(radiusMeters: number | undefined | null, defaultRadius = 5000): number {
  if (typeof radiusMeters !== 'number' || isNaN(radiusMeters) || !isFinite(radiusMeters)) {
    return defaultRadius;
  }
  return Math.min(50000, Math.max(50, Math.round(radiusMeters)));
}

/**
 * Computes center coordinates and approximate radius in meters from a bounding box.
 */
export function computeBoundingBoxCenterAndRadius(bounds: {
  north: number;
  south: number;
  east: number;
  west: number;
}): { lat: number; lng: number; radiusMeters: number } {
  const centerLat = (bounds.north + bounds.south) / 2;
  const centerLng = (bounds.east + bounds.west) / 2;

  // Approximate meters per degree latitude (~111,320m)
  const latDeltaMeters = Math.abs(bounds.north - bounds.south) * 111320;
  // Approximate meters per degree longitude
  const lngDeltaMeters =
    Math.abs(bounds.east - bounds.west) * 111320 * Math.cos((centerLat * Math.PI) / 180);

  // Hypotenuse / 2 represents half-diagonal distance to corners
  const radius = Math.hypot(latDeltaMeters, lngDeltaMeters) / 2;
  const radiusMeters = clampRadius(radius, 5000);

  return {
    lat: Number(centerLat.toFixed(6)),
    lng: Number(centerLng.toFixed(6)),
    radiusMeters,
  };
}

/**
 * Normalized category option used by dropdowns and filter bars.
 */
export interface CategoryOption {
  label: string;
  value: string;
  group?: string;
  iconName?: string;
}

/**
 * Synchronizes categories dynamically fetched from the backend registry:
 * - Deduplicates categories by code (case-insensitive).
 * - Preserves backend code identifiers and display labels.
 * - Always includes 'All Categories' (value 'ALL') at index 0.
 * - Preserves historical deprecated categories (TRANSIT_STATION, RETAIL, THEATER) so legacy records remain filterable.
 * - Does NOT invent any arbitrary additional categories.
 */
export function syncCategories(
  backendCategories: CategoryMeta[] | null | undefined,
  includeDeprecated = true
): CategoryOption[] {
  const options: CategoryOption[] = [
    { label: 'All Categories', value: 'ALL' },
  ];

  const seenCodes = new Set<string>();
  seenCodes.add('ALL');

  if (Array.isArray(backendCategories)) {
    for (const cat of backendCategories) {
      if (cat && typeof cat.code === 'string' && cat.code.trim()) {
        const codeUpper = cat.code.trim().toUpperCase();
        if (!seenCodes.has(codeUpper)) {
          seenCodes.add(codeUpper);
          options.push({
            label: cat.displayName || getCategoryLabel(codeUpper),
            value: codeUpper,
            group: cat.group,
            iconName: cat.icon,
          });
        }
      }
    }
  }

  // Preserve deprecated / historical categories
  if (includeDeprecated) {
    for (const dep of DEPRECATED_CATEGORIES) {
      if (!seenCodes.has(dep)) {
        seenCodes.add(dep);
        options.push({
          label: getCategoryLabel(dep),
          value: dep,
          group: 'HISTORICAL',
        });
      }
    }
  }

  return options;
}

/**
 * Executes category fetching with automatic retry for resilience against transient network failures.
 */
export async function fetchCategoriesWithRetry(
  fetcher: () => Promise<CategoryMeta[]>,
  maxRetries = 2,
  delayMs = 200
): Promise<CategoryMeta[]> {
  let lastError: unknown;
  for (let attempt = 0; attempt <= maxRetries; attempt++) {
    try {
      const data = await fetcher();
      if (Array.isArray(data)) {
        return data;
      }
      return [];
    } catch (err) {
      lastError = err;
      if (attempt < maxRetries) {
        await new Promise((resolve) => setTimeout(resolve, delayMs));
      }
    }
  }
  throw lastError;
}

/**
 * Validates coordinate pair ensuring latitude [-90, 90] and longitude [-180, 180],
 * rejecting NaN, Infinity, and invalid [0, 0] null island.
 */
export function isValidCoordinate(lat: unknown, lng: unknown): boolean {
  if (typeof lat !== 'number' || typeof lng !== 'number') return false;
  if (!isFinite(lat) || !isFinite(lng)) return false;
  if (isNaN(lat) || isNaN(lng)) return false;
  if (lat < -90 || lat > 90 || lng < -180 || lng > 180) return false;
  if (lat === 0 && lng === 0) return false;
  return true;
}

/**
 * Formats coordinates for human-readable display (e.g. "28.6139° N, 77.2090° E").
 */
export function formatCoordinates(lat: number, lng: number): string {
  if (!isValidCoordinate(lat, lng)) return 'Invalid coordinates';
  const latDir = lat >= 0 ? 'N' : 'S';
  const lngDir = lng >= 0 ? 'E' : 'W';
  return `${Math.abs(lat).toFixed(4)}° ${latDir}, ${Math.abs(lng).toFixed(4)}° ${lngDir}`;
}

/**
 * Guard against rapid repeated discovery calls (client-side cooldown).
 */
export function isSearchThrottled(lastSearchTimestamp: number, cooldownMs = 800): boolean {
  return Date.now() - lastSearchTimestamp < cooldownMs;
}
