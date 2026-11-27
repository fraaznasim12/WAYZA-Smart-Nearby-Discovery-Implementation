import { apiClient } from './api';
import { ApiResponse } from '../types/auth';
import {
  Place,
  PagedPlacesResponse,
  PlaceFilterParams,
  NearbyFilterParams,
  ViewportFilterParams,
  PlaceCreatePayload,
  PlaceDiscoveryResult,
  CategoryMeta,
} from '../types/place';

export const placeService = {
  /**
   * Retrieves active venues with optional search query, category, city, state, and feature filters.
   */
  async getPlaces(params?: PlaceFilterParams): Promise<PagedPlacesResponse> {
    const response = await apiClient.get<ApiResponse<PagedPlacesResponse>>('/api/v1/places', {
      params: {
        q: params?.q || params?.name || undefined,
        category: params?.category && params.category !== 'ALL' ? params.category : undefined,
        city: params?.city || undefined,
        state: params?.state || undefined,
        features: params?.features && params.features.length > 0 ? params.features.join(',') : undefined,
        page: params?.page ?? 0,
        size: params?.size ?? 20,
        sort: params?.sort || 'name,asc',
      },
    });

    if (!response.data.success || !response.data.data) {
      throw new Error(response.data.error?.message || 'Failed to retrieve places');
    }

    return response.data.data;
  },

  /**
   * Viewport Spatial Search: Finds places within a map bounding box.
   */
  async getPlacesInViewport(params: ViewportFilterParams): Promise<PagedPlacesResponse> {
    const response = await apiClient.get<ApiResponse<PagedPlacesResponse>>('/api/v1/places/viewport', {
      params: {
        north: params.north,
        south: params.south,
        east: params.east,
        west: params.west,
        category: params.category && params.category !== 'ALL' ? params.category : undefined,
        page: params.page ?? 0,
        size: params.size ?? 50,
      },
    });

    if (!response.data.success || !response.data.data) {
      throw new Error(response.data.error?.message || 'Failed to retrieve viewport places');
    }

    return response.data.data;
  },

  /**
   * PostGIS Proximity Search: Finds places within a radius in meters from GPS coordinates.
   */
  async getNearbyPlaces(params: NearbyFilterParams): Promise<PagedPlacesResponse> {
    const response = await apiClient.get<ApiResponse<PagedPlacesResponse>>('/api/v1/places/nearby', {
      params: {
        lat: params.lat,
        lng: params.lng,
        radiusMeters: params.radiusMeters || 5000,
        category: params.category && params.category !== 'ALL' ? params.category : undefined,
        page: params.page ?? 0,
        size: params.size ?? 20,
      },
    });

    if (!response.data.success || !response.data.data) {
      throw new Error(response.data.error?.message || 'Failed to retrieve nearby places');
    }

    return response.data.data;
  },

  /**
   * Retrieves detailed information for a single place by its UUID.
   */
  async getPlaceById(id: string): Promise<Place> {
    const response = await apiClient.get<ApiResponse<Place>>(`/api/v1/places/${id}`);

    if (!response.data.success || !response.data.data) {
      throw new Error(response.data.error?.message || 'Failed to retrieve place details');
    }

    return response.data.data;
  },

  /**
   * Suggests a new venue from community reporting.
   * Registered in pending/inactive state until moderated.
   */
  async suggestPlace(payload: PlaceCreatePayload): Promise<Place> {
    const response = await apiClient.post<ApiResponse<Place>>('/api/v1/places/suggest', payload);

    if (!response.data.success || !response.data.data) {
      throw new Error(response.data.error?.message || 'Failed to suggest new place');
    }

    return response.data.data;
  },

  /**
   * Live Dynamic Place Discovery: Discovers real-world venues across OpenStreetMap
   * and authoritative directories beyond static seed records.
   */
  async discoverPlaces(params: {
    q?: string;
    city?: string;
    category?: string;
    lat?: number;
    lng?: number;
    radius?: number;
    forceLive?: boolean;
    limit?: number;
  }): Promise<PlaceDiscoveryResult> {
    const response = await apiClient.get<ApiResponse<PlaceDiscoveryResult>>('/api/v1/places/discover', {
      params: {
        q: params.q || undefined,
        city: params.city || undefined,
        category: params.category && params.category !== 'ALL' ? params.category : undefined,
        lat: params.lat,
        lng: params.lng,
        radius: params.radius,
        forceLive: params.forceLive ?? false,
        limit: params.limit ?? 25,
      },
    });

    if (!response.data.success || !response.data.data) {
      throw new Error(response.data.error?.message || 'Failed to discover places');
    }

    return response.data.data;
  },

  /**
   * Retrieves supported category taxonomy from the backend registry.
   */
  async getCategories(): Promise<CategoryMeta[]> {
    const response = await apiClient.get<ApiResponse<CategoryMeta[]>>('/api/v1/places/categories');
    if (!response.data.success || !response.data.data) {
      throw new Error(response.data.error?.message || 'Failed to retrieve categories');
    }
    return response.data.data;
  },
};

