package com.accessmap.controller;

import com.accessmap.dto.ApiResponse;
import com.accessmap.dto.PlaceCreateRequest;
import com.accessmap.dto.PlaceDto;
import com.accessmap.entity.User;
import com.accessmap.service.PlaceDiscoveryService;
import com.accessmap.service.PlaceService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/**
 * REST Controller exposing venue discovery and geographical search endpoints.
 */
@RestController
@RequestMapping("/api/v1/places")
@RequiredArgsConstructor
@Slf4j
public class PlaceController {

    private static final double LAT_MIN = -90.0;
    private static final double LAT_MAX = 90.0;
    private static final double LNG_MIN = -180.0;
    private static final double LNG_MAX = 180.0;
    private static final double RADIUS_MIN = 50.0;
    private static final double RADIUS_MAX = 50_000.0;

    private final PlaceService placeService;
    private final PlaceDiscoveryService placeDiscoveryService;

    /**
     * Live Dynamic Place Discovery: Discovers real-world venues across OpenStreetMap
     * and authoritative directories using coordinates or textual query.
     *
     * <p>Returns the structured {@link PlaceDiscoveryService.DiscoveryResult} along with
     * the {@code X-AccessMap-Discovery-Status} response header (LIVE_RESULTS, LOCAL_FALLBACK,
     * NO_RESULTS, or PROVIDER_UNAVAILABLE).
     *
     * @param q         Free-text query (e.g. "hospitals", "accessible restaurants")
     * @param city      City or locality name when coordinates are unavailable
     * @param category  AccessMap category code (e.g. HOSPITAL, CLINIC, RESTAURANT)
     * @param lat       WGS84 latitude (-90 to 90)
     * @param lng       WGS84 longitude (-180 to 180)
     * @param radius    Search radius in meters (50 to 50,000); defaults to 15,000m
     * @param forceLive Force live upstream retrieval even when local records exist
     * @param limit     Maximum number of venues to return (1–50; defaults to 25)
     */
    @GetMapping({"/discover", "/discover/detailed"})
    public ResponseEntity<ApiResponse<PlaceDiscoveryService.DiscoveryResult>> discoverPlaces(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String city,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) Double lat,
            @RequestParam(required = false) Double lng,
            @RequestParam(required = false) Double radius,
            @RequestParam(required = false, defaultValue = "false") boolean forceLive,
            @RequestParam(required = false, defaultValue = "25") int limit
    ) {
        // Validate coordinates: both must be supplied if either is present
        if (lat != null || lng != null) {
            if (lat == null || lng == null) {
                return ResponseEntity.badRequest()
                        .body(ApiResponse.error("BAD_REQUEST",
                                "Both latitude and longitude must be provided together."));
            }
            if (Double.isNaN(lat) || Double.isInfinite(lat) || lat < LAT_MIN || lat > LAT_MAX) {
                return ResponseEntity.badRequest()
                        .body(ApiResponse.error("BAD_REQUEST",
                                "Latitude must be between -90 and 90. Provided: " + lat));
            }
            if (Double.isNaN(lng) || Double.isInfinite(lng) || lng < LNG_MIN || lng > LNG_MAX) {
                return ResponseEntity.badRequest()
                        .body(ApiResponse.error("BAD_REQUEST",
                                "Longitude must be between -180 and 180. Provided: " + lng));
            }
        }

        // Validate radius when supplied
        if (radius != null) {
            if (Double.isNaN(radius) || Double.isInfinite(radius) || radius < RADIUS_MIN || radius > RADIUS_MAX) {
                return ResponseEntity.badRequest()
                        .body(ApiResponse.error("BAD_REQUEST",
                                "Radius must be between " + (int) RADIUS_MIN + " and " + (int) RADIUS_MAX
                                        + " meters. Provided: " + radius));
            }
        }

        PlaceDiscoveryService.DiscoveryResult result =
                placeDiscoveryService.discoverPlacesDetailed(q, city, category, lat, lng, radius, forceLive, limit);

        log.info("Place discovery: status={}, liveCount={}, fallbackCount={}, total={}",
                result.status(), result.liveCount(), result.fallbackCount(), result.places().size());

        return ResponseEntity.ok()
                .header("X-AccessMap-Discovery-Status", result.status().name())
                .body(ApiResponse.ok(result));
    }

    /**
     * Returns the standardized registry of supported place categories.
     */
    @GetMapping("/categories")
    public ResponseEntity<ApiResponse<List<PlaceDiscoveryService.CategoryMeta>>> getCategories() {
        return ResponseEntity.ok(ApiResponse.ok(placeDiscoveryService.getSupportedCategories()));
    }

    /**
     * Lists active venues with optional search query (name/address), category, city, state, and pagination.
     */
    @GetMapping
    public ResponseEntity<ApiResponse<Page<PlaceDto>>> getPlaces(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String name,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String city,
            @RequestParam(required = false) String state,
            @RequestParam(required = false) java.util.List<String> features,
            @PageableDefault(size = 20, sort = "name") Pageable pageable
    ) {
        String searchQuery = (q != null && !q.isBlank()) ? q : name;
        Page<PlaceDto> places = placeService.getPlaces(searchQuery, category, city, state, features, pageable);

        // Dynamic Discovery Fallback: If local database yields 0 results and location or query is specified,
        // trigger discovery to find and ingest real-world venues beyond initially seeded records.
        if (places.isEmpty() && (city != null || searchQuery != null)) {
            List<PlaceDto> discovered = placeDiscoveryService.discoverPlaces(searchQuery, city, category, false, pageable.getPageSize());
            if (!discovered.isEmpty()) {
                places = placeService.getPlaces(searchQuery, category, city, state, features, pageable);
                if (places.isEmpty()) {
                    places = new PageImpl<>(discovered, pageable, discovered.size());
                }
            }
        }

        return ResponseEntity.ok(ApiResponse.ok(places));
    }

    /**
     * Viewport Search: returns active places within a geographic bounding box.
     * Uses PostGIS ST_MakeEnvelope in production; Haversine in-memory fallback in dev/test.
     *
     * @param north  maximum latitude
     * @param south  minimum latitude
     * @param east   maximum longitude
     * @param west   minimum longitude
     * @param category optional category filter
     */
    @GetMapping("/viewport")
    public ResponseEntity<ApiResponse<Page<PlaceDto>>> getPlacesInViewport(
            @RequestParam double north,
            @RequestParam double south,
            @RequestParam double east,
            @RequestParam double west,
            @RequestParam(required = false) String category,
            @PageableDefault(size = 50) Pageable pageable
    ) {
        Page<PlaceDto> places = placeService.getPlacesInViewport(south, west, north, east, category, pageable);
        if (places.isEmpty()) {
            List<PlaceDto> discovered = placeDiscoveryService.discoverPlacesInViewport(south, west, north, east, category, pageable.getPageSize());
            if (!discovered.isEmpty()) {
                places = placeService.getPlacesInViewport(south, west, north, east, category, pageable);
                if (places.isEmpty()) {
                    places = new PageImpl<>(discovered, pageable, discovered.size());
                }
            }
        }
        return ResponseEntity.ok(ApiResponse.ok(places));
    }

    /**
     * PostGIS Spatial Search: Finds places within a radius in meters from GPS coordinates.
     *
     * @param lat          latitude (-90 to 90)
     * @param lng          longitude (-180 to 180)
     * @param radiusMeters radius buffer in meters (default: 5000m)
     * @param category     optional category filter (e.g. HOSPITAL, RESTAURANT)
     */
    @GetMapping("/nearby")
    public ResponseEntity<ApiResponse<Page<PlaceDto>>> getNearbyPlaces(
            @RequestParam double lat,
            @RequestParam double lng,
            @RequestParam(defaultValue = "5000") double radiusMeters,
            @RequestParam(required = false) String category,
            @PageableDefault(size = 20) Pageable pageable
    ) {
        Page<PlaceDto> nearby = placeService.getNearbyPlaces(lat, lng, radiusMeters, category, pageable);
        return ResponseEntity.ok(ApiResponse.ok(nearby));
    }

    /**
     * Retrieves full details for a specific venue by UUID.
     */
    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<PlaceDto>> getPlaceById(@PathVariable UUID id) {
        PlaceDto place = placeService.getPlaceById(id);
        return ResponseEntity.ok(ApiResponse.ok(place));
    }

    /**
     * Registers a new venue. Restricted to authorized administrators.
     */
    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<ApiResponse<PlaceDto>> createPlace(@Valid @RequestBody PlaceCreateRequest req) {
        PlaceDto created = placeService.createPlace(req);
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(created));
    }

    /**
     * Suggests a new venue from community reporting.
     * Accessible to authenticated users; venue is registered in pending/inactive state until moderated.
     */
    @PostMapping("/suggest")
    public ResponseEntity<ApiResponse<PlaceDto>> suggestPlace(
            @Valid @RequestBody PlaceCreateRequest req,
            @AuthenticationPrincipal User user) {
        PlaceDto created = placeService.suggestPlace(req, user);
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(created));
    }
}
