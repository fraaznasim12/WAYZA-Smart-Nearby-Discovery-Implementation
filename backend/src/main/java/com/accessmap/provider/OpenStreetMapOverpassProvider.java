package com.accessmap.provider;

import com.accessmap.entity.FeatureStatus;
import com.accessmap.entity.FeatureType;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * {@link PlaceDataProvider} implementation backed by the OpenStreetMap Overpass API.
 *
 * <h3>Design Guarantees</h3>
 * <ul>
 *   <li>All exceptions are caught; callers always receive a (possibly empty) list.</li>
 *   <li>Requests include a proper {@code User-Agent} header per OSM usage policy.</li>
 *   <li>Rate limiting enforces a configurable minimum delay between requests.</li>
 *   <li>Results are cached in-memory with a configurable TTL to avoid redundant round-trips.</li>
 *   <li>Retries with exponential backoff on transient failures.</li>
 *   <li>Respects upstream 429 and Retry-After headers without hammering.</li>
 *   <li>Preserves raw tags and parses explicit accessibility assertions without elevating them to official audits.</li>
 * </ul>
 */
@Component
@Slf4j
public class OpenStreetMapOverpassProvider implements PlaceDataProvider {

    @Value("${accessmap.osm.overpass-endpoint:https://overpass-api.de/api/interpreter}")
    private String overpassEndpoint;

    @Value("${accessmap.osm.fallback-endpoints:}")
    private List<String> fallbackEndpoints = List.of();

    @Value("${accessmap.osm.enabled:true}")
    private boolean osmEnabled = true;

    @Value("${accessmap.osm.timeout-seconds:15}")
    private int timeoutSeconds = 15;

    @Value("${accessmap.osm.rate-limit-ms:1000}")
    private long rateLimitMs = 1000;

    @Value("${accessmap.osm.cache-ttl-minutes:15}")
    private long cacheTtlMinutes = 15;

    @Value("${accessmap.osm.max-retries:2}")
    private int maxRetries = 2;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    private final Map<String, CacheEntry> cache = new ConcurrentHashMap<>();
    private volatile long lastRequestTimestamp = 0L;
    private volatile long retryAfterUntilTimestamp = 0L;

    void setHttpClient(HttpClient httpClient) {
        if (httpClient != null) {
            this.httpClient = httpClient;
        }
    }

    void setEndpoints(String primaryEndpoint, List<String> fallbackEndpoints) {
        this.overpassEndpoint = primaryEndpoint;
        this.fallbackEndpoints = fallbackEndpoints != null ? fallbackEndpoints : List.of();
    }

    void setRetryAndRateLimitConfig(int maxRetries, long rateLimitMs, int timeoutSeconds) {
        this.maxRetries = maxRetries;
        this.rateLimitMs = rateLimitMs;
        this.timeoutSeconds = timeoutSeconds;
    }

    long getRetryAfterUntilTimestamp() {
        return retryAfterUntilTimestamp;
    }

    void resetRateLimitState() {
        this.lastRequestTimestamp = 0L;
        this.retryAfterUntilTimestamp = 0L;
        this.cache.clear();
    }

    List<String> getConfiguredEndpoints() {
        LinkedHashSet<String> endpoints = new LinkedHashSet<>();
        if (overpassEndpoint != null && !overpassEndpoint.isBlank()) {
            endpoints.add(overpassEndpoint.trim());
        }
        if (fallbackEndpoints != null) {
            for (String ep : fallbackEndpoints) {
                if (ep != null && !ep.isBlank()) {
                    endpoints.add(ep.trim());
                }
            }
        }
        return List.copyOf(endpoints);
    }

    // -------------------------------------------------------------------------
    // Category Mappings
    // -------------------------------------------------------------------------

    private static final Map<String, String> AMENITY_TO_CATEGORY = Map.ofEntries(
            Map.entry("hospital", "HOSPITAL"),
            Map.entry("clinic", "CLINIC"),
            Map.entry("doctors", "DOCTORS"),
            Map.entry("pharmacy", "PHARMACY"),
            Map.entry("medical_centre", "MEDICAL_CENTRE"),
            Map.entry("diagnostics_centre", "DIAGNOSTIC_CENTRE"),
            Map.entry("college", "COLLEGE"),
            Map.entry("university", "UNIVERSITY"),
            Map.entry("school", "SCHOOL"),
            Map.entry("library", "LIBRARY"),
            Map.entry("bus_station", "BUS_STATION"),
            Map.entry("toilets", "PUBLIC_TOILET"),
            Map.entry("restaurant", "RESTAURANT"),
            Map.entry("cafe", "CAFE"),
            Map.entry("fast_food", "RESTAURANT"),
            Map.entry("food_court", "RESTAURANT"),
            Map.entry("hotel", "HOTEL"),
            Map.entry("bank", "BANK"),
            Map.entry("atm", "ATM"),
            Map.entry("parking", "PARKING"),
            Map.entry("marketplace", "MARKET"),
            Map.entry("townhall", "PUBLIC_OFFICE"),
            Map.entry("courthouse", "PUBLIC_OFFICE"),
            Map.entry("post_office", "PUBLIC_OFFICE"),
            Map.entry("government", "PUBLIC_OFFICE"),
            Map.entry("government_office", "PUBLIC_OFFICE"),
            Map.entry("community_centre", "COMMUNITY_CENTRE"),
            Map.entry("social_centre", "COMMUNITY_CENTRE"),
            Map.entry("public_building", "PUBLIC_BUILDING"),
            Map.entry("supermarket", "SUPERMARKET")
    );

