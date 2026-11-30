import React, { useState, useEffect, useCallback, useMemo, useRef } from 'react';
import { useSearchParams, Link, useLocation } from 'react-router-dom';
import { IndianLocationSelector } from '../components/common/IndianLocationSelector';
import {
  Search,
  MapPin,
  RotateCcw,
  Map as MapIcon,
  List,
  Building2,
  GraduationCap,
  Train,
  Utensils,
  Store,
  Landmark,
  Coffee,
  BookOpen,
  Trees,
  Film,
  Navigation,
  ChevronLeft,
  ChevronRight,
  Phone,
  Globe,
  ExternalLink,
  X,
  AlertCircle,
  Loader2,
  Sparkles,
  ArrowRight,
  CheckCircle2,
  Pill,
  Car,
  CreditCard,
  Bath,
  Building,
  Hotel as HotelIcon,
  Bus,
  Plane,
  RefreshCw,
} from 'lucide-react';
import { PageLayout } from '../components/layout/PageLayout';
import { StatusBadge } from '../components/common/StatusBadge';
import { PlaceMap, SelectedLocationInfo, AiMapRecommendationItem } from '../components/map/PlaceMap';
import { placeService } from '../services/placeService';
import { Place, PageMetadata, NormalizedPlacesResult, CategoryMeta } from '../types/place';
import {
  normalizeAnyPlacesResponse,
  applyDiscoveryFiltersAndPagination,
  filterPlacesByFeatures,
  getCategoryLabel,
  isDeprecatedCategory,
  mergeAndDeduplicatePlaces,
  computeBoundingBoxCenterAndRadius,
  clampRadius,
  syncCategories,
  fetchCategoriesWithRetry,
  CategoryOption,
  isValidCoordinate,
  isSearchThrottled,
} from '../services/placesNormalization';
import { AccessibilityProfileSection } from '../components/accessibility/AccessibilityProfileSection';
import { CommunityReviewsSection } from '../components/community/CommunityReviewsSection';
import { useAuth } from '../context/AuthContext';
import { LocationSuggestion } from '../services/locationService';

export interface RecommendationNavItem {
  placeId: string;
  placeName?: string;
  matchReason?: string;
  evidenceLevel?: string;
  place?: Place;
}

interface LocationNavState {
  aiRecommendation?: RecommendationNavItem;
  aiRecommendations?: RecommendationNavItem[];
  allRecommendations?: RecommendationNavItem[];
}

