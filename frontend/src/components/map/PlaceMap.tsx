import React, { useEffect, useRef, useState, useCallback, useMemo } from 'react';
import maplibregl, {
  AttributionControl,
  Map as MapLibreMap,
  Marker,
  NavigationControl,
  Popup,
} from 'maplibre-gl';
import 'maplibre-gl/dist/maplibre-gl.css';
import { Place } from '../../types/place';
import {
  AlertTriangle,
  Compass,
  Navigation,
  MapPin,
  Sparkles,
  X,
  Layers,
  Info,
  Loader2,
  RefreshCw,
} from 'lucide-react';
import { formatCoordinates } from '../../services/placesNormalization';
import {
  DEFAULT_MAP_STYLE_URL,
  FALLBACK_MAP_STYLE_URL,
  buildPlacePopupHtml,
  clusterPlacesForZoom,
} from './mapUtils';

export interface SelectedLocationInfo {
  city?: string | null;
  district?: string | null;
  state?: string | null;
  lat?: number | null;
  lng?: number | null;
}

export interface AiMapRecommendationItem {
  placeId: string;
  placeName?: string;
  matchReason?: string;
  evidenceLevel?: string;
}

/**
 * Satellite Imagery Provider Abstraction.
 * NOTE: Per Stage 1E licensing review, satellite tile loading is kept disabled until
 * provider commercial terms and usage suitability are formally cleared.
 */
export interface SatelliteImageryProviderConfig {
  providerId: string;
  displayName: string;
  attribution: string;
  isAvailable: boolean;
  licensingNotice: string;
  isLive: boolean; // strictly false
}

export const SATELLITE_CONFIG: SatelliteImageryProviderConfig = {
  providerId: 'esri-world-imagery',
  displayName: 'Satellite View',
  attribution: 'Tiles © Esri — Source: Esri, Maxar, Earthstar Geographics, and GIS User Community',
  isAvailable: false, // Disabled until licensing terms are formally cleared
  licensingNotice: 'Satellite imagery view is temporarily disabled pending commercial licensing clearance. Street view is active.',
  isLive: false,
};

export interface PlaceMapProps {
  places: Place[];
  selectedPlaceId: string | null;
  onSelectPlace: (placeId: string) => void;
  userLocation?: { lat: number; lng: number; accuracy?: number } | null;
  onSearchArea?: (bounds: { north: number; south: number; east: number; west: number }) => void;
  selectedLocation?: SelectedLocationInfo | null;
  onClearSelectedLocation?: () => void;
  aiRecommendations?: AiMapRecommendationItem[];
  className?: string;
  clickedLocation?: { lat: number; lng: number } | null;
  onMapClick?: (coords: { lat: number; lng: number }) => void;
  onSearchClickedLocation?: (coords: { lat: number; lng: number }, radius: number) => void;
  onClearClickedLocation?: () => void;
  searchRadius?: number;
  onRadiusChange?: (radius: number) => void;
  isSearching?: boolean;
}