    private static final Map<String, String> TOURISM_TO_CATEGORY = Map.of(
            "hotel", "HOTEL",
            "hostel", "HOTEL",
            "guest_house", "HOTEL",
            "motel", "HOTEL",
            "museum", "MUSEUM",
            "gallery", "MUSEUM",
            "attraction", "ATTRACTION",
            "artwork", "ATTRACTION",
            "viewpoint", "ATTRACTION"
    );

    private static final Map<String, String> SHOP_TO_CATEGORY = Map.of(
            "mall", "SHOPPING_MALL",
            "department_store", "SHOPPING_MALL",
            "supermarket", "SUPERMARKET",
            "chemist", "PHARMACY",
            "market", "MARKET"
    );

    private static final Map<String, String> LEISURE_TO_CATEGORY = Map.of(
            "park", "PARK",
            "garden", "PARK"
    );

    /**
     * OSM railway tag values → AccessMap category.
     * metro/subway stations are resolved separately via {@code subway=yes} or {@code station=subway} check.
     */
    private static final Map<String, String> RAILWAY_TO_CATEGORY = Map.of(
            "station", "RAILWAY_STATION",
            "halt", "RAILWAY_STATION",
            "tram_stop", "METRO_STATION"
    );

    private static final Map<String, String> AEROWAY_TO_CATEGORY = Map.of(
            "terminal", "AIRPORT",
            "aerodrome", "AIRPORT"
    );

    private static final Map<String, String> HEALTHCARE_TO_CATEGORY = Map.of(
            "centre", "MEDICAL_CENTRE",
            "hospital", "HOSPITAL",
            "clinic", "CLINIC",
            "doctor", "DOCTORS",
            "pharmacy", "PHARMACY",
            "laboratory", "DIAGNOSTIC_CENTRE"
    );

    @Override
    public String getProviderName() {
        return "OpenStreetMap Overpass API";
    }

    @Override
    public boolean isAvailable() {
        if (!osmEnabled) return false;
        if (System.currentTimeMillis() < retryAfterUntilTimestamp) return false;

        for (String endpoint : getConfiguredEndpoints()) {
            try {
                HttpRequest req = HttpRequest.newBuilder()
                        .uri(URI.create(endpoint + "?data=[out:json];out%200;"))
                        .timeout(Duration.ofSeconds(5))
                        .header("User-Agent", "AccessMap-Platform/2.0 (contact@accessmap.local)")
                        .GET()
                        .build();
                HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
                if (resp.statusCode() == 429) {
                    applyRateLimitBackoff(resp);
                    return false;
                }
                if (resp.statusCode() == 200) {
                    return true;
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            } catch (Exception e) {
                log.debug("OSM Overpass availability check failed for {}: {}", endpoint, e.getMessage());
            }
        }
        return false;
    }

    @Override
    public List<OsmPlace> searchByBoundingBox(
            double south, double west, double north, double east,
            List<String> categories) {

        if (!osmEnabled) {
            log.info("OSM provider is disabled (accessmap.osm.enabled=false). Returning empty list.");
            return List.of();
        }

        String cacheKey = buildCacheKey(south, west, north, east, categories);
        CacheEntry cached = cache.get(cacheKey);
        if (cached != null && !cached.isExpired(cacheTtlMinutes)) {
            log.debug("OSM cache hit for key: {}", cacheKey);
            return cached.results();
        }

        if (System.currentTimeMillis() < retryAfterUntilTimestamp) {
            log.warn("OSM Overpass temporarily suspended due to previous HTTP 429 Rate Limit. Skipping upstream call.");
            return List.of();
        }

        String query = buildOverpassQuery(south, west, north, east, categories);
        List<OsmPlace> results = executeWithFailover(query);

        if (!results.isEmpty()) {
            cache.put(cacheKey, new CacheEntry(System.currentTimeMillis(), results));
        }
        log.info("OSM Overpass returned {} places for bbox [{},{},{},{}]", results.size(), south, west, north, east);
        return results;
    }

    private record EndpointAttemptResult(List<OsmPlace> places, boolean succeeded, boolean rateLimited) {}

    private List<OsmPlace> executeWithFailover(String query) {
        List<String> endpoints = getConfiguredEndpoints();
        for (int i = 0; i < endpoints.size(); i++) {
            String endpoint = endpoints.get(i);
            EndpointAttemptResult result = executeWithRetryOnEndpoint(endpoint, query, 0);
            if (result.rateLimited()) {
                // Respect HTTP 429 globally: never rotate mirrors to bypass rate limits.
                return List.of();
            }
            if (result.succeeded()) {
                return result.places();
            }
            if (i < endpoints.size() - 1) {
                log.warn("OSM Overpass endpoint {} failed; failing over to next configured endpoint.", endpoint);
            }
        }
        return List.of();
    }

    private EndpointAttemptResult executeWithRetryOnEndpoint(String endpoint, String query, int attempt) {
        if (System.currentTimeMillis() < retryAfterUntilTimestamp) {
            return new EndpointAttemptResult(List.of(), false, true);
        }
        enforceRateLimit();

        try {
            String encodedQuery = URLEncoder.encode(query, StandardCharsets.UTF_8);
            String url = endpoint + "?data=" + encodedQuery;

            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(timeoutSeconds))
                    .header("User-Agent", "AccessMap-Platform/2.0 (contact@accessmap.local)")
                    .header("Accept", "application/json")
                    .GET()
                    .build();

            lastRequestTimestamp = System.currentTimeMillis();
            HttpResponse<String> response = httpClient.send(req, HttpResponse.BodyHandlers.ofString());

            if (response.statusCode() == 429) {
                applyRateLimitBackoff(response);
                return new EndpointAttemptResult(List.of(), false, true);
            }

            if (response.statusCode() != 200) {
                String body = response.body() != null ? response.body() : "";
                log.warn("OSM Overpass ({}) returned HTTP {}: {}", endpoint, response.statusCode(),
                        body.length() > 200 ? body.substring(0, 200) : body);
                return retryOrFailEndpoint(endpoint, query, attempt, "HTTP " + response.statusCode());
            }

            return new EndpointAttemptResult(parseOverpassResponse(response.body()), true, false);

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("OSM Overpass request interrupted on attempt {} ({}): {}", attempt, endpoint, e.getMessage());
            return new EndpointAttemptResult(List.of(), false, false);
        } catch (Exception e) {
            log.warn("OSM Overpass request failed on attempt {} ({}): {}", attempt, endpoint, e.getMessage());
            return retryOrFailEndpoint(endpoint, query, attempt, e.getMessage());
        }
    }

