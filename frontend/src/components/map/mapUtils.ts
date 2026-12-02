import type { Place } from '../../types/place';

export const DEFAULT_MAP_STYLE_URL = 'https://tiles.openfreemap.org/styles/liberty';
export const FALLBACK_MAP_STYLE_URL = 'https://tiles.openfreemap.org/styles/bright';

export interface MapAiRecommendation {
  placeId: string;
  placeName?: string;
  matchReason?: string;
  evidenceLevel?: string;
}

export interface PlaceCluster {
  id: string;
  lat: number;
  lng: number;
  places: Place[];
}

export interface ClusteredMapItems {
  clusters: PlaceCluster[];
  singles: Place[];
}

const HTML_ESCAPE_MAP: Record<string, string> = {
  '&': '&amp;',
  '<': '&lt;',
  '>': '&gt;',
  '"': '&quot;',
  "'": '&#39;',
};

/**
 * Escapes untrusted text before inserting into MapLibre Popup HTML.
 */
export function escapeHtml(value: string | null | undefined): string {
  if (!value) return '';
  return value.replace(/[&<>"']/g, (ch) => HTML_ESCAPE_MAP[ch] ?? ch);
}

/**
 * Builds XSS-safe HTML for a MapLibre place popup.
 */
export function buildPlacePopupHtml(place: Place, aiRec?: MapAiRecommendation): string {
  const safeName = escapeHtml(place.name);
  const safeAddress = escapeHtml(place.address);
  const safeCity = escapeHtml(place.city);
  const safeCategory = escapeHtml(place.category?.replace(/_/g, ' '));

  let html = `
    <div style="font-family: inherit; font-size: 12px; padding: 4px; max-width: 240px;">
      <div style="font-weight: 700; color: #0f172a; margin-bottom: 2px;">${safeName}</div>
      <div style="font-size: 11px; color: #64748b; margin-bottom: 4px;">${safeAddress}${safeCity ? `, ${safeCity}` : ''}</div>
      <span style="font-size: 9px; font-weight: 600; padding: 2px 6px; background-color: #f1f5f9; color: #475569; border-radius: 4px; border: 1px solid #e2e8f0;">${safeCategory}</span>
  `;

  if (aiRec?.matchReason) {
    html += `
      <div style="margin-top: 6px; padding: 5px 7px; background-color: #f5f3ff; border: 1px solid #ddd6fe; border-radius: 6px; font-size: 10px; color: #5b21b6; line-height: 1.35;">
        <span style="font-weight: 700;">AI Recommendation:</span> ${escapeHtml(aiRec.matchReason)}
      </div>
    `;
  }

  html += `</div>`;
  return html;
}

/**
 * Groups dense markers into zoom-aware spatial clusters at low/city zoom levels
 * while keeping the selected place and AI-recommended places individually visible.
 */
export function clusterPlacesForZoom(
  places: Place[],
  zoom: number,
  selectedPlaceId: string | null,
  aiRecommendedIds: Set<string> = new Set()
): ClusteredMapItems {
  const validPlaces = places.filter(
    (p) =>
      typeof p.latitude === 'number' &&
      typeof p.longitude === 'number' &&
      !Number.isNaN(p.latitude) &&
      !Number.isNaN(p.longitude)
  );

  // At street/neighbourhood zoom (>= 14) or low marker density, render all markers individually
  if (zoom >= 14 || validPlaces.length <= 12) {
    return { clusters: [], singles: validPlaces };
  }

  // Grid cell size scales with zoom level (~0.08 deg at z10, ~0.02 deg at z12)
  const cellSizeDeg = Math.max(0.005, 0.32 / Math.pow(2, Math.max(0, zoom - 8)));
  const buckets = new Map<string, Place[]>();
  const singles: Place[] = [];

  for (const place of validPlaces) {
    if (place.id === selectedPlaceId || aiRecommendedIds.has(place.id)) {
      singles.push(place);
      continue;
    }
    const latCell = Math.floor(place.latitude / cellSizeDeg);
    const lngCell = Math.floor(place.longitude / cellSizeDeg);
    const key = `${latCell}:${lngCell}`;
    const bucket = buckets.get(key);
    if (bucket) {
      bucket.push(place);
    } else {
      buckets.set(key, [place]);
    }
  }

  const clusters: PlaceCluster[] = [];
  for (const [key, group] of buckets.entries()) {
    if (group.length === 1) {
      singles.push(group[0]);
    } else {
      const avgLat = group.reduce((sum, p) => sum + p.latitude, 0) / group.length;
      const avgLng = group.reduce((sum, p) => sum + p.longitude, 0) / group.length;
      clusters.push({
        id: `cluster-${key}`,
        lat: avgLat,
        lng: avgLng,
        places: group,
      });
    }
  }

  return { clusters, singles };
}
