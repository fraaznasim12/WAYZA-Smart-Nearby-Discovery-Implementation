package com.accessmap.service;

import com.accessmap.dto.PlaceDto;
import com.accessmap.entity.AccessibilityFeature;
import com.accessmap.entity.FeatureStatus;
import com.accessmap.entity.FeatureType;
import com.accessmap.entity.Place;
import com.accessmap.provider.OsmAccessibilityAssertion;
import com.accessmap.provider.OsmPlace;
import com.accessmap.provider.PlaceDataProvider;
import com.accessmap.repository.AccessibilityFeatureRepository;
import com.accessmap.repository.PlaceRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.Point;
import org.locationtech.jts.geom.PrecisionModel;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Orchestrates dynamic place discovery across external providers (OpenStreetMap Overpass),
 * authoritative geographic directories (IndianLocationService), and the persistent local database.
 *
 * <h3>Key Guarantees</h3>
 * <ul>
 *   <li>Uses user-supplied coordinates directly when valid; falls back to administrative location directory.</li>
 *   <li>Distinguishes LIVE_RESULTS, LOCAL_FALLBACK, NO_RESULTS, and PROVIDER_UNAVAILABLE explicitly.</li>
 *   <li>Prevents seeded venues from blocking category-specific external discovery.</li>
 *   <li>Preserves Four-State Model: missing upstream tags remain UNKNOWN (Not Audited).</li>
 *   <li>Deduplicates external venues reliably via externalSourceId without fabricating synthetic records.</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class PlaceDiscoveryService {

    /**
     * Enumerates the outcome status of a place discovery operation.
     */
    public enum DiscoveryStatus {
        LIVE_RESULTS,
        LOCAL_FALLBACK,
        NO_RESULTS,
        PROVIDER_UNAVAILABLE
    }

    /**
     * Structured result encapsulating discovered venues and discovery provenance.
     */
    public record DiscoveryResult(
            List<PlaceDto> places,
            DiscoveryStatus status,
            String statusMessage,
            int liveCount,
            int fallbackCount,
            boolean providerAvailable
    ) {}

    private static final int SUFFICIENT_LOCAL_RESULTS_MIN = 5;
    private static final int BROAD_DISCOVERY_LOCAL_RESULTS_MIN = 10;
    private static final int LOCAL_FRESHNESS_DAYS = 30;

    private final PlaceDataProvider placeDataProvider;
    private final IndianLocationService indianLocationService;
    private final PlaceRepository placeRepository;
    private final AccessibilityFeatureRepository featureRepository;
    private final PlaceService placeService;
    private final GeometryFactory geometryFactory = new GeometryFactory(new PrecisionModel(), 4326);

    /**
     * Discovers places dynamically by query or city, with optional category filter.
     * Preserves backward compatibility with existing 5-argument callers.
     *
     * @param query       Free-text query (e.g. "Hospitals in Patna", "Clinics in Jamshedpur")
     * @param city        Explicit city name if known (e.g. "Patna", "New Delhi", "Mumbai")
     * @param category    Standard category code (e.g. "HOSPITAL", "CLINIC") or null/ALL
     * @param forceLive   Whether to prioritize live upstream retrieval over local database records
     * @param limit       Maximum records to discover and return
     * @return List of normalized {@link PlaceDto} items
     */
    @Transactional
    public List<PlaceDto> discoverPlaces(String query, String city, String category, boolean forceLive, int limit) {
        return discoverPlaces(query, city, category, null, null, null, forceLive, limit);
    }

    /**
     * Discovers places dynamically with explicit user-selected coordinates and search radius.
     *
     * @param query        Free-text query or venue name
     * @param city         Explicit city name if known
     * @param category     Standard category code or null/ALL
     * @param lat          User-selected center latitude (WGS84)
     * @param lng          User-selected center longitude (WGS84)
     * @param radiusMeters Search radius in meters (50m to 50,000m; defaults to 15,000m)
     * @param forceLive    Whether to force live upstream retrieval
     * @param limit        Maximum records to return
     * @return List of normalized {@link PlaceDto} items
     */
    @Transactional
    public List<PlaceDto> discoverPlaces(String query, String city, String category,
                                         Double lat, Double lng, Double radiusMeters,
                                         boolean forceLive, int limit) {
        return discoverPlacesDetailed(query, city, category, lat, lng, radiusMeters, forceLive, limit).places();
    }

    /**
     * Executes structured dynamic place discovery, providing rich metadata distinguishing
     * live provider discovery, local database fallback, and provider unavailability.
     */
    @Transactional
    public DiscoveryResult discoverPlacesDetailed(String query, String city, String category,
                                                  Double lat, Double lng, Double radiusMeters,
                                                  boolean forceLive, int limit) {
        int maxResults = limit > 0 ? Math.min(limit, 50) : 25;
        double searchRadius = (radiusMeters != null && radiusMeters >= 50.0 && radiusMeters <= 50_000.0)
                ? radiusMeters : 15_000.0;

        String resolvedCity = city;
        Double centerLat = null;
        Double centerLng = null;
        String stateName = null;
        boolean explicitCoordinatesProvided = false;

        // 1. Validate explicit user-selected coordinates (if provided)
        if (lat != null && lng != null) {
            if (isValidCoordinate(lat, lng)) {
                centerLat = lat;
                centerLng = lng;
                explicitCoordinatesProvided = true;
            } else {
                log.warn("Invalid coordinates provided: lat={}, lng={}. Falling back to administrative directory.", lat, lng);
            }
        }

        // 2. Resolve location text via authoritative IndianLocationService if coordinates not explicitly supplied
        if (centerLat == null && resolvedCity != null && !resolvedCity.isBlank()) {
            var locOpt = indianLocationService.resolveLocationFromText(resolvedCity);
            if (locOpt.isPresent()) {
                var loc = locOpt.get();
                centerLat = loc.latitude();
                centerLng = loc.longitude();
                stateName = loc.stateName();
                if (loc.cityName() != null) resolvedCity = loc.cityName();
            }
        }

        if (centerLat == null && query != null && !query.isBlank()) {
            var locOpt = indianLocationService.resolveLocationFromText(query);
            if (locOpt.isPresent()) {
                var loc = locOpt.get();
                centerLat = loc.latitude();
                centerLng = loc.longitude();
                stateName = loc.stateName();
                if (loc.cityName() != null) resolvedCity = loc.cityName();
            }
        }

        // 3. Resolve Category
        String resolvedCategory = category;
        if ((resolvedCategory == null || resolvedCategory.isBlank() || resolvedCategory.equalsIgnoreCase("ALL"))
                && query != null && !query.isBlank()) {
            resolvedCategory = extractCategoryFromText(query);
        }

        List<String> categories = (resolvedCategory != null && !resolvedCategory.isBlank() && !resolvedCategory.equalsIgnoreCase("ALL"))
                ? List.of(resolvedCategory.trim().toUpperCase())
                : List.of();

        // 4. Retrieve local database records matching this specific category and location
        // Prefer spatial radius matching when explicit coordinates were provided so geographic coverage is exact.
        List<PlaceDto> localMatching = List.of();
        if (explicitCoordinatesProvided) {
            localMatching = placeService.getNearbyPlaces(centerLat, centerLng, searchRadius, resolvedCategory, PageRequest.of(0, maxResults)).getContent();
        } else if (resolvedCity != null && !resolvedCity.isBlank()) {
            localMatching = placeService.getPlaces(null, resolvedCategory, resolvedCity, PageRequest.of(0, maxResults)).getContent();
        } else if (centerLat != null && centerLng != null) {
            localMatching = placeService.getNearbyPlaces(centerLat, centerLng, searchRadius, resolvedCategory, PageRequest.of(0, maxResults)).getContent();
        }

        // 5. Local-first short-circuit BEFORE any external availability probe when forceLive=false
        // and local database already has sufficient, fresh, category-matched, non-demo coverage.
        if (!forceLive && hasSufficientFreshLocalResults(localMatching, resolvedCategory, maxResults)) {
            log.info("Serving {} fresh local records for category='{}' without external availability probe (forceLive=false).",
                    localMatching.size(), resolvedCategory);
            return new DiscoveryResult(localMatching, DiscoveryStatus.LOCAL_FALLBACK,
                    "Serving " + localMatching.size() + " fresh local database records.",
                    0, localMatching.size(), true);
        }

        // 6. Check Provider Availability
        boolean providerAvailable = false;
        try {
            providerAvailable = placeDataProvider != null && placeDataProvider.isAvailable();
        } catch (Exception e) {
            log.warn("Provider availability check threw exception: {}", e.getMessage());
        }

        if (!providerAvailable) {
            if (!localMatching.isEmpty()) {
                log.info("PlaceDataProvider unavailable. Serving {} local records as fallback.", localMatching.size());
                return new DiscoveryResult(localMatching, DiscoveryStatus.LOCAL_FALLBACK,
                        "External data provider unavailable. Serving local database records.", 0, localMatching.size(), false);
            }
            log.warn("PlaceDataProvider unavailable and no local matching records found.");
            return new DiscoveryResult(List.of(), DiscoveryStatus.PROVIDER_UNAVAILABLE,
                    "External data provider unavailable and no local matching records found.", 0, 0, false);
        }

        // 6. Execute External Provider Discovery
        List<OsmPlace> discovered = List.of();
        if (centerLat != null && centerLng != null) {
            try {
                log.info("Executing live OSM place discovery for city='{}' at ({}, {}) radius={}m for categories={}",
                        resolvedCity, centerLat, centerLng, searchRadius, categories);
                discovered = placeDataProvider.searchByPointAndRadius(centerLat, centerLng, searchRadius, categories);
            } catch (Exception e) {
                log.warn("External provider query threw exception: {}", e.getMessage());
                if (!localMatching.isEmpty()) {
                    return new DiscoveryResult(localMatching, DiscoveryStatus.LOCAL_FALLBACK,
                            "External provider query failed: " + e.getMessage() + ". Serving local database fallback.", 0, localMatching.size(), false);
                }
                return new DiscoveryResult(List.of(), DiscoveryStatus.PROVIDER_UNAVAILABLE,
                        "External provider query failed: " + e.getMessage(), 0, 0, false);
            }
        }

        // 7. Handle Discovery Results
        if (discovered.isEmpty()) {
            if (!localMatching.isEmpty()) {
                log.info("External provider returned 0 places. Serving {} local database records.", localMatching.size());
                return new DiscoveryResult(localMatching, DiscoveryStatus.LOCAL_FALLBACK,
                        "External provider returned 0 places for this criteria. Serving local database records.", 0, localMatching.size(), true);
            }
            return new DiscoveryResult(List.of(), DiscoveryStatus.NO_RESULTS,
                    "No places found matching criteria locally or via external provider.", 0, 0, true);
        }

        // 8. Ingest / Upsert discovered venues into persistent local database
        List<PlaceDto> upserted = new ArrayList<>();
        Set<String> seenExternalIds = new HashSet<>();
        Set<String> seenNames = new HashSet<>();

        for (OsmPlace osm : discovered) {
            try {
                Place place = upsertOsmPlace(osm, resolvedCity, stateName);
                if (place != null) {
                    Double dist = (centerLat != null && centerLng != null)
                            ? calculateHaversineDistance(centerLat, centerLng, place.getLatitude(), place.getLongitude())
                            : null;
                    PlaceDto dto = placeService.toDto(place, dist);
                    upserted.add(dto);
                    if (osm.externalId() != null) seenExternalIds.add(osm.externalId());
                    seenNames.add(place.getName().toLowerCase().trim());
                }
            } catch (Exception e) {
                log.warn("Failed to ingest OSM place '{}' ({}): {}", osm.name(), osm.externalId(), e.getMessage());
            }
            if (upserted.size() >= maxResults) break;
        }

        // 9. Combine with local records if space remains, avoiding duplicate entries
        List<PlaceDto> combined = new ArrayList<>(upserted);
        int localAdded = 0;
        for (PlaceDto local : localMatching) {
            if (combined.size() >= maxResults) break;
            boolean alreadyPresent = (local.externalSourceId() != null && seenExternalIds.contains(local.externalSourceId()))
                    || seenNames.contains(local.name().toLowerCase().trim());
            if (!alreadyPresent) {
                combined.add(local);
                localAdded++;
            }
        }

        log.info("Discovery complete: {} live discovered, {} local records combined. Total: {}",
                upserted.size(), localAdded, combined.size());

        return new DiscoveryResult(combined, DiscoveryStatus.LIVE_RESULTS,
                "Discovered " + upserted.size() + " places dynamically from OpenStreetMap.",
                upserted.size(), localAdded, true);
    }

    /**
     * Discovers places dynamically within a geographic viewport (bounding box).
     */
    @Transactional
    public List<PlaceDto> discoverPlacesInViewport(
            double south, double west, double north, double east,
            String category, int limit) {

        int maxResults = limit > 0 ? Math.min(limit, 50) : 25;
        List<String> categories = (category != null && !category.isBlank() && !category.equalsIgnoreCase("ALL"))
                ? List.of(category.trim().toUpperCase())
                : List.of();

        List<OsmPlace> discovered = List.of();
        try {
            if (placeDataProvider != null && placeDataProvider.isAvailable()) {
                log.info("Executing viewport discovery for bbox [{},{},{},{}] categories={}", south, west, north, east, categories);
                discovered = placeDataProvider.searchByBoundingBox(south, west, north, east, categories);
            }
        } catch (Exception e) {
            log.warn("Viewport discovery provider failed: {}", e.getMessage());
        }

        if (!discovered.isEmpty()) {
            List<PlaceDto> ingested = new ArrayList<>();
            for (OsmPlace osm : discovered) {
                try {
                    Place place = upsertOsmPlace(osm, null, null);
                    if (place != null) {
                        ingested.add(placeService.toDto(place, null));
                    }
                } catch (Exception e) {
                    log.warn("Failed to ingest OSM viewport place {}: {}", osm.name(), e.getMessage());
                }
                if (ingested.size() >= maxResults) break;
            }
            return ingested;
        }

        // Fallback to local viewport records
        return placeService.getPlacesInViewport(south, west, north, east, category, PageRequest.of(0, maxResults)).getContent();
    }

    /**
     * Upserts an authentic OSM venue into the local database, preserving source provenance
     * and initializing features according to the Four-State Model.
     */
    private Place upsertOsmPlace(OsmPlace osm, String fallbackCity, String fallbackState) {
        if (osm == null || osm.name() == null || osm.name().isBlank()) return null;

        Optional<Place> existingOpt = placeRepository.findByExternalSourceId(osm.externalId());

        String city = osm.city() != null ? osm.city() : fallbackCity;
        String state = osm.state() != null ? osm.state() : fallbackState;
        Point point = geometryFactory.createPoint(new Coordinate(osm.longitude(), osm.latitude()));

        Place place;
        boolean isNew = false;

        if (existingOpt.isPresent()) {
            place = existingOpt.get();
            // Update attributes if richer data available from fresh upstream snapshot
            if (osm.address() != null && !osm.address().isBlank()) place.setAddress(osm.address());
            if (city != null) place.setCity(city);
            if (state != null) place.setState(state);
            if (osm.phone() != null) place.setPhone(osm.phone());
            if (osm.website() != null) place.setWebsite(osm.website());
            place.setLastImportedAt(OffsetDateTime.now());
        } else {
            isNew = true;
            place = Place.builder()
                    .name(osm.name().trim())
                    .description(osm.description())
                    .category(osm.category())
                    .address(osm.address() != null ? osm.address() : (city != null ? city : "India"))
                    .city(city != null ? city : "Unknown")
                    .state(state)
                    .postalCode(osm.postalCode())
                    .country(osm.country() != null ? osm.country() : "India")
                    .geom(point)
                    .sourceName("OPEN_STREET_MAP")
                    .externalSourceId(osm.externalId())
                    .phone(osm.phone())
                    .website(osm.website())
                    .isActive(true)
                    .lastImportedAt(OffsetDateTime.now())
                    .features(new ArrayList<>())
                    .build();
        }

        Place saved = placeRepository.save(place);

        // Populate / sync accessibility features (Four-State Model)
        Map<FeatureType, OsmAccessibilityAssertion> assertions = osm.accessibilityAssertions() != null
                ? osm.accessibilityAssertions().stream().collect(Collectors.toMap(OsmAccessibilityAssertion::featureType, a -> a, (a1, a2) -> a1))
                : Map.of();

        if (isNew) {
            List<AccessibilityFeature> features = new ArrayList<>();
            for (FeatureType type : FeatureType.values()) {
                OsmAccessibilityAssertion assertion = assertions.get(type);

                FeatureStatus status = assertion != null ? assertion.status() : FeatureStatus.UNKNOWN;
                String notes = assertion != null ? assertion.notes() : null;

                features.add(AccessibilityFeature.builder()
                        .place(saved)
                        .featureType(type)
                        .status(status)
                        .notes(notes)
                        .lastVerifiedAt(null) // Source assertion; NOT an official AccessMap verified audit timestamp
                        .build());
            }
            featureRepository.saveAll(features);
            saved.setFeatures(features);
        }

        return saved;
    }

    private boolean isValidCoordinate(Double lat, Double lng) {
        return lat != null && lng != null
                && !Double.isNaN(lat) && !Double.isNaN(lng)
                && lat >= -90.0 && lat <= 90.0
                && lng >= -180.0 && lng <= 180.0
                && !(Math.abs(lat) < 0.0001 && Math.abs(lng) < 0.0001);
    }

    private double calculateHaversineDistance(double lat1, double lon1, double lat2, double lon2) {
        final double R = 6371000.0; // Earth radius in meters
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2.0) * Math.sin(dLat / 2.0)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2.0) * Math.sin(dLon / 2.0);
        double c = 2.0 * Math.atan2(Math.sqrt(a), Math.sqrt(1.0 - a));
        return Math.round(R * c * 10.0) / 10.0;
    }

    private String extractCategoryFromText(String text) {
        String lower = text.toLowerCase();
        if (lower.contains("hospital") || lower.contains("अस्पताल") || lower.contains("aspataal")) return "HOSPITAL";
        if (lower.contains("clinic") || lower.contains("क्लीनिक") || lower.contains("dispensary")) return "CLINIC";
        if (lower.contains("doctor") || lower.contains("डॉक्टर") || lower.contains("physician")) return "DOCTORS";
        if (lower.contains("pharmacy") || lower.contains("chemist") || lower.contains("दवाखाना") || lower.contains("medical store") || lower.contains("दवाई")) return "PHARMACY";
        if (lower.contains("diagnostic") || lower.contains("pathology") || lower.contains("lab") || lower.contains("जांच") || lower.contains("लैब")) return "DIAGNOSTIC_CENTRE";
        if (lower.contains("health centre") || lower.contains("medical centre") || lower.contains("स्वास्थ्य केंद्र")) return "MEDICAL_CENTRE";
        if (lower.contains("school") || lower.contains("स्कूल") || lower.contains("vidyalaya") || lower.contains("विद्यालय")) return "SCHOOL";
        if (lower.contains("college") || lower.contains("कॉलेज") || lower.contains("mahavidyalaya")) return "COLLEGE";
        if (lower.contains("university") || lower.contains("विश्वविद्यालय")) return "UNIVERSITY";
        if (lower.contains("library") || lower.contains("पुस्तकालय") || lower.contains("pustakalaya")) return "LIBRARY";
        if (lower.contains("railway") || lower.contains("train") || lower.contains("ट्रेन") || lower.contains("रेलवे")) return "RAILWAY_STATION";
        if (lower.contains("metro") || lower.contains("मेट्रो") || lower.contains("subway")) return "METRO_STATION";
        if (lower.contains("bus stand") || lower.contains("bus station") || lower.contains("bus terminal") || lower.contains("बस स्टैंड") || lower.contains("बस अड्डा")) return "BUS_STATION";
        if (lower.contains("airport") || lower.contains("हवाई अड्डा") || lower.contains("aerodrome")) return "AIRPORT";
        if (lower.contains("toilet") || lower.contains("washroom") || lower.contains("restroom") || lower.contains("शौचालय") || lower.contains("टॉयलेट")) return "PUBLIC_TOILET";
        if (lower.contains("restaurant") || lower.contains("रेस्टोरेंट") || lower.contains("dhaba") || lower.contains("ढाबा") || lower.contains("dining")) return "RESTAURANT";
        if (lower.contains("cafe") || lower.contains("coffee") || lower.contains("कैफे") || lower.contains("bakery")) return "CAFE";
        if (lower.contains("hotel") || lower.contains("होटल") || lower.contains("lodge") || lower.contains("resort") || lower.contains("लॉज")) return "HOTEL";
        if (lower.contains("mall") || lower.contains("shopping") || lower.contains("मॉल")) return "SHOPPING_MALL";
        if (lower.contains("supermarket") || lower.contains("grocery") || lower.contains("सुपरमार्केट")) return "SUPERMARKET";
        if (lower.contains("market") || lower.contains("bazaar") || lower.contains("mandi") || lower.contains("बाज़ार") || lower.contains("मंडी")) return "MARKET";
        if (lower.contains("bank") || lower.contains("बैंक")) return "BANK";
        if (lower.contains("atm") || lower.contains("एटीएम") || lower.contains("cash")) return "ATM";
        if (lower.contains("park") || lower.contains("पार्क") || lower.contains("garden") || lower.contains("udyan") || lower.contains("उद्यान")) return "PARK";
        if (lower.contains("government") || lower.contains("municipal") || lower.contains("collectorate") || lower.contains("tehsil") || lower.contains("कचहरी") || lower.contains("सरकारी")) return "PUBLIC_OFFICE";
        if (lower.contains("community centre") || lower.contains("सामुदायिक")) return "COMMUNITY_CENTRE";
        if (lower.contains("parking") || lower.contains("पार्किंग")) return "PARKING";
        if (lower.contains("museum") || lower.contains("संग्रहालय") || lower.contains("gallery")) return "MUSEUM";
        if (lower.contains("attraction") || lower.contains("monument") || lower.contains("पर्यटन") || lower.contains("sight")) return "ATTRACTION";
        return null;
    }

    /**
     * Complete category registry describing all supported place types.
     */
    public record CategoryMeta(String code, String displayName, String group, String icon) {}

    public List<CategoryMeta> getSupportedCategories() {
        return List.of(
                // Healthcare (6)
                new CategoryMeta("HOSPITAL", "Hospitals", "HEALTHCARE", "Hospital"),
                new CategoryMeta("CLINIC", "Clinics & Polyclinics", "HEALTHCARE", "Stethoscope"),
                new CategoryMeta("DOCTORS", "Doctors & Consultations", "HEALTHCARE", "UserCheck"),
                new CategoryMeta("PHARMACY", "Pharmacies & Medical Stores", "HEALTHCARE", "Pill"),
                new CategoryMeta("DIAGNOSTIC_CENTRE", "Diagnostic & Pathology Labs", "HEALTHCARE", "Activity"),
                new CategoryMeta("MEDICAL_CENTRE", "Community Health Centres", "HEALTHCARE", "HeartPulse"),

                // Education (4)
                new CategoryMeta("SCHOOL", "Schools", "EDUCATION", "School"),
                new CategoryMeta("COLLEGE", "Colleges & Institutes", "EDUCATION", "GraduationCap"),
                new CategoryMeta("UNIVERSITY", "Universities", "EDUCATION", "BookOpen"),
                new CategoryMeta("LIBRARY", "Public Libraries", "EDUCATION", "Library"),

                // Transit & Public Infrastructure (8)
                new CategoryMeta("RAILWAY_STATION", "Railway Stations", "PUBLIC", "Train"),
                new CategoryMeta("METRO_STATION", "Metro Stations", "PUBLIC", "Subway"),
                new CategoryMeta("BUS_STATION", "Bus Terminals & Stands", "PUBLIC", "Bus"),
                new CategoryMeta("AIRPORT", "Airports & Aviation Terminals", "PUBLIC", "Plane"),
                new CategoryMeta("PUBLIC_TOILET", "Public Toilets & Restrooms", "PUBLIC", "Bath"),
                new CategoryMeta("PUBLIC_OFFICE", "Government & Municipal Offices", "PUBLIC", "Landmark"),
                new CategoryMeta("COMMUNITY_CENTRE", "Community Centres", "PUBLIC", "Building2"),
                new CategoryMeta("PARK", "Parks & Public Gardens", "PUBLIC", "Trees"),

                // Commercial & Services (9)
                new CategoryMeta("RESTAURANT", "Restaurants & Dining", "COMMERCIAL", "Utensils"),
                new CategoryMeta("CAFE", "Cafes & Bakeries", "COMMERCIAL", "Coffee"),
                new CategoryMeta("HOTEL", "Hotels & Lodging", "COMMERCIAL", "Bed"),
                new CategoryMeta("SHOPPING_MALL", "Shopping Malls", "COMMERCIAL", "Store"),
                new CategoryMeta("SUPERMARKET", "Supermarkets & Groceries", "COMMERCIAL", "ShoppingBag"),
                new CategoryMeta("MARKET", "Markets & Bazaars", "COMMERCIAL", "Store"),
                new CategoryMeta("BANK", "Banks", "COMMERCIAL", "Building"),
                new CategoryMeta("ATM", "ATMs & Cash Dispensers", "COMMERCIAL", "CreditCard"),
                new CategoryMeta("PARKING", "Parking Facilities", "COMMERCIAL", "Car"),

                // Culture & Tourism (2)
                new CategoryMeta("MUSEUM", "Museums & Art Galleries", "PUBLIC", "Landmark"),
                new CategoryMeta("ATTRACTION", "Tourist Attractions & Monuments", "PUBLIC", "Sparkles")
        );
    }

    /**
     * Evaluates whether local database results are sufficient, fresh, non-demo, and category-matched
     * to satisfy a {@code forceLive=false} discovery request without calling the external provider.
     */
    boolean hasSufficientFreshLocalResults(List<PlaceDto> localMatching, String resolvedCategory, int maxResults) {
        if (localMatching == null || localMatching.isEmpty()) {
            return false;
        }

        OffsetDateTime freshnessCutoff = OffsetDateTime.now().minusDays(LOCAL_FRESHNESS_DAYS);
        boolean hasSpecificCategory = resolvedCategory != null && !resolvedCategory.isBlank();

        List<PlaceDto> freshMatching = localMatching.stream()
                .filter(p -> !p.isDemo())
                .filter(p -> !hasSpecificCategory || resolvedCategory.equalsIgnoreCase(p.category()))
                .filter(p -> {
                    OffsetDateTime ref = p.lastImportedAt() != null
                            ? p.lastImportedAt()
                            : (p.updatedAt() != null ? p.updatedAt() : p.createdAt());
                    return ref != null && !ref.isBefore(freshnessCutoff);
                })
                .toList();

        int requiredCount = Math.min(maxResults, SUFFICIENT_LOCAL_RESULTS_MIN);
        if (freshMatching.size() < requiredCount) {
            return false;
        }

        if (!hasSpecificCategory) {
            long distinctCategories = freshMatching.stream()
                    .map(PlaceDto::category)
                    .filter(Objects::nonNull)
                    .distinct()
                    .count();
            int broadMin = Math.min(maxResults, BROAD_DISCOVERY_LOCAL_RESULTS_MIN);
            return distinctCategories >= 2 || freshMatching.size() >= broadMin;
        }

        return true;
    }
}