    private EndpointAttemptResult retryOrFailEndpoint(String endpoint, String query, int attempt, String reason) {
        if (attempt < maxRetries) {
            long backoffMs = (long) Math.pow(2, attempt) * 2000L;
            log.info("Retrying OSM Overpass ({}) in {}ms (attempt {}/{}). Reason: {}",
                    endpoint, backoffMs, attempt + 1, maxRetries, reason);
            try {
                Thread.sleep(backoffMs);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                return new EndpointAttemptResult(List.of(), false, false);
            }
            return executeWithRetryOnEndpoint(endpoint, query, attempt + 1);
        }
        log.warn("OSM Overpass ({}): all {} retries exhausted. Reason: {}", endpoint, maxRetries, reason);
        return new EndpointAttemptResult(List.of(), false, false);
    }

    private void applyRateLimitBackoff(HttpResponse<?> response) {
        long retryAfterSec = 30;
        var retryAfterHeader = response.headers().firstValue("Retry-After");
        if (retryAfterHeader.isPresent()) {
            try {
                retryAfterSec = Math.max(1L, Long.parseLong(retryAfterHeader.get().trim()));
            } catch (NumberFormatException ignored) {}
        }
        retryAfterUntilTimestamp = System.currentTimeMillis() + (retryAfterSec * 1000L);
        log.warn("OSM Overpass returned HTTP 429 Rate Limit. Backing off for {}s.", retryAfterSec);
    }