export const PlaceMap: React.FC<PlaceMapProps> = ({
  places,
  selectedPlaceId,
  onSelectPlace,
  userLocation,
  onSearchArea,
  selectedLocation,
  onClearSelectedLocation,
  aiRecommendations = [],
  className = '',
  clickedLocation = null,
  onMapClick,
  onSearchClickedLocation,
  onClearClickedLocation,
  searchRadius = 5000,
  onRadiusChange,
  isSearching = false,
}) => {
  const mapContainerRef = useRef<HTMLDivElement | null>(null);
  const mapInstanceRef = useRef<MapLibreMap | null>(null);
  const markersRef = useRef<{ [id: string]: Marker }>({});
  const userMarkerRef = useRef<Marker | null>(null);
  const clickedMarkerRef = useRef<Marker | null>(null);

  const onMapClickRef = useRef(onMapClick);
  onMapClickRef.current = onMapClick;

  const [mapError, setMapError] = useState<string | null>(null);
  const [tileWarning, setTileWarning] = useState<string | null>(null);
  const [isMapReady, setIsMapReady] = useState<boolean>(false);
  const [showSearchAreaButton, setShowSearchAreaButton] = useState<boolean>(false);
  const [currentZoom, setCurrentZoom] = useState<number>(11);
  const [showSatelliteNotice, setShowSatelliteNotice] = useState<boolean>(false);
  const [mapRetryNonce, setMapRetryNonce] = useState<number>(0);
  const fallbackAppliedRef = useRef<boolean>(false);
  const lastFitSignatureRef = useRef<string>('');

  // Map style URL: configurable via VITE_MAP_STYLE_URL, defaults to OpenFreeMap street-level style
  const primaryStyleUrl = import.meta.env.VITE_MAP_STYLE_URL || DEFAULT_MAP_STYLE_URL;
  const fallbackStyleUrl = import.meta.env.VITE_MAP_FALLBACK_STYLE_URL || FALLBACK_MAP_STYLE_URL;

  // Fly to user location helper
  const handleRecenterOnUser = useCallback(() => {
    const map = mapInstanceRef.current;
    if (!map || !userLocation) return;
    map.flyTo({
      center: [userLocation.lng, userLocation.lat],
      zoom: 14,
      speed: 1.4,
      essential: true,
    });
  }, [userLocation]);

  // Compute zoom-level contextual label
  const zoomContext = useMemo(() => {
    if (currentZoom >= 14) {
      return { label: 'Street & Neighbourhood Level', color: 'bg-emerald-50 text-emerald-800 border-emerald-200' };
    }
    if (currentZoom >= 10) {
      return { label: 'City & District View', color: 'bg-teal-50 text-teal-800 border-teal-200' };
    }
    return { label: 'State & Regional Overview', color: 'bg-slate-100 text-slate-700 border-slate-200' };
  }, [currentZoom]);

  // 1. Initialize MapLibre GL
  useEffect(() => {
    if (!mapContainerRef.current) return;
    setMapError(null);
    setTileWarning(null);
    fallbackAppliedRef.current = false;

    try {
      const map = new MapLibreMap({
        container: mapContainerRef.current,
        style: primaryStyleUrl,
        center: [72.8777, 19.0760], // Default center: Metro City (Mumbai)
        zoom: 11,
        attributionControl: false,
      });

      // Add navigation controls (zoom + compass) and compact OSM attribution
      map.addControl(new NavigationControl({ showCompass: true }), 'top-right');
      map.addControl(
        new AttributionControl({
          compact: true,
          customAttribution: '© OpenStreetMap contributors',
        }),
        'bottom-right'
      );

      map.on('load', () => {
        mapInstanceRef.current = map;
        setIsMapReady(true);
        setCurrentZoom(map.getZoom());
        setTileWarning(null);
      });

      map.on('zoom', () => {
        setCurrentZoom(map.getZoom());
      });

      map.on('moveend', () => {
        if (onSearchArea) {
          setShowSearchAreaButton(true);
        }
      });

      map.on('click', (e) => {
        if (e && e.lngLat) {
          const lat = e.lngLat.lat;
          const lng = e.lngLat.lng;
          if (onMapClickRef.current) {
            onMapClickRef.current({ lat, lng });
          }
        }
      });

      map.on('error', (e) => {
        console.warn('MapLibre GL encountered a rendering or resource event:', e);
        if (!fallbackAppliedRef.current && fallbackStyleUrl && fallbackStyleUrl !== primaryStyleUrl) {
          fallbackAppliedRef.current = true;
          try {
            map.setStyle(fallbackStyleUrl);
            setTileWarning('Primary map tiles experienced an error; switched to fallback street style.');
            return;
          } catch {
            // Fall through to user-facing warning
          }
        }
        setTileWarning('Map tiles are temporarily unavailable. Venue list and search remain active.');
      });

      return () => {
        map.remove();
        mapInstanceRef.current = null;
        setIsMapReady(false);
      };
    } catch (err: unknown) {
      console.error('Failed to initialize MapLibre GL:', err);
      const msg = err instanceof Error ? err.message : 'WebGL or canvas rendering is not supported.';
      setMapError(`Map preview unavailable: ${msg}`);
    }
  }, [primaryStyleUrl, fallbackStyleUrl, mapRetryNonce]);

  // 2. Fly to Selected Location (e.g. City/District/State chosen in search)
  useEffect(() => {
    const map = mapInstanceRef.current;
    if (!map || !isMapReady || !selectedLocation) return;

    if (
      typeof selectedLocation.lat === 'number' &&
      typeof selectedLocation.lng === 'number' &&
      !isNaN(selectedLocation.lat) &&
      !isNaN(selectedLocation.lng)
    ) {
      map.flyTo({
        center: [selectedLocation.lng, selectedLocation.lat],
        zoom: 12,
        speed: 1.2,
        essential: true,
      });
    }
  }, [selectedLocation, isMapReady]);

  // 3. Synchronize Place Markers (with zoom-aware clustering, AI styling & XSS-safe popups)
  const zoomBucket = Math.floor(currentZoom);

  useEffect(() => {
    const map = mapInstanceRef.current;
    if (!map || !isMapReady) return;

    // Remove old place & cluster markers
    Object.values(markersRef.current).forEach((m) => m.remove());
    markersRef.current = {};

    const bounds = new maplibregl.LngLatBounds();
    let hasValidCoord = false;

    // Map AI recommendations for fast lookup & deduplication
    const aiRecMap = new Map<string, AiMapRecommendationItem>();
    if (aiRecommendations && aiRecommendations.length > 0) {
      aiRecommendations.forEach((r) => aiRecMap.set(r.placeId, r));
    }

    // Include user location in bounds calculation if present
    if (userLocation && typeof userLocation.lng === 'number' && typeof userLocation.lat === 'number') {
      bounds.extend([userLocation.lng, userLocation.lat]);
      hasValidCoord = true;
    }

    const aiIdSet = new Set(aiRecMap.keys());
    const { clusters, singles } = clusterPlacesForZoom(places, zoomBucket, selectedPlaceId, aiIdSet);

    places.forEach((p) => {
      if (typeof p.longitude === 'number' && typeof p.latitude === 'number' && !isNaN(p.longitude) && !isNaN(p.latitude)) {
        bounds.extend([p.longitude, p.latitude]);
        hasValidCoord = true;
      }
    });

    // Render cluster markers
    clusters.forEach((cluster) => {
      const clusterEl = document.createElement('button');
      clusterEl.type = 'button';
      clusterEl.className = 'place-cluster-marker z-10 hover:scale-110 transition-transform cursor-pointer';
      clusterEl.setAttribute(
        'aria-label',
        `Cluster of ${cluster.places.length} places. Click to zoom in.`
      );
      clusterEl.innerHTML = `
        <div style="
          width: 36px;
          height: 36px;
          background-color: #0F766E;
          border: 2.5px solid #ffffff;
          border-radius: 9999px;
          color: #ffffff;
          font-size: 12px;
          font-weight: 800;
          display: flex;
          align-items: center;
          justify-content: center;
          box-shadow: 0 4px 10px rgba(15, 118, 110, 0.35);
        ">
          ${cluster.places.length}
        </div>
      `;
      clusterEl.addEventListener('click', (e) => {
        e.stopPropagation();
        map.flyTo({
          center: [cluster.lng, cluster.lat],
          zoom: Math.min(Math.max(map.getZoom() + 2, 14), 16),
          speed: 1.3,
          essential: true,
        });
      });

      const clusterMarker = new Marker({ element: clusterEl })
        .setLngLat([cluster.lng, cluster.lat])
        .addTo(map);
      markersRef.current[cluster.id] = clusterMarker;
    });

    // Render individual markers
    singles.forEach((place) => {
      const isSelected = place.id === selectedPlaceId;
      const aiRec = aiRecMap.get(place.id);
      const isAiRecommended = Boolean(aiRec);

      const el = document.createElement('button');
      el.type = 'button';
      el.className = `place-map-marker group transition-all duration-200 cursor-pointer ${
        isSelected
          ? 'z-30 scale-125'
          : isAiRecommended
          ? 'z-20 hover:scale-110'
          : 'z-10 hover:scale-110'
      }`;
      el.setAttribute(
        'aria-label',
        isAiRecommended ? `AI Recommendation: ${place.name}` : `Select ${place.name}`
      );

      let bgColor = '#0d9488'; // Teal default
      let strokeColor = '#ffffff';
      let iconSvg = `
        <svg style="width: 14px; height: 14px; color: #ffffff;" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.5" stroke-linecap="round" stroke-linejoin="round">
          <path d="M20 10c0 6-8 12-8 12s-8-6-8-12a8 8 0 0 1 16 0Z"></path>
          <circle cx="12" cy="10" r="3"></circle>
        </svg>
      `;

      if (isSelected) {
        bgColor = '#f59e0b'; // Amber
        iconSvg = `
          <svg style="width: 16px; height: 16px; color: #0f172a;" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.5" stroke-linecap="round" stroke-linejoin="round">
            <path d="M20 10c0 6-8 12-8 12s-8-6-8-12a8 8 0 0 1 16 0Z"></path>
            <circle cx="12" cy="10" r="3"></circle>
          </svg>
        `;
      } else if (isAiRecommended) {
        bgColor = '#7c3aed'; // Violet/Indigo
        strokeColor = '#e9d5ff';
        iconSvg = `
          <svg style="width: 14px; height: 14px; color: #ffffff;" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round">
            <path d="m12 3-1.912 5.813a2 2 0 0 1-1.275 1.275L3 12l5.813 1.912a2 2 0 0 1 1.275 1.275L12 21l1.912-5.813a2 2 0 0 1 1.275-1.275L21 12l-5.813-1.912a2 2 0 0 1-1.275-1.275L12 3Z"/>
          </svg>
        `;
      }

      const size = isSelected ? '36px' : isAiRecommended ? '32px' : '28px';
      const boxShadow = isAiRecommended
        ? '0 0 12px rgba(124, 58, 237, 0.65), 0 4px 6px -1px rgba(0, 0, 0, 0.25)'
        : '0 4px 6px -1px rgba(0, 0, 0, 0.2)';

      el.innerHTML = `
        <div style="
          width: ${size};
          height: ${size};
          background-color: ${bgColor};
          border: 2px solid ${strokeColor};
          border-radius: 9999px;
          display: flex;
          align-items: center;
          justify-content: center;
          box-shadow: ${boxShadow};
          transition: transform 0.2s;
        ">
          ${iconSvg}
        </div>
      `;

      el.addEventListener('click', (e) => {
        e.stopPropagation();
        onSelectPlace(place.id);
      });

      const popup = new Popup({ offset: 16, closeButton: false })
        .setHTML(buildPlacePopupHtml(place, aiRec));

      const marker = new Marker({ element: el })
        .setLngLat([place.longitude, place.latitude])
        .setPopup(popup)
        .addTo(map);

      markersRef.current[place.id] = marker;
    });

    // Auto-fit bounds only when the place/location set changes (not on manual cluster zoom)
    const fitSignature = `${places.map((p) => p.id).join(',')}|${userLocation?.lat ?? ''},${userLocation?.lng ?? ''}`;
    if (fitSignature !== lastFitSignatureRef.current) {
      lastFitSignatureRef.current = fitSignature;
      if (hasValidCoord && !selectedPlaceId && (places.length > 1 || (places.length === 1 && userLocation))) {
        map.fitBounds(bounds, { padding: 60, maxZoom: 15, duration: 800 });
      } else if (userLocation && places.length === 0 && !selectedPlaceId) {
        map.flyTo({
          center: [userLocation.lng, userLocation.lat],
          zoom: 14,
          speed: 1.2,
        });
      }
    }
  }, [places, selectedPlaceId, isMapReady, onSelectPlace, userLocation, aiRecommendations, zoomBucket]);

  // 4. User Current Location Pin with Real-time Radar Pulse and Accuracy Popup
  useEffect(() => {
    const map = mapInstanceRef.current;
    if (!map || !isMapReady) return;

    if (userMarkerRef.current) {
      userMarkerRef.current.remove();
      userMarkerRef.current = null;
    }

    if (userLocation && typeof userLocation.lng === 'number' && typeof userLocation.lat === 'number') {
      const userEl = document.createElement('div');
      userEl.className = 'user-device-location-container';
      userEl.style.cssText =
        'position: relative; width: 32px; height: 32px; display: flex; align-items: center; justify-content: center; cursor: pointer;';

      const accuracyBadge = userLocation.accuracy
        ? `<div style="font-size: 10px; color: #0F766E; font-weight: 500; margin-top: 2px;">Accuracy: ±${Math.round(userLocation.accuracy)}m</div>`
        : '';

      userEl.innerHTML = `
        <div style="
          position: absolute;
          width: 32px;
          height: 32px;
          border-radius: 9999px;
          background: rgba(16, 185, 129, 0.25);
          animation: ping 1.8s cubic-bezier(0, 0, 0.2, 1) infinite;
        "></div>
        <div style="
          position: relative;
          width: 18px;
          height: 18px;
          background-color: #0F766E;
          border: 3px solid #ffffff;
          border-radius: 9999px;
          box-shadow: 0 2px 8px rgba(0, 0, 0, 0.35);
          display: flex;
          align-items: center;
          justify-content: center;
        ">
          <div style="width: 4px; height: 4px; background: #ffffff; border-radius: 9999px;"></div>
        </div>
      `;

      const popup = new Popup({ offset: 16, closeButton: false }).setHTML(`
        <div style="font-family: inherit; font-size: 11px; padding: 2px 4px; text-align: center;">
          <div style="font-weight: 700; color: #102A43;">Your Current Location</div>
          ${accuracyBadge}
        </div>
      `);

      const marker = new Marker({ element: userEl })
        .setLngLat([userLocation.lng, userLocation.lat])
        .setPopup(popup)
        .addTo(map);

      userMarkerRef.current = marker;
    }
  }, [userLocation, isMapReady]);

  // 5. Center on Selected Place
  useEffect(() => {
    const map = mapInstanceRef.current;
    if (!map || !isMapReady || !selectedPlaceId) return;

    const selected = places.find((p) => p.id === selectedPlaceId);
    if (selected && selected.longitude && selected.latitude) {
      map.flyTo({
        center: [selected.longitude, selected.latitude],
        zoom: 14,
        speed: 1.2,
        essential: true,
      });
    }
  }, [selectedPlaceId, places, isMapReady]);

  // Keyboard accessibility: dismiss clicked location marker on Escape
  useEffect(() => {
    if (!clickedLocation || !onClearClickedLocation) return;
    const handleKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        onClearClickedLocation();
      }
    };
    window.addEventListener('keydown', handleKeyDown);
    return () => window.removeEventListener('keydown', handleKeyDown);
  }, [clickedLocation, onClearClickedLocation]);

  // 6. Synchronize Map-Clicked Location Marker (Amber targeting pin)
  useEffect(() => {
    const map = mapInstanceRef.current;
    if (!map || !isMapReady) return;

    if (clickedMarkerRef.current) {
      clickedMarkerRef.current.remove();
      clickedMarkerRef.current = null;
    }

    if (
      clickedLocation &&
      typeof clickedLocation.lat === 'number' &&
      typeof clickedLocation.lng === 'number' &&
      !isNaN(clickedLocation.lat) &&
      !isNaN(clickedLocation.lng)
    ) {
      const clickEl = document.createElement('div');
      clickEl.className = 'map-clicked-location-marker';
      clickEl.setAttribute('role', 'img');
      clickEl.setAttribute(
        'aria-label',
        `Selected search location: ${formatCoordinates(clickedLocation.lat, clickedLocation.lng)}`
      );
      clickEl.setAttribute(
        'title',
        `Selected search location: ${formatCoordinates(clickedLocation.lat, clickedLocation.lng)}`
      );
      clickEl.style.cssText =
        'position: relative; width: 36px; height: 36px; display: flex; align-items: center; justify-content: center; cursor: pointer; z-index: 40;';

      clickEl.innerHTML = `
        <div style="
          position: absolute;
          width: 36px;
          height: 36px;
          border-radius: 9999px;
          background: rgba(217, 119, 6, 0.35);
          animation: ping 1.8s cubic-bezier(0, 0, 0.2, 1) infinite;
        "></div>
        <div style="
          position: relative;
          width: 20px;
          height: 20px;
          background-color: #d97706;
          border: 3px solid #ffffff;
          border-radius: 9999px;
          box-shadow: 0 4px 10px rgba(0, 0, 0, 0.35);
          display: flex;
          align-items: center;
          justify-content: center;
        ">
          <div style="width: 6px; height: 6px; background: #ffffff; border-radius: 9999px;"></div>
        </div>
      `;

      const marker = new Marker({ element: clickEl })
        .setLngLat([clickedLocation.lng, clickedLocation.lat])
        .addTo(map);

      clickedMarkerRef.current = marker;
    }
  }, [clickedLocation, isMapReady]);

  if (mapError) {
    return (
      <div
        className={`p-6 rounded-2xl bg-amber-50/80 border border-amber-200 text-amber-900 flex flex-col items-center justify-center text-center ${className}`}
      >
        <AlertTriangle className="w-8 h-8 text-amber-600 mb-2" />
        <h4 className="font-bold text-sm text-amber-950">Map View Offline</h4>
        <p className="text-xs text-amber-800 mt-1 max-w-sm">{mapError}</p>
        <p className="text-[11px] text-amber-700/80 mt-2 font-mono">
          All venues remain discoverable via the List View.
        </p>
      </div>
    );
  }

  return (
    <div
      className={`relative w-full h-[520px] rounded-2xl overflow-hidden border border-slate-200 shadow-sm bg-slate-100 ${className}`}
    >
      {/* Map Canvas Container */}
      <div ref={mapContainerRef} className="w-full h-full" />

      {/* Tile / Style Recovery Banner */}
      {tileWarning && (
        <div
          role="status"
          className="absolute bottom-16 left-3 right-3 z-30 flex items-center justify-between gap-2 px-3 py-2 rounded-xl bg-amber-50/95 border border-amber-300 text-amber-900 text-xs shadow-md"
        >
          <div className="flex items-center gap-2 min-w-0">
            <AlertTriangle className="w-4 h-4 text-amber-600 shrink-0" />
            <span className="truncate">{tileWarning}</span>
          </div>
          <button
            type="button"
            onClick={() => setMapRetryNonce((n) => n + 1)}
            className="inline-flex items-center gap-1 px-2.5 py-1 rounded-lg bg-amber-600 hover:bg-amber-700 text-white font-bold text-[11px] shrink-0 cursor-pointer"
          >
            <RefreshCw className="w-3 h-3" />
            <span>Retry Map</span>
          </button>
        </div>
      )}

      {/* Selected Location Overlay with Zoom-Adaptive Badge */}
      {selectedLocation && (selectedLocation.city || selectedLocation.state || selectedLocation.district) && (
        <div className="absolute top-4 left-4 z-20 max-w-[280px] sm:max-w-xs bg-white/95 backdrop-blur-md p-2.5 rounded-2xl border border-slate-200/90 shadow-md flex items-start justify-between gap-2 animate-in fade-in slide-in-from-top-1 duration-150">
          <div className="flex items-start gap-2 min-w-0">
            <div className="p-1.5 rounded-xl bg-teal-50 text-teal-700 shrink-0 mt-0.5">
              <MapPin className="w-4 h-4 text-teal-600" />
            </div>
            <div className="min-w-0">
              <div className="font-bold text-xs text-slate-900 truncate">
                {selectedLocation.city || selectedLocation.district || selectedLocation.state}
              </div>
              <div className="text-[10px] text-slate-500 truncate">
                {[selectedLocation.district, selectedLocation.state].filter(Boolean).join(', ')}
              </div>
              <div className="mt-1 flex items-center gap-1.5">
                <span className={`text-[9px] font-semibold px-1.5 py-0.5 rounded-md border ${zoomContext.color}`}>
                  {zoomContext.label} (z{Math.round(currentZoom)})
                </span>
              </div>
            </div>
          </div>
          {onClearSelectedLocation && (
            <button
              type="button"
              onClick={onClearSelectedLocation}
              className="p-1 text-slate-400 hover:text-slate-600 rounded-lg hover:bg-slate-100 cursor-pointer shrink-0"
              title="Clear location filter"
            >
              <X className="w-3.5 h-3.5" />
            </button>
          )}
        </div>
      )}

      {/* Map Mode Switcher (Street active; Satellite kept disabled pending commercial licensing clearance) */}
      <div className="absolute top-4 right-14 sm:right-48 z-20">
        <div className="flex items-center bg-white/95 backdrop-blur-md rounded-xl border border-slate-200 p-0.5 shadow-md">
          <span className="px-2.5 py-1 rounded-lg text-xs font-bold bg-teal-50 text-teal-700 border border-teal-200">
            Street
          </span>
          <button
            type="button"
            onClick={() => setShowSatelliteNotice(true)}
            className="px-2 py-1 rounded-lg text-xs font-medium text-slate-400 hover:text-slate-600 cursor-pointer flex items-center gap-1 transition-colors"
            title="Satellite view status"
          >
            <Layers className="w-3 h-3" />
            <span className="hidden sm:inline">Satellite</span>
          </button>
        </div>
      </div>

      {/* Floating "Center on Me" Button (when device location active) */}
      {userLocation && (
        <div className="absolute top-4 right-14 z-20">
          <button
            type="button"
            onClick={handleRecenterOnUser}
            className="px-3 py-1.5 rounded-xl bg-white/95 backdrop-blur-xs text-[#0F766E] text-xs font-bold shadow-md border border-slate-200 hover:bg-[#E8F5F1] transition-all flex items-center gap-1.5 cursor-pointer hover:shadow-lg"
            title="Recenter map on your current GPS location"
          >
            <Navigation className="w-3.5 h-3.5 fill-[#0F766E] text-[#0F766E]" />
            <span className="hidden sm:inline">Center on Me</span>
          </button>
        </div>
      )}

      {/* Floating "Search This Area" Button */}
      {showSearchAreaButton && onSearchArea && (
        <div className="absolute top-16 left-1/2 -translate-x-1/2 z-20 animate-in fade-in slide-in-from-top-2 duration-150">
          <button
            type="button"
            onClick={() => {
              if (mapInstanceRef.current) {
                const b = mapInstanceRef.current.getBounds();
                onSearchArea({
                  north: b.getNorth(),
                  south: b.getSouth(),
                  east: b.getEast(),
                  west: b.getWest(),
                });
                setShowSearchAreaButton(false);
              }
            }}
            className="px-4 py-2 rounded-full bg-white text-teal-700 text-xs font-bold shadow-lg border border-teal-200 hover:bg-teal-50 transition-all flex items-center gap-1.5 cursor-pointer hover:shadow-xl"
          >
            <Compass className="w-3.5 h-3.5 text-teal-600" />
            <span>Search This Area</span>
          </button>
        </div>
      )}

      {/* Satellite Licensing Notice Modal/Banner */}
      {showSatelliteNotice && (
        <div className="absolute inset-0 z-30 bg-slate-900/60 backdrop-blur-xs flex items-center justify-center p-4">
          <div className="bg-white rounded-2xl max-w-sm w-full p-4 shadow-xl border border-slate-200 space-y-3 animate-in fade-in zoom-in-95 duration-150">
            <div className="flex items-start justify-between gap-2">
              <div className="flex items-center gap-2 text-slate-900">
                <div className="p-1.5 rounded-xl bg-indigo-50 text-indigo-700">
                  <Layers className="w-4 h-4" />
                </div>
                <h4 className="font-bold text-sm">Satellite View Notice</h4>
              </div>
              <button
                type="button"
                onClick={() => setShowSatelliteNotice(false)}
                className="p-1 text-slate-400 hover:text-slate-600 rounded-lg hover:bg-slate-100 cursor-pointer"
              >
                <X className="w-4 h-4" />
              </button>
            </div>
            <p className="text-xs text-slate-600 leading-relaxed">
              {SATELLITE_CONFIG.licensingNotice}
            </p>
            <div className="p-2.5 rounded-xl bg-slate-50 border border-slate-200 text-[11px] text-slate-500 space-y-1">
              <div className="flex items-center gap-1 font-semibold text-slate-700">
                <Info className="w-3.5 h-3.5 text-teal-600" />
                <span>Truthful Imagery Policy:</span>
              </div>
              <p>
                AccessMap policies strictly require all satellite layers to be verified for commercial terms, and imagery is never claimed to be live.
              </p>
            </div>
            <button
              type="button"
              onClick={() => setShowSatelliteNotice(false)}
              className="w-full py-2 bg-teal-600 hover:bg-teal-700 text-white rounded-xl text-xs font-bold transition-colors cursor-pointer"
            >
              Continue in Street View
            </button>
          </div>
        </div>
      )}

      {/* Map Clicked Location Floating Action Card */}
      {clickedLocation && (
        <div
          role="region"
          aria-label="Selected map location search"
          aria-live="polite"
          className="absolute bottom-16 left-3 right-3 sm:left-4 sm:right-auto sm:max-w-xs z-30 bg-white/95 backdrop-blur-md p-3.5 rounded-2xl border border-amber-300 shadow-xl space-y-2.5 animate-in fade-in slide-in-from-bottom-2 duration-150"
        >
          <span className="sr-only">
            Selected map location at {formatCoordinates(clickedLocation.lat, clickedLocation.lng)}. Press Escape to cancel selection.
          </span>
          <div className="flex items-start justify-between gap-2">
            <div className="flex items-center gap-2">
              <div className="p-1.5 rounded-xl bg-amber-100 text-amber-900 shrink-0" aria-hidden="true">
                <MapPin className="w-4 h-4 text-amber-700" />
              </div>
              <div className="min-w-0">
                <h4 className="text-xs font-bold text-slate-900 flex items-center gap-1.5">
                  <span>Selected Map Point</span>
                  <span className="w-1.5 h-1.5 rounded-full bg-amber-600 animate-pulse" aria-hidden="true"></span>
                </h4>
                <p className="text-[11px] font-mono text-slate-700 truncate font-medium">
                  {formatCoordinates(clickedLocation.lat, clickedLocation.lng)}
                </p>
              </div>
            </div>
            {onClearClickedLocation && (
              <button
                type="button"
                onClick={onClearClickedLocation}
                aria-label="Dismiss selected map location"
                className="p-1 text-slate-400 hover:text-slate-600 rounded-lg hover:bg-slate-100 focus-visible:ring-2 focus-visible:ring-amber-500 focus-visible:outline-none cursor-pointer shrink-0"
                title="Cancel point selection"
              >
                <X className="w-3.5 h-3.5" aria-hidden="true" />
              </button>
            )}
          </div>

          {/* Radius selector */}
          <div className="flex items-center justify-between gap-1 pt-1.5 border-t border-slate-100">
            <span id="radius-select-label" className="text-[10px] font-bold text-slate-600 uppercase">
              Radius:
            </span>
            <div
              role="group"
              aria-labelledby="radius-select-label"
              className="inline-flex items-center gap-1 bg-slate-100 p-0.5 rounded-lg"
            >
              {[1000, 2000, 5000, 10000, 20000].map((r) => {
                const isSelected = (searchRadius || 5000) === r;
                return (
                  <button
                    key={r}
                    type="button"
                    aria-pressed={isSelected}
                    aria-label={`Search radius ${r >= 1000 ? `${r / 1000} kilometers` : `${r} meters`}`}
                    onClick={() => onRadiusChange && onRadiusChange(r)}
                    className={`px-1.5 py-0.5 rounded text-[10px] font-bold transition-all cursor-pointer focus-visible:ring-2 focus-visible:ring-amber-500 focus-visible:outline-none ${
                      isSelected
                        ? 'bg-amber-600 text-white font-extrabold shadow-2xs'
                        : 'text-slate-700 hover:bg-slate-200'
                    }`}
                  >
                    {r >= 1000 ? `${r / 1000}km` : `${r}m`}
                  </button>
                );
              })}
            </div>
          </div>

          {/* Action button */}
          <button
            type="button"
            onClick={() => onSearchClickedLocation && onSearchClickedLocation(clickedLocation, searchRadius || 5000)}
            disabled={isSearching}
            aria-busy={isSearching}
            aria-label={isSearching ? 'Searching selected area' : 'Search this area'}
            className="w-full py-2 px-3.5 rounded-xl bg-amber-600 hover:bg-amber-700 disabled:opacity-50 text-white text-xs font-bold shadow-md transition-all flex items-center justify-center gap-1.5 cursor-pointer focus-visible:ring-2 focus-visible:ring-amber-600 focus-visible:ring-offset-2 focus-visible:outline-none"
          >
            {isSearching ? (
              <>
                <Loader2 className="w-3.5 h-3.5 animate-spin text-white" aria-hidden="true" />
                <span role="status">Searching Area...</span>
              </>
            ) : (
              <>
                <Compass className="w-3.5 h-3.5 text-white" aria-hidden="true" />
                <span>Search this area</span>
              </>
            )}
          </button>
        </div>
      )}

      {/* Legend & Spatial Attribution Overlay */}
      <div className="absolute bottom-3 left-3 right-3 z-20 flex flex-wrap items-center justify-between gap-2 p-2.5 rounded-xl bg-slate-900/85 backdrop-blur-md text-white text-xs border border-slate-700/60 shadow-lg pointer-events-none">
        <div className="flex items-center gap-3 flex-wrap">
          <span className="flex items-center gap-1.5 font-medium">
            <span className="w-2.5 h-2.5 rounded-full bg-teal-500 inline-block"></span>
            <span>Venues ({places.length})</span>
          </span>

          {aiRecommendations && aiRecommendations.length > 0 && (
            <span className="flex items-center gap-1.5 font-medium text-purple-300">
              <span className="w-2.5 h-2.5 rounded-full bg-purple-500 inline-block shadow-2xs"></span>
              <Sparkles className="w-3 h-3 text-purple-300" />
              <span>AI Recommended ({aiRecommendations.length})</span>
            </span>
          )}

          {userLocation && (
            <button
              type="button"
              onClick={handleRecenterOnUser}
              className="flex items-center gap-1.5 font-medium text-emerald-400 hover:text-emerald-300 pointer-events-auto cursor-pointer transition-colors"
              title="Click to center map on your location"
            >
              <span className="relative flex h-2 w-2">
                <span className="animate-ping absolute inline-flex h-full w-full rounded-full bg-emerald-400 opacity-75"></span>
                <span className="relative inline-flex rounded-full h-2 w-2 bg-emerald-500"></span>
              </span>
              <span>Your Location {userLocation.accuracy ? `(±${Math.round(userLocation.accuracy)}m)` : ''}</span>
            </button>
          )}
        </div>

        <div className="flex items-center gap-2 text-[11px] text-slate-300 font-mono pointer-events-auto">
          <a
            href="https://www.openstreetmap.org/copyright"
            target="_blank"
            rel="noopener noreferrer"
            className="text-slate-300 hover:text-white underline decoration-slate-500"
          >
            © OpenStreetMap contributors
          </a>
          <span className="text-slate-500 hidden sm:inline">•</span>
          <span className="text-slate-400 hidden sm:inline">MapLibre GL</span>
          <Compass className="w-3.5 h-3.5 text-teal-400" />
          <span>PostGIS SRID 4326</span>
        </div>
      </div>
    </div>
  );
};