export const ExplorePage: React.FC = () => {
  const [searchParams, setSearchParams] = useSearchParams();
  const location = useLocation();
  const { isAuthenticated } = useAuth();

  // Search Input State (controlled inputs)
  const [searchInput, setSearchInput] = useState<string>(searchParams.get('q') || '');
  const [cityInput, setCityInput] = useState<string>(searchParams.get('city') || '');
  const [stateInput, setStateInput] = useState<string>(searchParams.get('state') || '');

  // Selected Administrative Location (City/District/State) for Smart Map
  const [selectedLocation, setSelectedLocation] = useState<SelectedLocationInfo | null>(() => {
    const city = searchParams.get('city');
    const state = searchParams.get('state');
    if (city || state) {
      return { city: city || null, state: state || null, lat: null, lng: null };
    }
    return null;
  });

  // AI Recommendation State for Smart Map
  const [aiRecommendations, setAiRecommendations] = useState<AiMapRecommendationItem[]>([]);
  const aiResolvedPlacesRef = useRef<Place[]>([]);

  // Fast lookup for AI recommended place items
  const aiRecMap = useMemo(
    () => new Map(aiRecommendations.map((r) => [r.placeId, r])),
    [aiRecommendations]
  );

  // Applied Filter State (triggers API query)
  const [searchQuery, setSearchQuery] = useState<string>(searchParams.get('q') || '');
  const [selectedCategory, setSelectedCategory] = useState<string>(searchParams.get('category') || 'ALL');
  const [cityFilter, setCityFilter] = useState<string>(searchParams.get('city') || '');
  const [stateFilter, setStateFilter] = useState<string>(searchParams.get('state') || '');
  const [selectedFeatures, setSelectedFeatures] = useState<string[]>([]);
  const [currentPage, setCurrentPage] = useState<number>(0);
  const [pageSize] = useState<number>(10);

  // Geolocation & Nearby State
  const [isNearbyActive, setIsNearbyActive] = useState<boolean>(false);
  const [userLocation, setUserLocation] = useState<{ lat: number; lng: number; accuracy?: number } | null>(null);
  const [radiusMeters, setRadiusMeters] = useState<number>(5000);
  const [isLiveDiscoveryMode, setIsLiveDiscoveryMode] = useState<boolean>(true);
  const [isForceLive, setIsForceLive] = useState<boolean>(false);
  const [geoError, setGeoError] = useState<string | null>(null);
  const [geoSuccessMessage, setGeoSuccessMessage] = useState<string | null>(null);
  const [isLocating, setIsLocating] = useState<boolean>(false);

  // Map-Click Discovery State
  const [clickedLocation, setClickedLocation] = useState<{ lat: number; lng: number } | null>(null);
  const [isMapClickSearching, setIsMapClickSearching] = useState<boolean>(false);
  const lastClickSearchTimestampRef = useRef<number>(0);

  // Data & Selection State
  const [places, setPlaces] = useState<Place[]>([]);
  const [normalizedResult, setNormalizedResult] = useState<NormalizedPlacesResult | null>(null);
  const [pageMetadata, setPageMetadata] = useState<PageMetadata>({
    size: 10,
    number: 0,
    totalElements: 0,
    totalPages: 0,
  });
  const [selectedPlaceId, setSelectedPlaceId] = useState<string | null>(null);
  const [showMapView, setShowMapView] = useState<boolean>(true);
  const [isLoading, setIsLoading] = useState<boolean>(true);
  const [isRefreshingLive, setIsRefreshingLive] = useState<boolean>(false);
  const [apiError, setApiError] = useState<string | null>(null);

  // Dynamic Category Registry State
  const [backendCategories, setBackendCategories] = useState<CategoryMeta[]>([]);
  const [isCategoriesLoading, setIsCategoriesLoading] = useState<boolean>(true);
  const [categoriesError, setCategoriesError] = useState<string | null>(null);

  // Dynamic Category Synchronization
  const loadCategories = useCallback(async () => {
    setIsCategoriesLoading(true);
    setCategoriesError(null);
    try {
      const data = await fetchCategoriesWithRetry(() => placeService.getCategories(), 2, 500);
      setBackendCategories(data);
    } catch (err: unknown) {
      console.warn('Failed to retrieve categories from backend registry:', err);
      const msg = err instanceof Error ? err.message : 'Unable to load categories';
      setCategoriesError(msg);
    } finally {
      setIsCategoriesLoading(false);
    }
  }, []);

  useEffect(() => {
    loadCategories();
  }, [loadCategories]);

  const detailsRef = useRef<HTMLDivElement | null>(null);

  // Sync state with URL parameters
  useEffect(() => {
    const q = searchParams.get('q') || '';
    setSearchQuery(q);
    setSearchInput(q);
    const cat = searchParams.get('category') || 'ALL';
    setSelectedCategory(cat);
    const city = searchParams.get('city') || '';
    setCityFilter(city);
    setCityInput(city);
    const stateVal = searchParams.get('state') || '';
    setStateFilter(stateVal);
    setStateInput(stateVal);
    const feat = searchParams.get('feature');
    if (feat) {
      setSelectedFeatures([feat]);
    }
    if (city || stateVal) {
      setSelectedLocation((prev) => {
        if (prev && (prev.city === city || (!city && prev.state === stateVal)) && prev.lat && prev.lng) {
          return prev;
        }
        return { city: city || null, state: stateVal || null, lat: null, lng: null };
      });
    } else {
      setSelectedLocation(null);
    }
  }, [searchParams]);

  // Smooth scroll to selected place details on mobile / viewport focus
  useEffect(() => {
    if (selectedPlaceId && detailsRef.current) {
      detailsRef.current.scrollIntoView({ behavior: 'smooth', block: 'nearest' });
    }
  }, [selectedPlaceId]);

  // Synchronize AI recommendations & resolve target venue from navigation/URL
  useEffect(() => {
    const rawTargetPlaceId = searchParams.get('placeId');
    const targetPlaceId = rawTargetPlaceId && rawTargetPlaceId.trim() ? rawTargetPlaceId.trim() : null;
    const isAiRec = searchParams.get('aiRec') === 'true';
    const navState = location.state as LocationNavState | null;

    // Helper: validate numeric coordinates on Place
    const hasValidCoordinates = (p: unknown): p is Place => {
      return Boolean(
        p &&
        typeof p === 'object' &&
        typeof (p as Place).id === 'string' &&
        typeof (p as Place).latitude === 'number' &&
        typeof (p as Place).longitude === 'number' &&
        !isNaN((p as Place).latitude) &&
        !isNaN((p as Place).longitude)
      );
    };

    // 1. Process structured recommendations from React Router location.state
    // Prioritize allRecommendations, fall back to aiRecommendations or aiRecommendation
    const incomingList: RecommendationNavItem[] =
      Array.isArray(navState?.allRecommendations) && navState.allRecommendations.length > 0
        ? navState.allRecommendations
        : Array.isArray(navState?.aiRecommendations) && navState.aiRecommendations.length > 0
          ? navState.aiRecommendations
          : navState?.aiRecommendation
            ? [navState.aiRecommendation]
            : [];

    // Deduplicate valid incoming recommendations by placeId
    const validRecsMap = new Map<string, RecommendationNavItem>();
    for (const item of incomingList) {
      if (item && typeof item === 'object' && typeof item.placeId === 'string') {
        const pid = item.placeId.trim();
        if (pid && !validRecsMap.has(pid)) {
          const matchReason =
            typeof item.matchReason === 'string' && item.matchReason.trim()
              ? item.matchReason.trim()
              : undefined;
          const placeName =
            typeof item.placeName === 'string' && item.placeName.trim()
              ? item.placeName.trim()
              : item.place?.name?.trim() || undefined;
          const evidenceLevel =
            typeof item.evidenceLevel === 'string' && item.evidenceLevel.trim()
              ? item.evidenceLevel.trim()
              : undefined;

          validRecsMap.set(pid, {
            placeId: pid,
            placeName,
            matchReason,
            evidenceLevel,
            place: item.place,
          });
        }
      }
    }

    // If targetPlaceId is in URL with aiRec=true, ensure it is registered in validRecsMap
    if (isAiRec && targetPlaceId && !validRecsMap.has(targetPlaceId)) {
      const singleNav =
        navState?.aiRecommendation?.placeId?.trim() === targetPlaceId
          ? navState.aiRecommendation
          : undefined;

      const matchReason =
        typeof singleNav?.matchReason === 'string' && singleNav.matchReason.trim()
          ? singleNav.matchReason.trim()
          : undefined;
      const placeName =
        typeof singleNav?.placeName === 'string' && singleNav.placeName.trim()
          ? singleNav.placeName.trim()
          : singleNav?.place?.name?.trim() || undefined;
      const evidenceLevel =
        typeof singleNav?.evidenceLevel === 'string' && singleNav.evidenceLevel.trim()
          ? singleNav.evidenceLevel.trim()
          : undefined;

      validRecsMap.set(targetPlaceId, {
        placeId: targetPlaceId,
        placeName,
        matchReason,
        evidenceLevel,
        place: singleNav?.place,
      });
    }

    // Register all valid recommendations in aiRecommendations state
    if (validRecsMap.size > 0) {
      const recItems: AiMapRecommendationItem[] = Array.from(validRecsMap.values()).map((r) => ({
        placeId: r.placeId,
        placeName: r.placeName,
        matchReason: r.matchReason,
        evidenceLevel: r.evidenceLevel,
      }));
      setAiRecommendations(recItems);
    } else if (!isAiRec) {
      setAiRecommendations((prev) => (prev.length > 0 ? [] : prev));
      aiResolvedPlacesRef.current = [];
    }

    // 2. Add any embedded places with valid coordinates directly to places list
    const embeddedPlaces = Array.from(validRecsMap.values())
      .map((r) => r.place)
      .filter(hasValidCoordinates);

    if (embeddedPlaces.length > 0) {
      embeddedPlaces.forEach((sp) => {
        if (!aiResolvedPlacesRef.current.some((p) => p.id === sp.id)) {
          aiResolvedPlacesRef.current.push(sp);
        }
      });
      setPlaces((prev) => {
        const existingIds = new Set(prev.map((p) => p.id));
        const newPlaces = embeddedPlaces.filter((p) => !existingIds.has(p.id));
        return newPlaces.length > 0 ? [...newPlaces, ...prev] : prev;
      });
    }

    // 3. Resolve places lacking valid coordinates via placeService.getPlaceById
    const idsToResolve = new Set<string>();
    for (const r of validRecsMap.values()) {
      if (!hasValidCoordinates(r.place)) {
        idsToResolve.add(r.placeId);
      }
    }
    if (targetPlaceId) {
      const matchingRec = validRecsMap.get(targetPlaceId);
      if (!matchingRec || !hasValidCoordinates(matchingRec.place)) {
        idsToResolve.add(targetPlaceId);
      }
    }

    idsToResolve.forEach((id) => {
      // Check if already in aiResolvedPlacesRef
      const alreadyResolved = aiResolvedPlacesRef.current.find((p) => p.id === id);
      if (alreadyResolved) {
        setPlaces((curr) => (curr.some((p) => p.id === id) ? curr : [alreadyResolved, ...curr]));
        return;
      }

      placeService
        .getPlaceById(id)
        .then((fetchedPlace) => {
          if (hasValidCoordinates(fetchedPlace)) {
            if (!aiResolvedPlacesRef.current.some((p) => p.id === fetchedPlace.id)) {
              aiResolvedPlacesRef.current.push(fetchedPlace);
            }
            setPlaces((curr) => {
              if (curr.some((p) => p.id === fetchedPlace.id)) return curr;
              return [fetchedPlace, ...curr];
            });
            // Update placeName in aiRecommendations if previously missing
            setAiRecommendations((currRecs) =>
              currRecs.map((rec) =>
                rec.placeId === fetchedPlace.id && !rec.placeName
                  ? { ...rec, placeName: fetchedPlace.name }
                  : rec
              )
            );
          } else {
            console.warn('Fetched place lacks valid numeric coordinates:', id, fetchedPlace);
          }
        })
        .catch((err) => {
          console.warn('Could not resolve place by placeId:', id, err);
        });
    });

    // 4. Select target place if specified in URL
    if (targetPlaceId) {
      setSelectedPlaceId(targetPlaceId);
    }
  }, [searchParams, location.state]);

  const selectedAiRec = useMemo(
    () => (selectedPlaceId ? aiRecMap.get(selectedPlaceId) || null : null),
    [selectedPlaceId, aiRecMap]
  );

  // Synchronized Categories: Dynamically built from backend registry + historical deprecated support
  const categories = useMemo<CategoryOption[]>(() => {
    return syncCategories(backendCategories, true);
  }, [backendCategories]);

  // Query Places from Backend
  const loadPlaces = useCallback(async (pageOverride?: number, forceLiveOverride?: boolean) => {
    const targetPage = typeof pageOverride === 'number' ? pageOverride : 0;
    const effectiveForceLive = forceLiveOverride ?? isForceLive;
    setIsLoading(true);
    setApiError(null);

    try {
      if (isNearbyActive && userLocation) {
        if (isLiveDiscoveryMode || forceLiveOverride) {
          // Live Dynamic Discovery via OpenStreetMap and Provider Engine
          const discoveryData = await placeService.discoverPlaces({
            lat: userLocation.lat,
            lng: userLocation.lng,
            radius: clampRadius(radiusMeters),
            category: selectedCategory !== 'ALL' ? selectedCategory : undefined,
            forceLive: effectiveForceLive,
            limit: 50,
          });
          const normalized = normalizeAnyPlacesResponse(discoveryData, targetPage, pageSize, selectedFeatures);
          setNormalizedResult(normalized);
          const combined = mergeAndDeduplicatePlaces(normalized.items, aiResolvedPlacesRef.current);
          setPlaces(combined);
          if (normalized.springPage) {
            setPageMetadata(normalized.springPage);
          }
        } else {
          // PostGIS Nearby Search with optional category filter + client-side Four-State feature filter
          const data = await placeService.getNearbyPlaces({
            lat: userLocation.lat,
            lng: userLocation.lng,
            radiusMeters: clampRadius(radiusMeters),
            category: selectedCategory !== 'ALL' ? selectedCategory : undefined,
            page: targetPage,
            size: pageSize,
          });
          const normalized = normalizeAnyPlacesResponse(data, targetPage, pageSize, selectedFeatures);
          const filteredItems = filterPlacesByFeatures(normalized.items, selectedFeatures);
          setNormalizedResult({ ...normalized, items: filteredItems });
          const combined = mergeAndDeduplicatePlaces(filteredItems, aiResolvedPlacesRef.current);
          setPlaces(combined);
          if (normalized.springPage) {
            setPageMetadata(normalized.springPage);
          }
        }
      } else {
        // Standard Search: Supports Live Discovery if enabled and user supplied query/city
        if ((isLiveDiscoveryMode || forceLiveOverride) && (searchQuery.trim() || cityFilter.trim())) {
          const discoveryData = await placeService.discoverPlaces({
            q: searchQuery.trim() || undefined,
            city: cityFilter.trim() || undefined,
            category: selectedCategory !== 'ALL' ? selectedCategory : undefined,
            forceLive: effectiveForceLive,
            limit: 50,
          });
          const normalized = normalizeAnyPlacesResponse(discoveryData, targetPage, pageSize, selectedFeatures);
          setNormalizedResult(normalized);
          const combined = mergeAndDeduplicatePlaces(normalized.items, aiResolvedPlacesRef.current);
          setPlaces(combined);
          if (normalized.springPage) {
            setPageMetadata(normalized.springPage);
          }
        } else {
          const data = await placeService.getPlaces({
            q: searchQuery.trim() || undefined,
            category: selectedCategory !== 'ALL' ? selectedCategory : undefined,
            city: cityFilter.trim() || undefined,
            state: stateFilter.trim() || undefined,
            features: selectedFeatures.length > 0 ? selectedFeatures : undefined,
            page: targetPage,
            size: pageSize,
            sort: 'name,asc',
          });
          const normalized = normalizeAnyPlacesResponse(data, targetPage, pageSize, selectedFeatures);
          setNormalizedResult(normalized);
          const combined = mergeAndDeduplicatePlaces(normalized.items, aiResolvedPlacesRef.current);
          setPlaces(combined);
          if (normalized.springPage) {
            setPageMetadata(normalized.springPage);
          }
        }
      }
    } catch (err: unknown) {
      console.error('Failed to load places from API:', err);
      const msg = err instanceof Error ? err.message : 'Unable to query venues from server.';
      setApiError(msg);
    } finally {
      setIsLoading(false);
    }
  }, [
    isNearbyActive,
    userLocation,
    radiusMeters,
    isLiveDiscoveryMode,
    isForceLive,
    searchQuery,
    selectedCategory,
    cityFilter,
    stateFilter,
    selectedFeatures,
    pageSize,
  ]);

  // Trigger query on search/location/category/mode change (never on client-side page change)
  useEffect(() => {
    setCurrentPage(0);
    loadPlaces(0);
  }, [loadPlaces]);

  // Client-side pagination for DISCOVERY mode; server-side pagination for PAGINATED mode
  const handlePageChange = useCallback(
    (nextPage: number) => {
      const clampedPage = Math.max(0, nextPage);
      setCurrentPage(clampedPage);
      if (normalizedResult?.mode === 'DISCOVERY') {
        const updated = applyDiscoveryFiltersAndPagination(
          normalizedResult,
          selectedFeatures,
          clampedPage,
          pageSize
        );
        setNormalizedResult(updated);
        setPlaces(mergeAndDeduplicatePlaces(updated.items, aiResolvedPlacesRef.current));
        return;
      }
      loadPlaces(clampedPage);
    },
    [normalizedResult, selectedFeatures, pageSize, loadPlaces]
  );

  const handleRefreshLive = useCallback(async () => {
    setIsRefreshingLive(true);
    setCurrentPage(0);
    try {
      if (clickedLocation) {
        const discoveryData = await placeService.discoverPlaces({
          lat: clickedLocation.lat,
          lng: clickedLocation.lng,
          radius: clampRadius(radiusMeters),
          category: selectedCategory !== 'ALL' ? selectedCategory : undefined,
          forceLive: true,
          limit: 50,
        });
        const normalized = normalizeAnyPlacesResponse(discoveryData, 0, pageSize, selectedFeatures);
        setNormalizedResult(normalized);
        setPlaces(mergeAndDeduplicatePlaces(normalized.items, aiResolvedPlacesRef.current));
      } else {
        await loadPlaces(0, true);
      }
    } catch (err: unknown) {
      setApiError(err instanceof Error ? err.message : 'Live refresh failed.');
    } finally {
      setIsRefreshingLive(false);
    }
  }, [clickedLocation, radiusMeters, selectedCategory, pageSize, selectedFeatures, loadPlaces]);

  // Handle User Geolocation explicitly (Privacy compliant: only called on explicit user click)
  const handleUseMyLocation = () => {
    setGeoError(null);
    setGeoSuccessMessage(null);

    if (!('geolocation' in navigator)) {
      setGeoError('Geolocation is not supported by your browser. Please search manually by city or venue name.');
      return;
    }

    setIsLocating(true);

    navigator.geolocation.getCurrentPosition(
      (position) => {
        setIsLocating(false);
        const coords = {
          lat: position.coords.latitude,
          lng: position.coords.longitude,
          accuracy: position.coords.accuracy,
        };
        setUserLocation(coords);
        setIsNearbyActive(true);
        setCurrentPage(0);
        setSelectedPlaceId(null);
        const accuracyText = position.coords.accuracy ? ` (accurate to ±${Math.round(position.coords.accuracy)}m)` : '';
        setGeoSuccessMessage(`Device location detected successfully${accuracyText}. Searching accessible places near you.`);
      },
      (error) => {
        setIsLocating(false);
        switch (error.code) {
          case error.PERMISSION_DENIED:
            setGeoError('Location permission was denied. You can allow location access in your browser settings, or enter a city or venue name below to search manually.');
            break;
          case error.POSITION_UNAVAILABLE:
            setGeoError('Location information is unavailable. Please verify your GPS or device location settings are enabled, or search manually.');
            break;
          case error.TIMEOUT:
            setGeoError('Location request timed out. Please try again or search manually by city.');
            break;
          default:
            setGeoError('Unable to determine your device location. Please search manually.');
        }
      },
      { enableHighAccuracy: true, timeout: 10000, maximumAge: 60000 }
    );
  };

  const handleClearLocation = () => {
    setIsNearbyActive(false);
    setUserLocation(null);
    setGeoError(null);
    setGeoSuccessMessage(null);
    setCurrentPage(0);
  };

  const handleClearSelectedLocation = useCallback(() => {
    setSelectedLocation(null);
    setCityInput('');
    setCityFilter('');
    setStateInput('');
    setStateFilter('');
    setCurrentPage(0);
    const newParams: Record<string, string> = {};
    if (searchQuery.trim()) newParams.q = searchQuery.trim();
    if (selectedCategory !== 'ALL') newParams.category = selectedCategory;
    setSearchParams(newParams);
  }, [searchQuery, selectedCategory, setSearchParams]);

  // Map-Click Discovery Handlers
  const handleMapClick = useCallback((coords: { lat: number; lng: number }) => {
    if (!isValidCoordinate(coords.lat, coords.lng)) return;
    setClickedLocation(coords);
    setSelectedPlaceId(null);
  }, []);

  const handleSearchClickedLocation = useCallback(async (coords: { lat: number; lng: number }, radius: number) => {
    if (!isValidCoordinate(coords.lat, coords.lng)) return;
    if (isSearchThrottled(lastClickSearchTimestampRef.current, 800)) return;
    lastClickSearchTimestampRef.current = Date.now();
    setIsMapClickSearching(true);
    setIsLoading(true);
    setApiError(null);
    try {
      const discoveryData = await placeService.discoverPlaces({
        lat: coords.lat,
        lng: coords.lng,
        radius: clampRadius(radius),
        category: selectedCategory !== 'ALL' ? selectedCategory : undefined,
        forceLive: isForceLive,
        limit: 50,
      });
      const normalized = normalizeAnyPlacesResponse(discoveryData, 0, pageSize, selectedFeatures);
      setNormalizedResult(normalized);
      setCurrentPage(0);
      const combined = mergeAndDeduplicatePlaces(normalized.items, aiResolvedPlacesRef.current);
      setPlaces(combined);
      if (normalized.springPage) setPageMetadata(normalized.springPage);
    } catch (err: unknown) {
      const msg = err instanceof Error ? err.message : 'Discovery failed.';
      setApiError(msg);
    } finally {
      setIsMapClickSearching(false);
      setIsLoading(false);
    }
  }, [selectedCategory, isForceLive, pageSize, selectedFeatures]);

  const handleClearClickedLocation = useCallback(() => {
    setClickedLocation(null);
  }, []);

  const handleClearAiRecommendations = useCallback(() => {
    setAiRecommendations([]);
    aiResolvedPlacesRef.current = [];
    const nextParams = new URLSearchParams(searchParams);
    nextParams.delete('aiRec');
    setSearchParams(nextParams, { replace: true, state: {} });
  }, [searchParams, setSearchParams]);

  const handleResetFilters = () => {
    setSearchInput('');
    setCityInput('');
    setStateInput('');
    setSearchQuery('');
    setSelectedCategory('ALL');
    setCityFilter('');
    setStateFilter('');
    setSelectedFeatures([]);
    setIsNearbyActive(false);
    setUserLocation(null);
    setRadiusMeters(5000);
    setIsLiveDiscoveryMode(true);
    setIsForceLive(false);
    setGeoError(null);
    setGeoSuccessMessage(null);
    setSelectedPlaceId(null);
    setSelectedLocation(null);
    setAiRecommendations([]);
    aiResolvedPlacesRef.current = [];
    setClickedLocation(null);
    setIsMapClickSearching(false);
    setCurrentPage(0);
    setSearchParams({}, { replace: true, state: {} });
  };

  const handleSearchSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    setCurrentPage(0);
    const trimmedQuery = searchInput.trim();
    const trimmedCity = cityInput.trim();
    const trimmedState = stateInput.trim();
    setSearchQuery(trimmedQuery);
    setCityFilter(trimmedCity);
    setStateFilter(trimmedState);

    if (trimmedCity || trimmedState) {
      setSelectedLocation((prev) => {
        if (prev && prev.city === trimmedCity) {
          return { ...prev, state: trimmedState || prev.state };
        }
        return {
          city: trimmedCity || null,
          state: trimmedState || null,
          lat: null,
          lng: null,
        };
      });
    } else {
      setSelectedLocation(null);
    }

    const newParams: Record<string, string> = {};
    if (trimmedQuery) newParams.q = trimmedQuery;
    if (selectedCategory !== 'ALL') newParams.category = selectedCategory;
    if (trimmedCity) newParams.city = trimmedCity;
    if (trimmedState) newParams.state = trimmedState;
    setSearchParams(newParams);
  };

  // Viewport Search when user pans/zooms map
  const handleSearchArea = async (bounds: { north: number; south: number; east: number; west: number }) => {
    setIsLoading(true);
    setApiError(null);
    try {
      if (isLiveDiscoveryMode) {
        const { lat, lng, radiusMeters: computedRadius } = computeBoundingBoxCenterAndRadius(bounds);
        const discoveryData = await placeService.discoverPlaces({
          lat,
          lng,
          radius: computedRadius,
          category: selectedCategory !== 'ALL' ? selectedCategory : undefined,
          forceLive: isForceLive,
          limit: 50,
        });
        const normalized = normalizeAnyPlacesResponse(discoveryData, 0, pageSize, selectedFeatures);
        setNormalizedResult(normalized);
        setCurrentPage(0);
        const combined = mergeAndDeduplicatePlaces(normalized.items, aiResolvedPlacesRef.current);
        setPlaces(combined);
        if (normalized.springPage) {
          setPageMetadata(normalized.springPage);
        }
      } else {
        const data = await placeService.getPlacesInViewport({
          north: bounds.north,
          south: bounds.south,
          east: bounds.east,
          west: bounds.west,
          category: selectedCategory !== 'ALL' ? selectedCategory : undefined,
          size: 50,
        });
        const normalized = normalizeAnyPlacesResponse(data, 0, 50, selectedFeatures);
        const filteredItems = filterPlacesByFeatures(normalized.items, selectedFeatures);
        setNormalizedResult({ ...normalized, items: filteredItems });
        setCurrentPage(0);
        const combined = mergeAndDeduplicatePlaces(filteredItems, aiResolvedPlacesRef.current);
        setPlaces(combined);
        if (normalized.springPage) {
          setPageMetadata(normalized.springPage);
        }
      }
    } catch (err: unknown) {
      console.error('Viewport search error:', err);
      setApiError(err instanceof Error ? err.message : 'Failed to search map area.');
    } finally {
      setIsLoading(false);
    }
  };

  const getCategoryIcon = (category: string) => {
    const upper = (category || '').toUpperCase().trim();
    switch (upper) {
      // Healthcare
      case 'HOSPITAL':
      case 'CLINIC':
      case 'DOCTORS':
      case 'MEDICAL_CENTRE':
      case 'DIAGNOSTIC_CENTRE':
        return <Building2 className="w-4 h-4 text-rose-600" />;
      case 'PHARMACY':
        return <Pill className="w-4 h-4 text-emerald-600" />;

      // Education
      case 'COLLEGE':
      case 'UNIVERSITY':
      case 'SCHOOL':
      case 'EDUCATIONAL_INSTITUTION':
        return <GraduationCap className="w-4 h-4 text-indigo-600" />;
      case 'LIBRARY':
        return <BookOpen className="w-4 h-4 text-blue-600" />;

      // Transit
      case 'RAILWAY_STATION':
      case 'METRO_STATION':
        return <Train className="w-4 h-4 text-emerald-600" />;
      case 'BUS_STATION':
        return <Bus className="w-4 h-4 text-emerald-600" />;
      case 'AIRPORT':
        return <Plane className="w-4 h-4 text-sky-600" />;
      case 'TRANSIT_STATION': // Deprecated / Historical
      case 'PUBLIC_TRANSPORT_TERMINAL':
        return <Train className="w-4 h-4 text-emerald-700" />;

      // Food & Hospitality
      case 'RESTAURANT':
        return <Utensils className="w-4 h-4 text-amber-600" />;
      case 'CAFE':
        return <Coffee className="w-4 h-4 text-orange-600" />;
      case 'HOTEL':
        return <HotelIcon className="w-4 h-4 text-amber-700" />;

      // Shopping
      case 'SHOPPING_MALL':
        return <Store className="w-4 h-4 text-cyan-600" />;
      case 'SUPERMARKET':
      case 'MARKET':
        return <Store className="w-4 h-4 text-teal-600" />;
      case 'RETAIL': // Deprecated / Historical
        return <Store className="w-4 h-4 text-cyan-700" />;

      // Civic & Amenities
      case 'PUBLIC_TOILET':
        return <Bath className="w-4 h-4 text-teal-600" />;
      case 'PARK':
        return <Trees className="w-4 h-4 text-green-600" />;
      case 'PUBLIC_OFFICE':
      case 'COMMUNITY_CENTRE':
      case 'PUBLIC_BUILDING':
        return <Building className="w-4 h-4 text-slate-700" />;
      case 'PARKING':
        return <Car className="w-4 h-4 text-blue-600" />;

      // Culture & Tourism
      case 'MUSEUM':
        return <Landmark className="w-4 h-4 text-amber-800" />;
      case 'ATTRACTION':
        return <Sparkles className="w-4 h-4 text-pink-600" />;
      case 'THEATER': // Deprecated / Historical
        return <Film className="w-4 h-4 text-purple-600" />;

      // Banking
      case 'BANK':
        return <Building className="w-4 h-4 text-emerald-700" />;
      case 'ATM':
        return <CreditCard className="w-4 h-4 text-blue-700" />;

      default:
        return <Landmark className="w-4 h-4 text-slate-600" />;
    }
  };

  const formatDistance = (meters?: number | null) => {
    if (meters === undefined || meters === null) return null;
    if (meters < 1000) {
      return `${Math.round(meters)} m away`;
    }
    return `${(meters / 1000).toFixed(1)} km away`;
  };

  const selectedPlace = useMemo(
    () => places.find((p) => p.id === selectedPlaceId) || null,
    [places, selectedPlaceId]
  );

  const isDiscoveryMode = normalizedResult?.mode === 'DISCOVERY';
  const effectiveTotalPages = isDiscoveryMode ? normalizedResult.totalPages : pageMetadata.totalPages;
  const effectiveCurrentPage = isDiscoveryMode ? normalizedResult.currentPage : currentPage;
  const effectiveTotalElements = isDiscoveryMode ? normalizedResult.totalItems : pageMetadata.totalElements;
  const canGoPrevious = isDiscoveryMode ? normalizedResult.hasPreviousPage : currentPage > 0;
  const canGoNext = isDiscoveryMode ? normalizedResult.hasNextPage : currentPage < pageMetadata.totalPages - 1;

  return (
    <PageLayout className="max-w-7xl mx-auto px-4 sm:px-6 lg:px-8 py-8">
      {/* --------------------------------------------------------------------- */}
      {/* Page Header                                                           */}
      {/* --------------------------------------------------------------------- */}
      <div className="mb-6">
        <h1 className="text-3xl font-extrabold tracking-tight text-[#102A43] sm:text-4xl">
          Discover Accessible Venues
        </h1>
        <p className="mt-2 text-sm text-[#486581] max-w-2xl">
          Search physical places, explore them geographically on the interactive map, and inspect independently verified four-state accessibility audits.
        </p>
      </div>

      {/* --------------------------------------------------------------------- */}
      {/* AI Assistant Natural Language Search Banner                           */}
      {/* --------------------------------------------------------------------- */}
      <div className="bg-gradient-to-r from-[#E8F5F1] to-teal-50/80 rounded-2xl border border-[#0F766E]/20 p-4 mb-6 flex flex-col sm:flex-row items-start sm:items-center justify-between gap-3 shadow-2xs">
        <div className="flex items-center gap-3">
          <div className="w-10 h-10 rounded-xl bg-[#0F766E] text-white flex items-center justify-center shrink-0 shadow-sm">
            <Sparkles className="w-5 h-5" />
          </div>
          <div>
            <h2 className="text-sm font-bold text-[#102A43] flex items-center gap-1.5">
              <span>Natural Language Search with AccessMap AI</span>
              <span className="text-[10px] font-bold px-2 py-0.5 rounded-full bg-[#0F766E] text-white">
                New
              </span>
            </h2>
            <p className="text-xs text-[#486581] mt-0.5">
              Ask in plain sentences: &quot;Find hospitals in Patna with wheelchair access&quot; or &quot;Nearby places with elevators&quot;.
            </p>
          </div>
        </div>

        <Link
          to="/assistant"
          className="inline-flex items-center gap-1.5 px-4 py-2 rounded-xl text-xs font-bold text-white bg-[#0F766E] hover:bg-[#115E59] transition-all shadow-xs shrink-0 self-stretch sm:self-auto justify-center"
        >
          <Sparkles className="w-3.5 h-3.5" />
          <span>Ask AI Assistant</span>
          <ArrowRight className="w-3.5 h-3.5" />
        </Link>
      </div>

      {/* --------------------------------------------------------------------- */}
      {/* Quick Category Filter Bar                                             */}
      {/* --------------------------------------------------------------------- */}
      <div className="flex items-center gap-2 overflow-x-auto pb-2 mb-4 scrollbar-none" role="tablist" aria-label="Category Filters">
        {isCategoriesLoading && backendCategories.length === 0 ? (
          <div className="flex items-center gap-2 px-3 py-2 rounded-xl bg-slate-50 border border-slate-200 text-xs text-slate-500 whitespace-nowrap">
            <Loader2 className="w-3.5 h-3.5 animate-spin text-[#0F766E]" />
            <span>Loading categories...</span>
          </div>
        ) : (
          categories.map((c) => {
            const isSelected = selectedCategory === c.value;
            return (
              <button
                key={c.value}
                type="button"
                role="tab"
                aria-selected={isSelected}
                onClick={() => {
                  setSelectedCategory(c.value);
                  setCurrentPage(0);
                  const newParams: Record<string, string> = {};
                  if (searchInput.trim()) newParams.q = searchInput.trim();
                  if (c.value !== 'ALL') newParams.category = c.value;
                  if (cityInput.trim()) newParams.city = cityInput.trim();
                  if (stateInput.trim()) newParams.state = stateInput.trim();
                  setSearchParams(newParams);
                }}
                className={`inline-flex items-center gap-1.5 px-3.5 py-2 rounded-xl text-xs font-bold whitespace-nowrap transition-all cursor-pointer ${
                  isSelected
                    ? 'bg-[#102A43] text-white shadow-xs'
                    : 'bg-white text-[#486581] border border-[#D9E2EC] hover:bg-slate-50 hover:text-[#102A43]'
                }`}
              >
                {getCategoryIcon(c.value)}
                <span>{c.label}</span>
              </button>
            );
          })
        )}

        {categoriesError && (
          <div className="inline-flex items-center gap-2 px-3 py-1.5 rounded-xl bg-amber-50 border border-amber-200 text-amber-900 text-xs whitespace-nowrap shrink-0">
            <span>Categories offline</span>
            <button
              type="button"
              onClick={() => loadCategories()}
              className="font-bold underline hover:text-amber-950 cursor-pointer"
            >
              Retry
            </button>
          </div>
        )}
      </div>

      {/* --------------------------------------------------------------------- */}
      {/* Search & Discovery Controls Bar                                       */}
      {/* --------------------------------------------------------------------- */}
      <div className="bg-white rounded-3xl border border-[#D9E2EC] p-5 shadow-xs mb-8">
        {/* Real-Time Device Location Detection Bar (Prominent Mobile-First Action) */}
        <div className="flex flex-col sm:flex-row items-stretch sm:items-center justify-between gap-3 pb-4 mb-4 border-b border-slate-100">
          <div className="flex items-center gap-3">
            <div className={`w-9 h-9 rounded-xl flex items-center justify-center shrink-0 transition-colors ${
              isNearbyActive
                ? 'bg-emerald-100 text-emerald-700'
                : 'bg-[#E8F5F1] text-[#0F766E]'
            }`}>
              {isLocating ? (
                <Loader2 className="w-4 h-4 animate-spin text-[#0F766E]" />
              ) : (
                <Navigation className={`w-4 h-4 ${isNearbyActive ? 'fill-emerald-700' : ''}`} />
              )}
            </div>
            <div>
              <h3 className="text-xs font-bold text-[#102A43] flex items-center gap-1.5 flex-wrap">
                <span>{isNearbyActive ? 'Nearby Places Around Your Device' : 'Discover Places Near You'}</span>
                {isNearbyActive && (
                  <span className="inline-flex items-center gap-1 text-[10px] font-bold px-2 py-0.5 rounded-full bg-emerald-100 text-emerald-800">
                    <span className="w-1.5 h-1.5 rounded-full bg-emerald-500 animate-pulse"></span>
                    GPS Active
                  </span>
                )}
                {isLiveDiscoveryMode && (
                  <span className="inline-flex items-center gap-1 text-[10px] font-bold px-2 py-0.5 rounded-full bg-teal-100 text-teal-800 border border-teal-200">
                    <Sparkles className="w-2.5 h-2.5 text-teal-600" />
                    OSM Live Discovery
                  </span>
                )}
              </h3>
              <p className="text-[11px] text-[#486581]">
                {isNearbyActive && userLocation
                  ? `Showing venues within ${(radiusMeters / 1000).toFixed(0)} km of detected coordinates${userLocation.accuracy ? ` (±${Math.round(userLocation.accuracy)}m accuracy)` : ''}${isLiveDiscoveryMode ? ' • Live OpenStreetMap enabled' : ''}`
                  : 'Detect phone GPS or browser geolocation with 1 tap to explore nearby venues'}
              </p>
            </div>
          </div>

          <div className="flex flex-wrap items-center gap-2">
            {/* Live Discovery Engine Toggle */}
            <button
              type="button"
              onClick={() => {
                setIsLiveDiscoveryMode((prev) => !prev);
                setCurrentPage(0);
              }}
              className={`inline-flex items-center gap-1.5 px-3 py-2 rounded-xl text-xs font-bold transition-all cursor-pointer border ${
                isLiveDiscoveryMode
                  ? 'bg-teal-50 text-teal-800 border-teal-300 shadow-2xs'
                  : 'bg-white text-slate-600 border-slate-200 hover:bg-slate-50'
              }`}
              title="Toggle live OpenStreetMap venue discovery"
            >
              <Sparkles className={`w-3.5 h-3.5 ${isLiveDiscoveryMode ? 'text-teal-600 animate-pulse' : 'text-slate-400'}`} />
              <span>Live OSM {isLiveDiscoveryMode ? 'ON' : 'OFF'}</span>
            </button>

            {isNearbyActive && (
              <div className="inline-flex items-center gap-1 bg-slate-50 p-1 rounded-xl border border-slate-200">
                <span className="text-[10px] font-bold text-slate-500 px-1.5 uppercase">Radius:</span>
                {[1000, 2000, 5000, 10000, 20000].map((r) => (
                  <button
                    key={r}
                    type="button"
                    onClick={() => {
                      setRadiusMeters(r);
                      setCurrentPage(0);
                    }}
                    className={`px-2 py-1 rounded-lg text-[10px] font-bold transition-all cursor-pointer ${
                      radiusMeters === r
                        ? 'bg-[#0F766E] text-white shadow-2xs'
                        : 'text-slate-600 hover:bg-slate-200'
                    }`}
                  >
                    {r >= 1000 ? `${r / 1000}km` : `${r}m`}
                  </button>
                ))}
              </div>
            )}

            <button
              type="button"
              onClick={handleUseMyLocation}
              disabled={isLocating}
              className={`flex-1 sm:flex-none inline-flex items-center justify-center gap-2 px-4 py-2.5 rounded-xl text-xs font-bold transition-all shadow-xs cursor-pointer ${
                isNearbyActive
                  ? 'bg-[#102A43] hover:bg-[#1a3d61] text-white'
                  : 'bg-[#0F766E] hover:bg-[#115E59] text-white'
              }`}
            >
              {isLocating ? (
                <>
                  <Loader2 className="w-3.5 h-3.5 animate-spin text-white" />
                  <span>Detecting Location...</span>
                </>
              ) : isNearbyActive ? (
                <>
                  <RotateCcw className="w-3.5 h-3.5 text-white" />
                  <span>Update My Location</span>
                </>
              ) : (
                <>
                  <Navigation className="w-3.5 h-3.5 fill-white" />
                  <span>Use My Current Location</span>
                </>
              )}
            </button>

            {isNearbyActive && (
              <button
                type="button"
                onClick={handleClearLocation}
                className="px-3 py-2.5 rounded-xl border border-[#D9E2EC] bg-white text-xs font-semibold text-rose-600 hover:bg-rose-50 transition-colors cursor-pointer"
                title="Clear device location and switch back to manual search"
              >
                Clear
              </button>
            )}
          </div>
        </div>

        <form onSubmit={handleSearchSubmit} className="space-y-4">
          <div className="grid grid-cols-1 md:grid-cols-12 gap-3 items-center">
            {/* 1. Name / Keyword Search */}
            <div className="md:col-span-4 relative">
              <Search className="w-4 h-4 text-slate-400 absolute left-3.5 top-1/2 -translate-y-1/2" />
              <input
                type="text"
                placeholder="Search venue name, address or landmark..."
                value={searchInput}
                onChange={(e) => setSearchInput(e.target.value)}
                className="w-full pl-10 pr-4 py-2.5 text-xs rounded-xl border border-[#D9E2EC] focus:outline-hidden focus:ring-2 focus:ring-[#0F766E] focus:border-[#0F766E] bg-white transition-shadow text-[#172B3A] placeholder-[#627D98]"
              />
            </div>

            {/* 2. City Filter — Indian Location Autocomplete */}
            <div className="md:col-span-2">
              <IndianLocationSelector
                value={cityInput}
                onChange={(val) => {
                  setCityInput(val);
                }}
                onSelectLocation={(suggestion: LocationSuggestion) => {
                  const cityVal = suggestion.city || (suggestion.type === 'CITY' ? suggestion.name : '') || suggestion.displayName || '';
                  setCityInput(cityVal);
                  setCityFilter(cityVal);
                  if (suggestion.state) {
                    setStateInput(suggestion.state);
                    setStateFilter(suggestion.state);
                  }
                  setSelectedLocation({
                    city: suggestion.city || suggestion.name || null,
                    district: suggestion.district || null,
                    state: suggestion.state || null,
                    lat: suggestion.latitude ?? null,
                    lng: suggestion.longitude ?? null,
                  });
                  setCurrentPage(0);
                  const newParams: Record<string, string> = {};
                  if (searchInput.trim()) newParams.q = searchInput.trim();
                  if (selectedCategory !== 'ALL') newParams.category = selectedCategory;
                  if (cityVal) newParams.city = cityVal;
                  if (suggestion.state) newParams.state = suggestion.state;
                  setSearchParams(newParams);
                }}
                placeholder="City (e.g. Mumbai, Patna)…"
                aria-label="Filter by city"
              />
            </div>

            {/* 3. State Filter — Indian Location Autocomplete */}
            <div className="md:col-span-2">
              <IndianLocationSelector
                value={stateInput}
                onChange={(val) => {
                  setStateInput(val);
                }}
                onSelectLocation={(suggestion: LocationSuggestion) => {
                  const stateVal = suggestion.state || suggestion.name || '';
                  setStateInput(stateVal);
                  setStateFilter(stateVal);
                  // State selection resets city/district context and uses only the
                  // state's own coordinates. Never fall back to a previous city's
                  // lat/lng — if the state has no coordinates, leave them null.
                  setSelectedLocation({
                    city: null,
                    district: null,
                    state: stateVal,
                    lat: suggestion.latitude ?? null,
                    lng: suggestion.longitude ?? null,
                  });
                  setCurrentPage(0);
                  const newParams: Record<string, string> = {};
                  if (searchInput.trim()) newParams.q = searchInput.trim();
                  if (selectedCategory !== 'ALL') newParams.category = selectedCategory;
                  if (cityInput.trim()) newParams.city = cityInput.trim();
                  if (stateVal) newParams.state = stateVal;
                  setSearchParams(newParams);
                }}
                placeholder="State (e.g. Maharashtra)…"
                aria-label="Filter by state"
              />
            </div>

            {/* 4. Category Dropdown */}
            <div className="md:col-span-2">
              <select
                value={selectedCategory}
                onChange={(e) => {
                  const val = e.target.value;
                  setSelectedCategory(val);
                  setCurrentPage(0);
                  const newParams: Record<string, string> = {};
                  if (searchInput.trim()) newParams.q = searchInput.trim();
                  if (val !== 'ALL') newParams.category = val;
                  if (cityInput.trim()) newParams.city = cityInput.trim();
                  if (stateInput.trim()) newParams.state = stateInput.trim();
                  setSearchParams(newParams);
                }}
                className="w-full py-2.5 px-3 text-xs rounded-xl border border-[#D9E2EC] bg-white focus:outline-hidden focus:ring-2 focus:ring-[#0F766E] cursor-pointer text-[#172B3A]"
              >
                {categories.map((c) => (
                  <option key={c.value} value={c.value}>
                    {c.label}
                  </option>
                ))}
              </select>
            </div>

            {/* 5. Action Buttons */}
            <div className="md:col-span-2 flex items-center gap-2">
              <button
                type="submit"
                className="flex-1 py-2.5 px-3.5 bg-[#0F766E] hover:bg-[#115E59] text-white rounded-xl text-xs font-bold shadow-xs transition-colors cursor-pointer text-center"
              >
                Search
              </button>
              <button
                type="button"
                onClick={handleUseMyLocation}
                disabled={isLocating}
                title="Use current GPS location"
                className={`p-2.5 rounded-xl border text-xs font-semibold flex items-center justify-center transition-all cursor-pointer ${
                  isNearbyActive
                    ? 'bg-[#0F766E] text-white border-[#0F766E] shadow-xs'
                    : 'bg-white hover:bg-slate-50 text-slate-700 border-[#D9E2EC]'
                }`}
              >
                {isLocating ? (
                  <Loader2 className="w-4 h-4 animate-spin text-[#0F766E]" />
                ) : (
                  <Navigation className="w-4 h-4" />
                )}
              </button>
            </div>
          </div>

          {/* Accessibility Feature Filter Pills */}
          <div className="flex flex-wrap items-center gap-1.5 pt-3 border-t border-slate-100 text-xs">
            <span className="text-[11px] font-bold text-[#486581] uppercase tracking-wider mr-1">
              Required Accessibility:
            </span>
            {[
              { code: 'WHEELCHAIR_ACCESSIBLE_ENTRANCE', label: 'Wheelchair Ingress' },
              { code: 'STEP_FREE_ENTRANCE', label: 'Step-Free Entrance' },
              { code: 'ENTRANCE_RAMP', label: 'Accessible Ramp' },
              { code: 'ELEVATOR_AVAILABILITY', label: 'Working Elevator' },
              { code: 'ACCESSIBLE_RESTROOM', label: 'Accessible Restroom' },
              { code: 'ACCESSIBLE_PARKING', label: 'Reserved Parking' },
              { code: 'PUBLIC_TRANSPORT_ACCESSIBILITY', label: 'Transit Access' },
            ].map((f) => {
              const active = selectedFeatures.includes(f.code);
              return (
                <button
                  key={f.code}
                  type="button"
                  onClick={() => {
                    setSelectedFeatures((prev) =>
                      active ? prev.filter((c) => c !== f.code) : [...prev, f.code]
                    );
                    setCurrentPage(0);
                  }}
                  className={`px-3 py-1 rounded-lg border text-xs font-semibold transition-all cursor-pointer ${
                    active
                      ? 'bg-[#10B981] text-white border-[#10B981] shadow-2xs'
                      : 'bg-[#F7F9FC] text-[#486581] border-[#D9E2EC] hover:bg-white hover:text-[#102A43]'
                  }`}
                >
                  {f.label}
                </button>
              );
            })}
          </div>

          {/* Active Proximity & Filter Reset */}
          <div className="flex flex-wrap items-center justify-between gap-3 pt-3 border-t border-slate-100 text-xs">
            <div className="flex flex-wrap items-center gap-2">
              {aiRecommendations.length > 0 && (
                <div className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-xl bg-purple-50 border border-purple-200 text-purple-900 font-medium animate-in fade-in duration-150">
                  <Sparkles className="w-3.5 h-3.5 text-purple-600" />
                  <span className="font-semibold text-xs text-purple-900">
                    AI Recommended ({aiRecommendations.length})
                  </span>
                  <button
                    type="button"
                    onClick={handleClearAiRecommendations}
                    className="ml-1 text-purple-600 hover:text-purple-800 p-0.5 rounded cursor-pointer"
                    title="Clear AI recommendation highlighting"
                  >
                    <X className="w-3.5 h-3.5" />
                  </button>
                </div>
              )}

              {isNearbyActive && userLocation && (
                <div className="inline-flex items-center gap-2 px-3 py-1.5 rounded-xl bg-[#E8F5F1] border border-[#0F766E]/30 text-[#0F766E] font-medium">
                  <Navigation className="w-3.5 h-3.5 text-[#0F766E]" />
                  <span>Proximity Search:</span>
                  <select
                    value={radiusMeters}
                    onChange={(e) => {
                      setRadiusMeters(Number(e.target.value));
                      setCurrentPage(0);
                    }}
                    className="bg-transparent font-bold border-b border-[#0F766E] text-[#0F766E] focus:outline-hidden cursor-pointer"
                  >
                    <option value={1000}>Within 1 km</option>
                    <option value={2000}>Within 2 km</option>
                    <option value={5000}>Within 5 km</option>
                    <option value={10000}>Within 10 km</option>
                    <option value={25000}>Within 25 km</option>
                    <option value={50000}>Within 50 km</option>
                  </select>
                  {userLocation.accuracy && (
                    <span className="text-[11px] text-teal-800 bg-white/70 px-2 py-0.5 rounded-md border border-teal-200 font-mono">
                      ±{Math.round(userLocation.accuracy)}m accuracy
                    </span>
                  )}
                  <button
                    type="button"
                    onClick={handleClearLocation}
                    className="ml-1 text-[#0F766E] hover:text-[#115E59] p-0.5 rounded cursor-pointer"
                    title="Clear location filter"
                  >
                    <X className="w-3.5 h-3.5" />
                  </button>
                </div>
              )}

              {(searchQuery || selectedCategory !== 'ALL' || cityFilter || isNearbyActive || selectedFeatures.length > 0 || aiRecommendations.length > 0) && (
                <button
                  type="button"
                  onClick={handleResetFilters}
                  className="inline-flex items-center gap-1.5 px-3 py-1 rounded-xl text-rose-600 hover:text-rose-700 hover:bg-rose-50 text-xs font-semibold transition-colors cursor-pointer"
                >
                  <RotateCcw className="w-3 h-3" />
                  <span>Reset All Filters</span>
                </button>
              )}
            </div>

            {/* View Mode Toggle */}
            <div className="flex items-center gap-1.5 bg-[#F7F9FC] p-1 rounded-xl border border-[#D9E2EC]">
              <button
                type="button"
                onClick={() => setShowMapView(true)}
                className={`px-3 py-1.5 text-xs font-bold rounded-lg flex items-center gap-1.5 transition-colors cursor-pointer ${
                  showMapView
                    ? 'bg-white text-[#102A43] shadow-xs'
                    : 'text-[#486581] hover:text-[#102A43]'
                }`}
              >
                <MapIcon className="w-3.5 h-3.5 text-[#0F766E]" />
                <span>Split Map</span>
              </button>
              <button
                type="button"
                onClick={() => setShowMapView(false)}
                className={`px-3 py-1.5 text-xs font-bold rounded-lg flex items-center gap-1.5 transition-colors cursor-pointer ${
                  !showMapView
                    ? 'bg-white text-[#102A43] shadow-xs'
                    : 'text-[#486581] hover:text-[#102A43]'
                }`}
              >
                <List className="w-3.5 h-3.5 text-[#0F766E]" />
                <span>List Only</span>
              </button>
            </div>
          </div>
        </form>

        {/* Real-time Location Success Banner */}
        {geoSuccessMessage && isNearbyActive && userLocation && (
          <div className="mt-4 p-3.5 rounded-2xl bg-emerald-50 border border-emerald-200 text-emerald-950 text-xs flex items-center justify-between gap-3 shadow-2xs animate-in fade-in slide-in-from-top-1 duration-200">
            <div className="flex items-center gap-2.5">
              <div className="w-6 h-6 rounded-full bg-emerald-600 text-white flex items-center justify-center shrink-0">
                <CheckCircle2 className="w-3.5 h-3.5 text-white" />
              </div>
              <div>
                <span className="font-bold text-emerald-900">{geoSuccessMessage}</span>
                <span className="text-emerald-800 ml-1.5">
                  Found {pageMetadata.totalElements} accessible {pageMetadata.totalElements === 1 ? 'venue' : 'venues'} within {(radiusMeters / 1000).toFixed(0)} km.
                </span>
              </div>
            </div>
            <button
              type="button"
              onClick={() => setGeoSuccessMessage(null)}
              className="text-emerald-700 hover:text-emerald-900 cursor-pointer p-1"
              title="Dismiss message"
            >
              <X className="w-4 h-4" />
            </button>
          </div>
        )}

        {/* Geolocation Notice Banner */}
        {geoError && (
          <div className="mt-4 p-3.5 rounded-2xl bg-amber-50 border border-amber-200 text-amber-950 text-xs flex items-center justify-between gap-3 shadow-2xs animate-in fade-in slide-in-from-top-1 duration-200">
            <div className="flex items-center gap-2.5">
              <AlertCircle className="w-5 h-5 text-amber-600 shrink-0" />
              <div>
                <div className="font-bold text-amber-900">Location Access Notice</div>
                <div className="text-amber-800 mt-0.5">{geoError}</div>
              </div>
            </div>
            <button
              type="button"
              onClick={() => setGeoError(null)}
              className="text-amber-700 hover:text-amber-900 cursor-pointer p-1"
              title="Dismiss message"
            >
              <X className="w-4 h-4" />
            </button>
          </div>
        )}
      </div>

      {/* --------------------------------------------------------------------- */}
      {/* Main Content: Split Map & Listing View                                */}
      {/* --------------------------------------------------------------------- */}
      <div className={`grid gap-6 ${showMapView ? 'grid-cols-1 lg:grid-cols-12' : 'grid-cols-1'}`}>
        
        {/* Left Side: Places Listing */}
        <div className={`${showMapView ? 'lg:col-span-7' : 'w-full'} space-y-4`}>
          {/* If in List-Only mode and a venue is selected, show details at top of list */}
          {!showMapView && selectedPlace && (
            <div ref={detailsRef} className="bg-white rounded-3xl border border-teal-300 p-6 shadow-md space-y-4 mb-6">
              <div className="flex items-start justify-between gap-3">
                <div className="flex items-center gap-2.5">
                  <div className="p-2.5 rounded-xl bg-teal-50 text-teal-700 shrink-0">
                    {getCategoryIcon(selectedPlace.category)}
                  </div>
                  <div>
                    <h3 className="font-bold text-base text-slate-900 leading-snug">
                      {selectedPlace.name}
                    </h3>
                    <span className={`text-[10px] font-mono px-2 py-0.5 rounded-md font-bold border ${
                      isDeprecatedCategory(selectedPlace.category)
                        ? 'bg-amber-50 text-amber-800 border-amber-200'
                        : 'bg-teal-50 text-teal-700 border-teal-200'
                    }`}>
                      {getCategoryLabel(selectedPlace.category)}
                    </span>
                  </div>
                </div>
                <button
                  type="button"
                  onClick={() => setSelectedPlaceId(null)}
                  className="text-slate-400 hover:text-slate-600 p-1.5 rounded-xl hover:bg-slate-100 cursor-pointer"
                  aria-label="Close details"
                >
                  <X className="w-5 h-5" />
                </button>
              </div>

              {selectedPlace.description && (
                <p className="text-xs text-slate-600 leading-relaxed">
                  {selectedPlace.description}
                </p>
              )}

              <div className="space-y-1.5 text-xs text-slate-600 pt-2 border-t border-slate-100">
                <div className="flex items-center gap-2">
                  <MapPin className="w-3.5 h-3.5 text-teal-600 shrink-0" />
                  <span>
                    {selectedPlace.address}, {selectedPlace.city} {selectedPlace.postalCode}
                  </span>
                </div>

                {selectedPlace.distanceMeters !== undefined && selectedPlace.distanceMeters !== null && (
                  <div className="flex items-center gap-2 text-blue-700 font-semibold">
                    <Navigation className="w-3.5 h-3.5 text-blue-600 shrink-0" />
                    <span>Distance: {formatDistance(selectedPlace.distanceMeters)}</span>
                  </div>
                )}

                {selectedPlace.phone && (
                  <div className="flex items-center gap-2">
                    <Phone className="w-3.5 h-3.5 text-teal-600 shrink-0" />
                    <span>{selectedPlace.phone}</span>
                  </div>
                )}

                {selectedPlace.website && (
                  <div className="flex items-center gap-2">
                    <Globe className="w-3.5 h-3.5 text-teal-600 shrink-0" />
                    <a
                      href={selectedPlace.website}
                      target="_blank"
                      rel="noopener noreferrer"
                      className="text-teal-700 hover:underline flex items-center gap-1"
                    >
                      <span>Visit Website</span>
                      <ExternalLink className="w-3 h-3" />
                    </a>
                  </div>
                )}
              </div>

              <div className="pt-4 border-t border-slate-100">
                <AccessibilityProfileSection placeId={selectedPlace.id} placeName={selectedPlace.name} />
              </div>
            </div>
          )}

          {/* Discovery Status & Provenance Banner */}
          {!isLoading && !apiError && isDiscoveryMode && normalizedResult?.discoveryMeta && (
            <div
              className={`p-4 rounded-2xl border text-xs flex items-center justify-between gap-3 shadow-2xs ${
                normalizedResult.discoveryMeta.status === 'LIVE_RESULTS'
                  ? 'bg-emerald-50/80 border-emerald-200 text-emerald-950'
                  : normalizedResult.discoveryMeta.status === 'LOCAL_FALLBACK'
                  ? 'bg-blue-50/80 border-blue-200 text-blue-950'
                  : normalizedResult.discoveryMeta.status === 'PROVIDER_UNAVAILABLE'
                  ? 'bg-amber-50/80 border-amber-200 text-amber-950'
                  : 'bg-slate-50 border-slate-200 text-slate-800'
              }`}
            >
              <div className="flex items-center gap-2.5">
                <Sparkles className="w-4 h-4 text-emerald-600 shrink-0" />
                <div>
                  <div className="flex items-center gap-2">
                    <span className="font-bold text-sm">
                      {normalizedResult.discoveryMeta.status === 'LIVE_RESULTS' && 'Live OpenStreetMap Discovery'}
                      {normalizedResult.discoveryMeta.status === 'LOCAL_FALLBACK' && 'Local Database Fallback'}
                      {normalizedResult.discoveryMeta.status === 'PROVIDER_UNAVAILABLE' && 'OpenStreetMap Provider Notice'}
                      {normalizedResult.discoveryMeta.status === 'NO_RESULTS' && 'Discovery Search'}
                    </span>
                    <span className="text-[10px] font-mono font-bold px-2 py-0.5 rounded-full bg-white/90 border border-slate-200">
                      {normalizedResult.discoveryMeta.status}
                    </span>
                  </div>
                  <p className="text-[11px] opacity-80 mt-0.5">
                    {normalizedResult.discoveryMeta.statusMessage || (
                      normalizedResult.discoveryMeta.status === 'LIVE_RESULTS'
                        ? `Discovered ${normalizedResult.discoveryMeta.liveCount} live venues from OpenStreetMap.`
                        : normalizedResult.discoveryMeta.status === 'LOCAL_FALLBACK'
                        ? `Showing ${normalizedResult.discoveryMeta.fallbackCount} cached local venues.`
                        : 'Discovery completed.'
                    )}
                  </p>
                </div>
              </div>
              <button
                type="button"
                onClick={handleRefreshLive}
                disabled={isRefreshingLive || isLoading}
                className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-xl bg-white/90 hover:bg-white text-[#102A43] border border-slate-200 text-xs font-bold shadow-2xs transition-colors cursor-pointer disabled:opacity-50 shrink-0"
                title="Bypass local cache and refresh live results from OpenStreetMap"
              >
                <RefreshCw className={`w-3.5 h-3.5 text-[#0F766E] ${isRefreshingLive ? 'animate-spin' : ''}`} />
                <span>{isRefreshingLive ? 'Refreshing...' : 'Refresh Live'}</span>
              </button>
            </div>
          )}

          {/* Status Header */}
          <div className="flex flex-col sm:flex-row items-start sm:items-center justify-between gap-1 text-xs text-slate-500 px-1">
            <span>
              Showing <strong>{places.length}</strong> of <strong>{effectiveTotalElements}</strong> venues
              {isDiscoveryMode && (
                <span className="ml-2 font-mono text-[10px] px-2 py-0.5 rounded-md bg-emerald-50 text-emerald-800 border border-emerald-200 font-bold">
                  Discovery Mode
                </span>
              )}
            </span>
            <span>
              Locations indexed with PostGIS coordinates (©{' '}
              <a
                href="https://www.openstreetmap.org/copyright"
                target="_blank"
                rel="noopener noreferrer"
                className="underline hover:text-teal-700"
              >
                OpenStreetMap
              </a>{' '}
              contributors, ODbL)
            </span>
          </div>

          {/* Loading Skeleton */}
          {isLoading && (
            <div className="space-y-4 animate-pulse">
              {[1, 2, 3].map((i) => (
                <div key={i} className="p-6 rounded-3xl bg-white border border-slate-200 h-40 flex flex-col justify-between">
                  <div className="h-4 bg-slate-200 rounded-md w-1/3 mb-2"></div>
                  <div className="h-3 bg-slate-100 rounded-md w-1/2 mb-4"></div>
                  <div className="h-6 bg-slate-100 rounded-md w-3/4"></div>
                </div>
              ))}
            </div>
          )}

          {/* Error State */}
          {!isLoading && apiError && (
            <div className="p-8 rounded-3xl bg-white border border-rose-200 text-center shadow-xs">
              <AlertCircle className="w-8 h-8 text-rose-600 mx-auto mb-3" />
              <h3 className="font-bold text-slate-900">Failed to query places</h3>
              <p className="text-xs text-slate-600 mt-1 mb-4">{apiError}</p>
              <button
                onClick={() => loadPlaces(currentPage)}
                className="px-4 py-2 bg-slate-900 text-white rounded-xl text-xs font-semibold hover:bg-slate-800 transition-colors cursor-pointer"
              >
                Retry Request
              </button>
            </div>
          )}

          {/* Empty State */}
          {!isLoading && !apiError && places.length === 0 && (
            <div className="p-12 rounded-3xl bg-white border border-slate-200 text-center shadow-xs">
              <div className="w-12 h-12 rounded-2xl bg-slate-100 text-slate-500 flex items-center justify-center mx-auto mb-4">
                <Search className="w-6 h-6" />
              </div>
              <h3 className="text-lg font-bold text-slate-900">No venues found</h3>
              <p className="text-xs text-slate-600 max-w-sm mx-auto mt-2 mb-6">
                No places match your current search terms or accessibility criteria. Try clearing filters or submit a new community accessibility observation.
              </p>
              <div className="flex flex-wrap items-center justify-center gap-3">
                <button
                  type="button"
                  onClick={handleResetFilters}
                  className="inline-flex items-center gap-1.5 px-4 py-2 rounded-xl bg-slate-100 text-slate-700 text-xs font-semibold hover:bg-slate-200 transition-colors cursor-pointer"
                >
                  <RotateCcw className="w-3.5 h-3.5" />
                  <span>Reset All Filters</span>
                </button>
                <Link
                  to="/contact"
                  className="inline-flex items-center gap-1.5 px-4 py-2 rounded-xl bg-[#0F9D91] text-white text-xs font-semibold hover:bg-[#0c7e75] transition-colors shadow-sm"
                >
                  <Sparkles className="w-3.5 h-3.5" />
                  <span>Contribute Venue Info</span>
                </Link>
              </div>
            </div>
          )}

          {/* Places Cards */}
          {!isLoading &&
            !apiError &&
            places.map((place) => {
              const isSelected = selectedPlaceId === place.id;
              const distString = formatDistance(place.distanceMeters);

              return (
                <article
                  key={place.id}
                  onClick={() => setSelectedPlaceId(place.id)}
                  className={`p-5 rounded-2xl bg-white border transition-all cursor-pointer shadow-2xs hover:shadow-md ${
                    isSelected
                      ? 'border-[#0F766E] ring-2 ring-[#0F766E]/20 shadow-md bg-[#E8F5F1]/15'
                      : 'border-[#D9E2EC] hover:border-[#0F766E]/50'
                  }`}
                  aria-selected={isSelected}
                >
                  <div className="flex items-start justify-between gap-3">
                    <div className="flex items-start gap-3">
                      <div className="p-2.5 rounded-xl bg-[#F7F9FC] border border-[#D9E2EC] shrink-0 mt-0.5">
                        {getCategoryIcon(place.category)}
                      </div>
                      <div>
                        <div className="flex items-center gap-2 flex-wrap">
                          <h2 className="font-bold text-base text-[#102A43] leading-snug">
                            {place.name}
                          </h2>
                          {distString && (
                            <span className="text-[10px] font-bold px-2 py-0.5 rounded-full bg-blue-50 text-blue-700 border border-blue-200">
                              {distString}
                            </span>
                          )}
                          {aiRecMap.has(place.id) && (
                            <span className="text-[10px] font-bold px-2 py-0.5 rounded-full bg-purple-50 text-purple-700 border border-purple-200 flex items-center gap-1">
                              <Sparkles className="w-2.5 h-2.5 text-purple-600" />
                              <span>AI Recommended</span>
                            </span>
                          )}
                        </div>
                        <p className="text-xs text-[#486581] flex items-center gap-1 mt-1">
                          <MapPin className="w-3 h-3 text-[#0F766E] shrink-0" />
                          <span>
                            {place.address}
                            {place.city ? `, ${place.city}` : ''}
                            {place.state ? `, ${place.state}` : ''}
                          </span>
                        </p>
                      </div>
                    </div>

                    <div className="flex flex-col items-end gap-1 shrink-0">
                      <span className={`text-[10px] font-mono font-bold px-2.5 py-1 rounded-lg border ${
                        isDeprecatedCategory(place.category)
                          ? 'bg-amber-50 text-amber-800 border-amber-200'
                          : 'bg-[#F7F9FC] text-[#486581] border-[#D9E2EC]'
                      }`}>
                        {getCategoryLabel(place.category)}
                      </span>
                      {place.sourceName === 'OPEN_STREET_MAP' && (
                        <span className="text-[9px] font-bold px-1.5 py-0.5 rounded-md bg-emerald-50 text-emerald-700 border border-emerald-200" title="Source: OpenStreetMap (ODbL)">
                          OSM Data
                        </span>
                      )}
                    </div>
                  </div>

                  {place.description && (
                    <p className="text-xs text-[#486581] mt-3 line-clamp-2 leading-relaxed">
                      {place.description}
                    </p>
                  )}

                  {/* Accessibility Features Preview */}
                  {place.features && place.features.length > 0 && (
                    <div className="mt-4 pt-3 border-t border-slate-100 flex flex-wrap gap-2">
                      {place.features.slice(0, 3).map((feat) => (
                        <div key={feat.id} className="flex items-center gap-1.5 text-xs">
                          <span className="text-[#486581] text-[11px]">
                            {feat.featureType.replace(/_/g, ' ')}:
                          </span>
                          <StatusBadge status={feat.status} />
                        </div>
                      ))}
                      {place.features.length > 3 && (
                        <span className="text-[11px] text-[#627D98] self-center">
                          +{place.features.length - 3} more
                        </span>
                      )}
                    </div>
                  )}

                  {/* Card Footer: Metadata */}
                  <div className="mt-3 pt-3 border-t border-slate-100 flex items-center justify-between text-[11px] text-[#627D98]">
                    <span>
                      Coords: {place.latitude.toFixed(4)}, {place.longitude.toFixed(4)}
                    </span>
                    <span className="text-[#0F766E] font-bold text-xs hover:underline flex items-center gap-1">
                      <span>{(() => {
                        // "View Verified Profile" only when at least one AVAILABLE feature
                        // has a valid lastVerifiedAt within the 180-day freshness threshold.
                        const FRESHNESS_DAYS = 180;
                        const freshCutoff = new Date();
                        freshCutoff.setDate(freshCutoff.getDate() - FRESHNESS_DAYS);
                        const hasVerified = place.features?.some(
                          (f) =>
                            f.status === 'AVAILABLE' &&
                            f.lastVerifiedAt != null &&
                            new Date(f.lastVerifiedAt) > freshCutoff
                        );
                        return hasVerified ? 'View Verified Profile' : 'View Venue Profile';
                      })()}</span>
                      <ArrowRight className="w-3.5 h-3.5" />
                    </span>
                  </div>
                </article>
              );
            })}

          {/* Pagination Controls */}
          {!isLoading && !apiError && effectiveTotalPages > 1 && (
            <div className="flex items-center justify-between p-4 bg-white rounded-2xl border border-slate-200 text-xs">
              <button
                type="button"
                onClick={() => handlePageChange(Math.max(0, effectiveCurrentPage - 1))}
                disabled={!canGoPrevious}
                className="inline-flex items-center gap-1 px-3 py-1.5 rounded-lg border border-slate-300 text-slate-700 hover:bg-slate-50 disabled:opacity-40 disabled:pointer-events-none cursor-pointer"
              >
                <ChevronLeft className="w-3.5 h-3.5" />
                <span>Previous</span>
              </button>

              <span className="text-slate-600 font-medium">
                Page {effectiveCurrentPage + 1} of {effectiveTotalPages}
                {isDiscoveryMode && ' (Discovered)'}
              </span>

              <button
                type="button"
                onClick={() => handlePageChange(Math.min(effectiveTotalPages - 1, effectiveCurrentPage + 1))}
                disabled={!canGoNext}
                className="inline-flex items-center gap-1 px-3 py-1.5 rounded-lg border border-slate-300 text-slate-700 hover:bg-slate-50 disabled:opacity-40 disabled:pointer-events-none cursor-pointer"
              >
                <span>Next</span>
                <ChevronRight className="w-3.5 h-3.5" />
              </button>
            </div>
          )}
        </div>

        {/* Right Side: Map & Selected Venue Sidebar */}
        {showMapView && (
          <div className="lg:col-span-5 space-y-4">
            <div className="sticky top-24 space-y-4">
              {/* MapLibre Container */}
              <PlaceMap
                places={places}
                selectedPlaceId={selectedPlaceId}
                onSelectPlace={(id) => { setSelectedPlaceId(id); setClickedLocation(null); }}
                userLocation={userLocation}
                onSearchArea={handleSearchArea}
                selectedLocation={selectedLocation}
                onClearSelectedLocation={handleClearSelectedLocation}
                aiRecommendations={aiRecommendations}
                clickedLocation={clickedLocation}
                onMapClick={handleMapClick}
                onSearchClickedLocation={handleSearchClickedLocation}
                onClearClickedLocation={handleClearClickedLocation}
                searchRadius={radiusMeters}
                onRadiusChange={(r) => setRadiusMeters(r)}
                isSearching={isMapClickSearching}
              />

              {/* Selected Place Details Drawer */}
              {selectedPlace ? (
                <div ref={detailsRef} className="bg-white rounded-2xl border border-[#0F766E]/30 p-5 shadow-md space-y-4">
                  <div className="flex items-start justify-between gap-3">
                    <div className="flex items-center gap-2.5">
                      <div className="p-2 rounded-xl bg-[#E8F5F1] text-[#0F766E] border border-[#0F766E]/20 shrink-0">
                        {getCategoryIcon(selectedPlace.category)}
                      </div>
                      <div>
                        <h3 className="font-bold text-sm text-[#102A43] leading-snug">
                          {selectedPlace.name}
                        </h3>
                        <span className="text-[10px] font-mono px-2 py-0.5 rounded-md bg-[#E8F5F1] text-[#0F766E] border border-[#0F766E]/20 font-bold">
                          {selectedPlace.category}
                        </span>
                      </div>
                    </div>
                    <button
                      onClick={() => setSelectedPlaceId(null)}
                      className="text-[#627D98] hover:text-[#102A43] p-1 rounded-lg hover:bg-slate-100 cursor-pointer"
                      title="Close details"
                    >
                      <X className="w-4 h-4" />
                    </button>
                  </div>

                  {/* AI Recommendation Reason Callout */}
                  {selectedAiRec && selectedAiRec.matchReason && (
                    <div className="p-3 rounded-xl bg-purple-50/90 border border-purple-200 text-xs text-purple-900 flex items-start gap-2.5 animate-in fade-in duration-150">
                      <Sparkles className="w-4 h-4 text-purple-600 shrink-0 mt-0.5" />
                      <div className="space-y-0.5 min-w-0">
                        <span className="font-bold text-purple-950 block">AI Recommendation Reason:</span>
                        <p className="text-[11px] text-purple-800 leading-relaxed italic">{selectedAiRec.matchReason}</p>
                      </div>
                    </div>
                  )}

                  {selectedPlace.description && (
                    <p className="text-xs text-[#486581] leading-relaxed">
                      {selectedPlace.description}
                    </p>
                  )}

                  <div className="space-y-1.5 text-xs text-[#486581] pt-2 border-t border-slate-100">
                    <div className="flex items-center gap-2">
                      <MapPin className="w-3.5 h-3.5 text-[#0F766E] shrink-0" />
                      <span>
                        {selectedPlace.address}, {selectedPlace.city} {selectedPlace.postalCode}
                      </span>
                    </div>

                    {selectedPlace.distanceMeters !== undefined && selectedPlace.distanceMeters !== null && (
                      <div className="flex items-center gap-2 text-blue-700 font-semibold">
                        <Navigation className="w-3.5 h-3.5 text-blue-600 shrink-0" />
                        <span>Distance: {formatDistance(selectedPlace.distanceMeters)}</span>
                      </div>
                    )}

                    {selectedPlace.phone && (
                      <div className="flex items-center gap-2">
                        <Phone className="w-3.5 h-3.5 text-[#0F766E] shrink-0" />
                        <span>{selectedPlace.phone}</span>
                      </div>
                    )}

                    {selectedPlace.website && (
                      <div className="flex items-center gap-2">
                        <Globe className="w-3.5 h-3.5 text-[#0F766E] shrink-0" />
                        <a
                          href={selectedPlace.website}
                          target="_blank"
                          rel="noopener noreferrer"
                          className="text-[#0F766E] hover:underline flex items-center gap-1 font-medium"
                        >
                          <span>Visit Official Website</span>
                          <ExternalLink className="w-3 h-3" />
                        </a>
                      </div>
                    )}
                  </div>

                  {/* Accessibility Profile Audit */}
                  <div className="pt-4 border-t border-slate-100">
                    <AccessibilityProfileSection placeId={selectedPlace.id} placeName={selectedPlace.name} />
                  </div>

                  {/* Community Reviews */}
                  <div className="pt-4 border-t border-slate-100">
                    <CommunityReviewsSection
                      placeId={selectedPlace.id}
                      placeName={selectedPlace.name}
                      isAuthenticated={isAuthenticated}
                    />
                  </div>
                </div>
              ) : (
                <div className="p-4 rounded-2xl bg-white border border-[#D9E2EC] text-center text-xs text-[#486581] shadow-2xs">
                  <span>Click any venue card or map marker to view detailed address and accessibility information.</span>
                </div>
              )}
            </div>
          </div>
        )}
      </div>
    </PageLayout>
  );
};

export default ExplorePage;