    private void enforceRateLimit() {
        long elapsed = System.currentTimeMillis() - lastRequestTimestamp;
        if (elapsed < rateLimitMs) {
            try {
                Thread.sleep(rateLimitMs - elapsed);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    public String buildOverpassQuery(double south, double west, double north, double east, List<String> categories) {
        String bbox = south + "," + west + "," + north + "," + east;
        StringBuilder sb = new StringBuilder();
        sb.append("[out:json][timeout:").append(timeoutSeconds).append("];(");

        boolean queryAll = categories == null || categories.isEmpty()
                || categories.stream().anyMatch(c -> c == null || c.isBlank() || c.equalsIgnoreCase("ALL"));
        Set<String> catSet = (categories != null && !queryAll)
                ? categories.stream().filter(Objects::nonNull).map(String::toUpperCase).collect(Collectors.toSet())
                : Set.of();

        // ── 1. Healthcare (HOSPITAL, CLINIC, DOCTORS, PHARMACY, DIAGNOSTIC_CENTRE, MEDICAL_CENTRE) ──
        if (queryAll || catSet.contains("HOSPITAL")) {
            appendNodeWay(sb, "amenity", "hospital|clinic|doctors", bbox);
            appendNodeWay(sb, "healthcare", "hospital|clinic|doctor|centre", bbox);
        } else if (catSet.contains("CLINIC")) {
            appendNodeWay(sb, "amenity", "clinic", bbox);
            appendNodeWay(sb, "healthcare", "clinic", bbox);
        } else if (catSet.contains("DOCTORS")) {
            appendNodeWay(sb, "amenity", "doctors", bbox);
            appendNodeWay(sb, "healthcare", "doctor", bbox);
        }
        if (queryAll || catSet.contains("PHARMACY")) {
            appendNodeWay(sb, "amenity", "pharmacy", bbox);
            appendNodeWay(sb, "shop", "chemist", bbox);
            appendNodeWay(sb, "healthcare", "pharmacy", bbox);
        }
        if (queryAll || catSet.contains("MEDICAL_CENTRE")) {
            appendNodeWay(sb, "amenity", "medical_centre", bbox);
            appendNodeWay(sb, "healthcare", "centre", bbox);
        }
        if (queryAll || catSet.contains("DIAGNOSTIC_CENTRE")) {
            appendNodeWay(sb, "amenity", "diagnostics_centre", bbox);
            appendNodeWay(sb, "healthcare", "laboratory", bbox);
        }

        // ── 2. Education (SCHOOL, COLLEGE, UNIVERSITY, LIBRARY) ──
        if (queryAll || catSet.contains("SCHOOL")) {
            appendNodeWay(sb, "amenity", "school", bbox);
        }
        if (queryAll || catSet.contains("COLLEGE")) {
            appendNodeWay(sb, "amenity", "college", bbox);
        }
        if (queryAll || catSet.contains("UNIVERSITY")) {
            appendNodeWay(sb, "amenity", "university", bbox);
        }
        if (queryAll || catSet.contains("LIBRARY")) {
            appendNodeWay(sb, "amenity", "library", bbox);
        }

        // ── 3. Transit (RAILWAY_STATION, METRO_STATION, BUS_STATION, AIRPORT) ──
        if (queryAll || catSet.contains("RAILWAY_STATION")) {
            // railway=station WITHOUT subway/metro attribute → conventional rail station
            sb.append("node[\"railway\"=\"station\"][\"subway\"!=\"yes\"][\"station\"!=\"subway\"](").append(bbox).append(");");
            sb.append("way[\"railway\"=\"station\"][\"subway\"!=\"yes\"][\"station\"!=\"subway\"](").append(bbox).append(");");
            sb.append("relation[\"railway\"=\"station\"][\"subway\"!=\"yes\"][\"station\"!=\"subway\"](").append(bbox).append(");");
            sb.append("node[\"railway\"=\"halt\"](").append(bbox).append(");");
            sb.append("way[\"railway\"=\"halt\"](").append(bbox).append(");");
            sb.append("relation[\"railway\"=\"halt\"](").append(bbox).append(");");
        }
        if (queryAll || catSet.contains("METRO_STATION")) {
            // Explicit metro/subway stations only (excluding conventional rail and subway entrances)
            sb.append("node[\"railway\"=\"station\"][\"subway\"=\"yes\"](").append(bbox).append(");");
            sb.append("node[\"railway\"=\"station\"][\"station\"=\"subway\"](").append(bbox).append(");");
            sb.append("node[\"railway\"=\"station\"][\"station\"=\"metro\"](").append(bbox).append(");");
            sb.append("way[\"railway\"=\"station\"][\"subway\"=\"yes\"](").append(bbox).append(");");
            sb.append("way[\"railway\"=\"station\"][\"station\"=\"subway\"](").append(bbox).append(");");
            sb.append("way[\"railway\"=\"station\"][\"station\"=\"metro\"](").append(bbox).append(");");
            sb.append("relation[\"railway\"=\"station\"][\"subway\"=\"yes\"](").append(bbox).append(");");
            sb.append("relation[\"railway\"=\"station\"][\"station\"=\"subway\"](").append(bbox).append(");");
            sb.append("relation[\"railway\"=\"station\"][\"station\"=\"metro\"](").append(bbox).append(");");
            sb.append("node[\"public_transport\"=\"station\"][\"subway\"=\"yes\"](").append(bbox).append(");");
            sb.append("way[\"public_transport\"=\"station\"][\"subway\"=\"yes\"](").append(bbox).append(");");
            sb.append("relation[\"public_transport\"=\"station\"][\"subway\"=\"yes\"](").append(bbox).append(");");
        }
        if (queryAll || catSet.contains("BUS_STATION")) {
            // Bus stations/terminals only (strictly excluding ordinary roadside bus stops like highway=bus_stop)
            appendNodeWay(sb, "amenity", "bus_station", bbox);
            sb.append("node[\"public_transport\"=\"station\"][\"bus\"=\"yes\"](").append(bbox).append(");");
            sb.append("way[\"public_transport\"=\"station\"][\"bus\"=\"yes\"](").append(bbox).append(");");
            sb.append("relation[\"public_transport\"=\"station\"][\"bus\"=\"yes\"](").append(bbox).append(");");
        }
        if (queryAll || catSet.contains("AIRPORT")) {
            // Airports and passenger terminals (distinguished from unrelated airfields/helipads/runways)
            appendNodeWay(sb, "aeroway", "terminal|aerodrome|international_airport", bbox);
        }

        // ── 4. Public Toilets ──
        if (queryAll || catSet.contains("PUBLIC_TOILET")) {
            // amenity=toilets covers all public toilet facilities
            appendNodeWay(sb, "amenity", "toilets", bbox);
        }

        // ── 5. Food & Hospitality (RESTAURANT, CAFE, HOTEL) ──
        if (queryAll || catSet.contains("RESTAURANT")) {
            appendNodeWay(sb, "amenity", "restaurant|fast_food|food_court", bbox);
        }
        if (queryAll || catSet.contains("CAFE")) {
            appendNodeWay(sb, "amenity", "cafe", bbox);
        }
        if (queryAll || catSet.contains("HOTEL")) {
            appendNodeWay(sb, "tourism", "hotel|hostel|guest_house|motel", bbox);
            appendNodeWay(sb, "amenity", "hotel", bbox);
        }

        // ── 6. Shopping (SHOPPING_MALL, SUPERMARKET, MARKET) ──
        if (queryAll || catSet.contains("SHOPPING_MALL")) {
            appendNodeWay(sb, "shop", "mall|department_store", bbox);
            appendNodeWay(sb, "building", "mall", bbox);
        }
        if (queryAll || catSet.contains("SUPERMARKET")) {
            appendNodeWay(sb, "shop", "supermarket", bbox);
            appendNodeWay(sb, "amenity", "supermarket", bbox);
        }
        if (queryAll || catSet.contains("MARKET")) {
            appendNodeWay(sb, "amenity", "marketplace", bbox);
            appendNodeWay(sb, "shop", "market", bbox);
        }

        // ── 7. Banking (BANK, ATM) ──
        if (queryAll || catSet.contains("BANK")) {
            appendNodeWay(sb, "amenity", "bank", bbox);
        }
        if (queryAll || catSet.contains("ATM")) {
            appendNodeWay(sb, "amenity", "atm", bbox);
        }

        // ── 8. Parks & Green Space (PARK) ──
        if (queryAll || catSet.contains("PARK")) {
            // leisure=park|garden covers public parks and botanical gardens
            appendNodeWay(sb, "leisure", "park|garden", bbox);
        }

        // ── 9. Public Offices & Government (PUBLIC_OFFICE, COMMUNITY_CENTRE) ──
        if (queryAll || catSet.contains("PUBLIC_OFFICE")) {
            // Civic government buildings: town halls, courts, post offices, government offices
            appendNodeWay(sb, "amenity", "townhall|courthouse|post_office|government_office", bbox);
            appendNodeWay(sb, "office", "government|administrative", bbox);
        }
        if (queryAll || catSet.contains("COMMUNITY_CENTRE")) {
            // Community and social centres (not commercial venues)
            appendNodeWay(sb, "amenity", "community_centre|social_centre", bbox);
        }

        // ── 10. Parking ──
        if (queryAll || catSet.contains("PARKING")) {
            // amenity=parking covers car parks and multi-storey facilities
            appendNodeWay(sb, "amenity", "parking", bbox);
            appendNodeWay(sb, "building", "parking|garage|garages", bbox);
        }

        // ── 11. Culture & Tourism (MUSEUM, ATTRACTION) ──
        if (queryAll || catSet.contains("MUSEUM")) {
            // tourism=museum covers art galleries listed as museums; amenity=arts_centre for art institutions
            appendNodeWay(sb, "tourism", "museum|gallery", bbox);
        }
        if (queryAll || catSet.contains("ATTRACTION")) {
            // tourism=attraction/artwork/viewpoint covers tourist sites; historic places of interest
            appendNodeWay(sb, "tourism", "attraction|artwork|viewpoint", bbox);
            appendNodeWay(sb, "historic", "monument|memorial|ruins", bbox);
        }

        sb.append(");out center tags;");
        return sb.toString();
    }

    /**
     * Appends Overpass QL node+way+relation filter statements for a tag key with one or more values.
     * Values are sanitized to contain only alphanumeric characters, underscores, pipes, and colons
     * to prevent user input from injecting arbitrary Overpass QL.
     *
     * @param sb     query builder
     * @param tagKey OSM tag key (e.g. "amenity", "railway")
     * @param values single value or pipe-separated values (e.g. "hospital|clinic")
     * @param bbox   bounding box string "south,west,north,east"
     */
    private void appendNodeWay(StringBuilder sb, String tagKey, String values, String bbox) {
        // Sanitize: only allow [a-zA-Z0-9_|:!] in tagKey and values
        String safeKey = tagKey.replaceAll("[^a-zA-Z0-9_:]", "");
        String safeValues = values.replaceAll("[^a-zA-Z0-9_|!:]", "");
        if (safeKey.isBlank() || safeValues.isBlank()) return;

        boolean isRegex = safeValues.contains("|");
        String filter = isRegex
                ? "[\"" + safeKey + "\"~\"" + safeValues + "\"]"
                : "[\"" + safeKey + "\"=\"" + safeValues + "\"]";

        sb.append("node").append(filter).append("(").append(bbox).append(");");
        sb.append("way").append(filter).append("(").append(bbox).append(");");
        sb.append("relation").append(filter).append("(").append(bbox).append(");");
    }

    public List<OsmPlace> parseOverpassResponse(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        List<OsmPlace> results = new ArrayList<>();
        Set<String> seenIdentifiers = new HashSet<>();

        try {
            JsonNode root = objectMapper.readTree(json);
            JsonNode elements = root.path("elements");
            if (!elements.isArray()) {
                log.warn("OSM Overpass response has no 'elements' array");
                return List.of();
            }

            for (JsonNode el : elements) {
                try {
                    OsmPlace place = parseElement(el);
                    if (place != null) {
                        // Deduplicate identical entities within same search
                        String dedupeKey = place.name().toLowerCase() + "_" + Math.round(place.latitude() * 1000) + "_" + Math.round(place.longitude() * 1000);
                        if (seenIdentifiers.add(place.externalId()) && seenIdentifiers.add(dedupeKey)) {
                            results.add(place);
                        }
                    }
                } catch (Exception e) {
                    log.debug("Skipping unparseable OSM element: {}", e.getMessage());
                }
            }
        } catch (Exception e) {
            log.warn("Failed to parse OSM Overpass JSON response: {}", e.getMessage());
        }
        return results;
    }

    public OsmPlace parseElement(JsonNode el) {
        if (el == null || el.isMissingNode()) return null;

        String type = el.path("type").asText(null);
        long osmId = el.path("id").asLong(0);
        if (osmId <= 0 || type == null || type.isBlank()) return null;

        JsonNode tags = el.path("tags");
        if (tags.isMissingNode() || tags.isEmpty()) return null;

        String name = firstNonBlank(tags, "name", "name:en", "int_name");
        if (name == null || name.isBlank()) return null;
        name = name.trim();

        double lat = Double.NaN;
        double lng = Double.NaN;
        if ("node".equals(type)) {
            if (el.hasNonNull("lat") && el.hasNonNull("lon")) {
                lat = el.path("lat").asDouble(Double.NaN);
                lng = el.path("lon").asDouble(Double.NaN);
            }
        } else if ("way".equals(type) || "relation".equals(type)) {
            JsonNode center = el.path("center");
            if (!center.isMissingNode() && center.hasNonNull("lat") && center.hasNonNull("lon")) {
                lat = center.path("lat").asDouble(Double.NaN);
                lng = center.path("lon").asDouble(Double.NaN);
            } else if (el.hasNonNull("lat") && el.hasNonNull("lon")) {
                lat = el.path("lat").asDouble(Double.NaN);
                lng = el.path("lon").asDouble(Double.NaN);
            }
        }

        // Coordinate validation: reject NaN, Infinity, out-of-range, and (0,0)
        if (Double.isNaN(lat) || Double.isNaN(lng) || Double.isInfinite(lat) || Double.isInfinite(lng)) {
            return null;
        }
        if (lat < -90.0 || lat > 90.0 || lng < -180.0 || lng > 180.0) {
            return null;
        }
        if (Math.abs(lat) < 0.0001 && Math.abs(lng) < 0.0001) {
            return null;
        }

        String category = resolveCategory(tags);
        if (category == null) return null;

        String externalId = "osm:" + type + ":" + osmId;
        String address = buildAddress(tags);
        String city = firstNonBlank(tags, "addr:city", "addr:town", "addr:village");
        String state = firstNonBlank(tags, "addr:state", "addr:province");
        String postalCode = firstNonBlank(tags, "addr:postcode", "postal_code");
        String country = tags.path("addr:country").asText("India");
        String phone = firstNonBlank(tags, "phone", "contact:phone", "mobile", "contact:mobile");
        String website = firstNonBlank(tags, "website", "contact:website", "url");
        String description = firstNonBlank(tags, "description", "note", "comment");

        Map<String, String> rawTags = new HashMap<>();
        Iterator<Map.Entry<String, JsonNode>> fields = tags.fields();
        while (fields.hasNext()) {
            var entry = fields.next();
            rawTags.put(entry.getKey(), entry.getValue().asText());
        }

        List<OsmAccessibilityAssertion> accessibilityAssertions = parseAccessibilityAssertions(tags);

        return new OsmPlace(
                externalId, name, category, lat, lng,
                blankToNull(address), blankToNull(city), blankToNull(state), blankToNull(postalCode), blankToNull(country),
                blankToNull(phone), blankToNull(website), blankToNull(description),
                rawTags, accessibilityAssertions
        );
    }

    @Override
    public List<OsmPlace> searchByPointAndRadius(
            double lat, double lng, double radiusMeters, List<String> categories) {
        return PlaceDataProvider.super.searchByPointAndRadius(lat, lng, radiusMeters, categories);
    }

    @Override
    public List<OsmPlace> searchByCity(
            String cityName, double centerLat, double centerLng, List<String> categories) {
        return PlaceDataProvider.super.searchByCity(cityName, centerLat, centerLng, categories);
    }

    public List<OsmAccessibilityAssertion> parseAccessibilityAssertions(JsonNode tags) {
        List<OsmAccessibilityAssertion> assertions = new ArrayList<>();

        // 1. Wheelchair entrance
        if (tags.has("wheelchair")) {
            String wc = tags.path("wheelchair").asText("").trim().toLowerCase();
            String desc = tags.has("wheelchair:description") ? " Details: " + tags.path("wheelchair:description").asText() : "";
            if ("yes".equals(wc)) {
                assertions.add(new OsmAccessibilityAssertion(
                        FeatureType.WHEELCHAIR_ACCESSIBLE_ENTRANCE,
                        FeatureStatus.AVAILABLE,
                        "OpenStreetMap tag: wheelchair=yes (source assertion; not independently audited by AccessMap)" + desc
                ));
            } else if ("no".equals(wc)) {
                assertions.add(new OsmAccessibilityAssertion(
                        FeatureType.WHEELCHAIR_ACCESSIBLE_ENTRANCE,
                        FeatureStatus.NOT_AVAILABLE,
                        "OpenStreetMap tag: wheelchair=no (source assertion; not independently audited by AccessMap)" + desc
                ));
            } else if ("limited".equals(wc) || "designated".equals(wc)) {
                assertions.add(new OsmAccessibilityAssertion(
                        FeatureType.WHEELCHAIR_ACCESSIBLE_ENTRANCE,
                        FeatureStatus.NOT_VERIFIED,
                        "OpenStreetMap tag: wheelchair=" + wc + " (source assertion; needs verification)" + desc
                ));
            }
        }

        // 2. Wheelchair accessible toilet
        if (tags.has("toilets:wheelchair")) {
            String twc = tags.path("toilets:wheelchair").asText("").trim().toLowerCase();
            if ("yes".equals(twc)) {
                assertions.add(new OsmAccessibilityAssertion(
                        FeatureType.WHEELCHAIR_ACCESSIBLE_RESTROOM,
                        FeatureStatus.AVAILABLE,
                        "OpenStreetMap tag: toilets:wheelchair=yes (source assertion; not independently audited by AccessMap)"
                ));
            } else if ("no".equals(twc)) {
                assertions.add(new OsmAccessibilityAssertion(
                        FeatureType.WHEELCHAIR_ACCESSIBLE_RESTROOM,
                        FeatureStatus.NOT_AVAILABLE,
                        "OpenStreetMap tag: toilets:wheelchair=no (source assertion; not independently audited by AccessMap)"
                ));
            }
        }

        // 3. Ramp
        if (tags.has("ramp") || tags.has("ramp:wheelchair")) {
            String ramp = tags.path("ramp:wheelchair").asText(tags.path("ramp").asText("")).trim().toLowerCase();
            if ("yes".equals(ramp)) {
                assertions.add(new OsmAccessibilityAssertion(
                        FeatureType.ENTRANCE_RAMP,
                        FeatureStatus.AVAILABLE,
                        "OpenStreetMap tag: ramp=yes (source assertion; not independently audited by AccessMap)"
                ));
            } else if ("no".equals(ramp)) {
                assertions.add(new OsmAccessibilityAssertion(
                        FeatureType.ENTRANCE_RAMP,
                        FeatureStatus.NOT_AVAILABLE,
                        "OpenStreetMap tag: ramp=no (source assertion; not independently audited by AccessMap)"
                ));
            }
        }

        // 4. Tactile paving
        if (tags.has("tactile_paving")) {
            String tp = tags.path("tactile_paving").asText("").trim().toLowerCase();
            if ("yes".equals(tp)) {
                assertions.add(new OsmAccessibilityAssertion(
                        FeatureType.TACTILE_INDICATORS,
                        FeatureStatus.AVAILABLE,
                        "OpenStreetMap tag: tactile_paving=yes (source assertion; not independently audited by AccessMap)"
                ));
            } else if ("no".equals(tp)) {
                assertions.add(new OsmAccessibilityAssertion(
                        FeatureType.TACTILE_INDICATORS,
                        FeatureStatus.NOT_AVAILABLE,
                        "OpenStreetMap tag: tactile_paving=no (source assertion; not independently audited by AccessMap)"
                ));
            }
        }

        // 5. Elevator / lift
        if (tags.has("elevator") || tags.has("lift")) {
            String el = tags.path("elevator").asText(tags.path("lift").asText("")).trim().toLowerCase();
            if ("yes".equals(el)) {
                assertions.add(new OsmAccessibilityAssertion(
                        FeatureType.ELEVATOR_AVAILABILITY,
                        FeatureStatus.AVAILABLE,
                        "OpenStreetMap tag: elevator=yes (source assertion; not independently audited by AccessMap)"
                ));
            } else if ("no".equals(el)) {
                assertions.add(new OsmAccessibilityAssertion(
                        FeatureType.ELEVATOR_AVAILABILITY,
                        FeatureStatus.NOT_AVAILABLE,
                        "OpenStreetMap tag: elevator=no (source assertion; not independently audited by AccessMap)"
                ));
            }
        }

        return assertions;
    }

    public String resolveCategory(JsonNode tags) {
        String amenity = tags.path("amenity").asText(null);
        if (amenity != null) {
            String cat = AMENITY_TO_CATEGORY.get(amenity);
            if (cat != null) return cat;
        }

        // Railway: distinguish metro/subway stations from conventional rail and subway entrances
        String railway = tags.path("railway").asText(null);
        if (railway != null) {
            // Subway entrances are distinct from actual metro stations
            if ("subway_entrance".equals(railway)) {
                return null;
            }
            String subwayTag = tags.path("subway").asText("no");
            String stationTag = tags.path("station").asText(null);
            if ("yes".equals(subwayTag) || "subway".equals(stationTag) || "metro".equals(stationTag)) {
                return "METRO_STATION";
            }
            if ("tram_stop".equals(railway)) return "METRO_STATION";
            String cat = RAILWAY_TO_CATEGORY.get(railway);
            if (cat != null) return cat;
        }

        // Public transport tags (e.g. major bus stations or metro stations)
        String publicTransport = tags.path("public_transport").asText(null);
        if ("station".equals(publicTransport)) {
            String subway = tags.path("subway").asText("no");
            String metro = tags.path("metro").asText("no");
            if ("yes".equals(subway) || "yes".equals(metro)) {
                return "METRO_STATION";
            }
            String bus = tags.path("bus").asText("no");
            if ("yes".equals(bus)) {
                return "BUS_STATION";
            }
        }

        String tourism = tags.path("tourism").asText(null);
        if (tourism != null) {
            String cat = TOURISM_TO_CATEGORY.get(tourism);
            if (cat != null) return cat;
        }

        String shop = tags.path("shop").asText(null);
        if (shop != null) {
            String cat = SHOP_TO_CATEGORY.get(shop);
            if (cat != null) return cat;
            // Any shop without an explicit mapping → SUPERMARKET as a sensible fallback
            if ("supermarket".equals(shop) || "convenience".equals(shop)) return "SUPERMARKET";
        }

        String leisure = tags.path("leisure").asText(null);
        if (leisure != null) {
            String cat = LEISURE_TO_CATEGORY.get(leisure);
            if (cat != null) return cat;
        }

        String aeroway = tags.path("aeroway").asText(null);
        if (aeroway != null) {
            String cat = AEROWAY_TO_CATEGORY.get(aeroway);
            if (cat != null) return cat;
            if ("international_airport".equals(aeroway)) return "AIRPORT";
        }

        // office=government/administrative → PUBLIC_OFFICE
        String office = tags.path("office").asText(null);
        if ("government".equals(office) || "administrative".equals(office)) return "PUBLIC_OFFICE";

        String healthcare = tags.path("healthcare").asText(null);
        if (healthcare != null) {
            String cat = HEALTHCARE_TO_CATEGORY.get(healthcare);
            return cat != null ? cat : "MEDICAL_CENTRE";
        }

        // historic tags → ATTRACTION (monuments, memorials, ruins)
        String historic = tags.path("historic").asText(null);
        if (historic != null) {
            if ("monument".equals(historic) || "memorial".equals(historic) || "ruins".equals(historic)
                    || "archaeological_site".equals(historic) || "fort".equals(historic)) {
                return "ATTRACTION";
            }
        }

        // building tag fallback for educational institutions, transit, and civic amenities
        String building = tags.path("building").asText(null);
        if (building != null) {
            if ("school".equals(building)) return "SCHOOL";
            if ("university".equals(building)) return "UNIVERSITY";
            if ("college".equals(building)) return "COLLEGE";
            if ("train_station".equals(building)) return "RAILWAY_STATION";
            if ("subway_station".equals(building) || "metro_station".equals(building)) return "METRO_STATION";
            if ("bus_station".equals(building)) return "BUS_STATION";
            if ("airport".equals(building) || "terminal".equals(building) || "aerodrome".equals(building)) return "AIRPORT";
            if ("parking".equals(building) || "garage".equals(building) || "garages".equals(building)) return "PARKING";
            if ("government".equals(building)) return "PUBLIC_OFFICE";
            if ("mall".equals(building)) return "SHOPPING_MALL";
            if ("supermarket".equals(building)) return "SUPERMARKET";
            if ("bank".equals(building)) return "BANK";
        }

        return null;
    }

    private String buildAddress(JsonNode tags) {
        String full = tags.path("addr:full").asText(null);
        if (full != null && !full.isBlank()) {
            return full.trim();
        }
        StringBuilder addr = new StringBuilder();
        appendIfPresent(addr, tags, "addr:housename");
        appendIfPresent(addr, tags, "addr:housenumber");
        appendIfPresent(addr, tags, "addr:street");
        appendIfPresent(addr, tags, "addr:neighbourhood");
        appendIfPresent(addr, tags, "addr:neighborhood");
        appendIfPresent(addr, tags, "addr:suburb");
        return addr.length() > 0 ? addr.toString().trim() : null;
    }

    private String firstNonBlank(JsonNode tags, String... keys) {
        for (String key : keys) {
            String val = tags.path(key).asText(null);
            if (val != null && !val.isBlank()) {
                return val.trim();
            }
        }
        return null;
    }

    private void appendIfPresent(StringBuilder sb, JsonNode tags, String key) {
        String val = tags.path(key).asText(null);
        if (val != null && !val.isBlank()) {
            if (!sb.isEmpty()) sb.append(", ");
            sb.append(val);
        }
    }

    private String blankToNull(String s) {
        return (s != null && !s.isBlank()) ? s : null;
    }

    private String buildCacheKey(double south, double west, double north, double east, List<String> categories) {
        return String.format(Locale.ROOT, "%.2f_%.2f_%.2f_%.2f_%s", south, west, north, east,
                categories == null ? "all" : String.join(",", categories));
    }

    private record CacheEntry(long timestamp, List<OsmPlace> results) {
        boolean isExpired(long ttlMinutes) {
            return (System.currentTimeMillis() - timestamp) > ttlMinutes * 60_000L;
        }
    }
}
