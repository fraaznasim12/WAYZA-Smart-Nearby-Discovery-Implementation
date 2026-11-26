package com.accessmap.provider;

import java.util.List;

/**
 * Abstraction over external geospatial data providers.
 *
 * <p>Implementations fetch place data from external sources (OpenStreetMap Overpass,
 * authoritative registries, etc.) and normalize results into {@link OsmPlace} records.
 *
 * <p>All implementations <strong>must</strong>:
 * <ul>
 *   <li>Handle provider unavailability gracefully (never throw unchecked exceptions to callers).</li>
 *   <li>Apply appropriate rate limiting to respect upstream usage policies.</li>
 *   <li>Return an empty list when the provider is unavailable or the query yields no results.</li>
 * </ul>
 */
public interface PlaceDataProvider {

    /**
     * Searches for places within a geographic bounding box, optionally filtered by category.
     *
     * @param south      minimum latitude of the bounding box
     * @param west       minimum longitude of the bounding box
     * @param north      maximum latitude of the bounding box
     * @param east       maximum longitude of the bounding box
     * @param categories list of AccessMap category codes to filter by; pass empty list for all
     * @return list of normalized places (never {@code null}; may be empty)
     */
    List<OsmPlace> searchByBoundingBox(
            double south, double west, double north, double east,
            List<String> categories);

    /**
     * Searches for places around a central coordinate within a search radius.
     */
    default List<OsmPlace> searchByPointAndRadius(
            double lat, double lng, double radiusMeters, List<String> categories) {
        // Approximate degrees for bounding box conversion (1 deg lat ~ 111km, 1 deg lng ~ 111km * cos(lat))
        double latDelta = radiusMeters / 111_000.0;
        double cosLat = Math.cos(Math.toRadians(lat));
        double lngDelta = radiusMeters / (111_000.0 * (cosLat > 0.01 ? cosLat : 1.0));

        double south = lat - latDelta;
        double north = lat + latDelta;
        double west = lng - lngDelta;
        double east = lng + lngDelta;

        return searchByBoundingBox(south, west, north, east, categories);
    }

    /**
     * Searches for places within a named city or administrative region.
     */
    default List<OsmPlace> searchByCity(String cityName, double centerLat, double centerLng, List<String> categories) {
        // Default radius 12 km around city center
        return searchByPointAndRadius(centerLat, centerLng, 12_000.0, categories);
    }

    /**
     * Returns {@code true} when the provider is currently reachable and healthy.
     */
    boolean isAvailable();

    /**
     * Returns a human-readable name for this provider.
     */
    String getProviderName();
}
