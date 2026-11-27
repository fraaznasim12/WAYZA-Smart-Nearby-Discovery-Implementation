import type { FeatureStatus, FeatureType } from './accessibility';

export type PlaceCategory =
  // Primary Healthcare
  | 'HOSPITAL'
  | 'CLINIC'
  | 'DOCTORS'
  | 'PHARMACY'
  | 'MEDICAL_CENTRE'
  | 'DIAGNOSTIC_CENTRE'
  // Primary Education
  | 'COLLEGE'
  | 'UNIVERSITY'
  | 'SCHOOL'
  | 'LIBRARY'
  // Primary Transit
  | 'RAILWAY_STATION'
  | 'METRO_STATION'
  | 'BUS_STATION'
  | 'AIRPORT'
  // Primary Food & Hospitality
  | 'RESTAURANT'
  | 'CAFE'
  | 'HOTEL'
  // Primary Shopping
  | 'SHOPPING_MALL'
  | 'SUPERMARKET'
  | 'MARKET'
  // Primary Civic & Public Amenities
  | 'PUBLIC_TOILET'
  | 'PARK'
  | 'PUBLIC_OFFICE'
  | 'COMMUNITY_CENTRE'
  | 'PARKING'
  // Primary Culture & Tourism
  | 'MUSEUM'
  | 'ATTRACTION'
  // Primary Banking
  | 'BANK'
  | 'ATM'
  // Historical / Deprecated (Tolerated for backwards compatibility with legacy database records)
  | 'TRANSIT_STATION'
  | 'RETAIL'
  | 'THEATER'
  // Auxiliary / Fallback
  | 'PUBLIC_BUILDING'
  | 'EDUCATIONAL_INSTITUTION'
  | 'PUBLIC_TRANSPORT_TERMINAL'
  | 'OTHER';

export interface PlaceFeature {
  id: string;
  featureType: FeatureType;
  status: FeatureStatus;
  notes?: string;
  lastVerifiedAt?: string;
}

export interface Place {
  id: string;
  name: string;
  description?: string;
  category: PlaceCategory | string;
  address: string;
  city?: string;
  state?: string;
  postalCode?: string;
  country: string;
  latitude: number;
  longitude: number;
  distanceMeters?: number | null;
  phone?: string;
  website?: string;
  isActive: boolean;
  sourceName?: string;
  externalSourceId?: string | null;
  lastImportedAt?: string | null;
  features: PlaceFeature[];
  createdAt: string;
  updatedAt: string;
}

export interface PlaceFilterParams {
  q?: string;
  name?: string;
  category?: string;
  city?: string;
  state?: string;
  features?: string[];
  page?: number;
  size?: number;
  sort?: string;
}

export interface ViewportFilterParams {
  north: number;
  south: number;
  east: number;
  west: number;
  category?: string;
  page?: number;
  size?: number;
}

export interface NearbyFilterParams {
  lat: number;
  lng: number;
  radiusMeters?: number;
  category?: string;
  page?: number;
  size?: number;
}

export interface UserDeviceLocation {
  lat: number;
  lng: number;
  accuracy?: number;
  timestamp?: number;
}

export interface PageMetadata {
  size: number;
  number: number;
  totalElements: number;
  totalPages: number;
}

export interface PagedPlacesResponse {
  content: Place[];
  page: PageMetadata;
}

export interface PlaceCreatePayload {
  name: string;
  description?: string;
  category: string;
  address: string;
  city?: string;
  state?: string;
  postalCode?: string;
  country?: string;
  latitude: number;
  longitude: number;
  phone?: string;
  website?: string;
}

/**
 * Structured discovery statuses returned by OpenStreetMap provider / fallback pipeline.
 */
export const DiscoveryStatus = {
  LIVE_RESULTS: 'LIVE_RESULTS',
  LOCAL_FALLBACK: 'LOCAL_FALLBACK',
  NO_RESULTS: 'NO_RESULTS',
  PROVIDER_UNAVAILABLE: 'PROVIDER_UNAVAILABLE',
} as const;

export type DiscoveryStatus = (typeof DiscoveryStatus)[keyof typeof DiscoveryStatus];

/**
 * Structured discovery response envelope matching backend PlaceDiscoveryService.DiscoveryResult.
 */
export interface PlaceDiscoveryResult {
  places: Place[];
  status: DiscoveryStatus | string;
  statusMessage?: string | null;
  liveCount: number;
  fallbackCount: number;
  providerAvailable: boolean;
}

/**
 * Display mode indicating whether places were retrieved via standard Spring pagination
 * or dynamic live discovery.
 */
export type PlacesDisplayMode = 'PAGINATED' | 'DISCOVERY';

/**
 * Clean frontend normalization layer bridging Spring PagedPlacesResponse and flat DiscoveryResult.
 * Ensures type safety without fabricating server-side pagination metadata.
 */
export interface NormalizedPlacesResult {
  mode: PlacesDisplayMode;
  items: Place[];
  allPlaces: Place[];
  totalItems: number;
  currentPage: number;
  totalPages: number;
  pageSize: number;
  hasPreviousPage: boolean;
  hasNextPage: boolean;
  discoveryMeta?: {
    status: DiscoveryStatus | string;
    statusMessage?: string | null;
    liveCount: number;
    fallbackCount: number;
    providerAvailable: boolean;
  };
  springPage?: PageMetadata;
}

/**
 * Metadata for supported venue categories returned by backend registry.
 */
export interface CategoryMeta {
  code: string;
  displayName: string;
  group: string;
  icon: string;
}


