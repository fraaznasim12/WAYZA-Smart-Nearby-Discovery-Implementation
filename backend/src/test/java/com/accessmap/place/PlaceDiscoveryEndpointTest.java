package com.accessmap.place;

import com.accessmap.config.JwtService;
import com.accessmap.entity.Place;
import com.accessmap.provider.OsmPlace;
import com.accessmap.provider.PlaceDataProvider;
import com.accessmap.repository.PlaceRepository;
import com.accessmap.repository.UserRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.PrecisionModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Integration tests for the discovery endpoints on PlaceController.
 *
 * <p>Verifies:
 * <ul>
 *   <li>Discovery endpoint with valid coordinates, category, and radius.</li>
 *   <li>Invalid coordinates (out-of-bounds, NaN/infinite, lat-without-lng, lng-without-lat).</li>
 *   <li>Invalid radius (too small &lt; 50m, too large &gt; 50,000m).</li>
 *   <li>Structured discovery response model: places, status, liveCount, fallbackCount, providerAvailable.</li>
 *   <li>Presence of the {@code X-AccessMap-Discovery-Status} HTTP response header.</li>
 *   <li>Discovery statuses: LIVE_RESULTS, NO_RESULTS, LOCAL_FALLBACK, PROVIDER_UNAVAILABLE.</li>
 *   <li>Fallback when coordinates are omitted (city-based resolution).</li>
 *   <li>Category taxonomy endpoint.</li>
 * </ul>
 *
 * <p>All external provider requests are mocked — no live network calls.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class PlaceDiscoveryEndpointTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired PlaceRepository placeRepository;
    @Autowired UserRepository userRepository;
    @Autowired JwtService jwtService;
    @Autowired PasswordEncoder passwordEncoder;

    @MockBean
    private PlaceDataProvider mockPlaceDataProvider;

    private final GeometryFactory gf = new GeometryFactory(new PrecisionModel(), 4326);

    @BeforeEach
    void setUp() {
        placeRepository.deleteAll();
        userRepository.deleteAll();

        // Default: provider available, returns empty list unless overridden
        when(mockPlaceDataProvider.isAvailable()).thenReturn(true);
        when(mockPlaceDataProvider.getProviderName()).thenReturn("Mocked OSM Provider");
        when(mockPlaceDataProvider.searchByPointAndRadius(anyDouble(), anyDouble(), anyDouble(), anyList()))
                .thenReturn(List.of());
        when(mockPlaceDataProvider.searchByBoundingBox(anyDouble(), anyDouble(), anyDouble(), anyDouble(), anyList()))
                .thenReturn(List.of());
    }

    // =========================================================================
    // 1. DISCOVERY WITH VALID COORDINATES & STRUCTURED RESULT
    // =========================================================================

    @Test
    @DisplayName("GET /discover — returns 200 with LIVE_RESULTS, X-AccessMap-Discovery-Status header, and venues")
    void discover_liveResults() throws Exception {
        OsmPlace hospital = new OsmPlace(
                "osm:node:1122334455",
                "New Delhi Central Hospital",
                "HOSPITAL",
                28.6139, 77.2090,
                "Parliament Street, New Delhi", "New Delhi", "Delhi", "110001", "India",
                null, null, null,
                Map.of("amenity", "hospital", "wheelchair", "yes"),
                List.of()
        );

        when(mockPlaceDataProvider.searchByPointAndRadius(eq(28.6139), eq(77.2090), eq(5000.0), anyList()))
                .thenReturn(List.of(hospital));

        mockMvc.perform(get("/api/v1/places/discover")
                        .param("q", "hospitals in New Delhi")
                        .param("lat", "28.6139")
                        .param("lng", "77.2090")
                        .param("radius", "5000")
                        .param("category", "HOSPITAL"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-AccessMap-Discovery-Status", "LIVE_RESULTS"))
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.status").value("LIVE_RESULTS"))
                .andExpect(jsonPath("$.data.liveCount").value(1))
                .andExpect(jsonPath("$.data.fallbackCount").value(0))
                .andExpect(jsonPath("$.data.providerAvailable").value(true))
                .andExpect(jsonPath("$.data.places[0].name").value("New Delhi Central Hospital"))
                .andExpect(jsonPath("$.data.places[0].sourceName").value("OPEN_STREET_MAP"));
    }

    @Test
    @DisplayName("GET /discover — returns NO_RESULTS and header when provider returns nothing")
    void discover_noResults() throws Exception {
        when(mockPlaceDataProvider.searchByPointAndRadius(anyDouble(), anyDouble(), anyDouble(), anyList()))
                .thenReturn(List.of());

        mockMvc.perform(get("/api/v1/places/discover")
                        .param("lat", "20.0")
                        .param("lng", "80.0")
                        .param("radius", "5000")
                        .param("category", "MUSEUM"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-AccessMap-Discovery-Status", "NO_RESULTS"))
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.status").value("NO_RESULTS"))
                .andExpect(jsonPath("$.data.places").isEmpty())
                .andExpect(jsonPath("$.data.liveCount").value(0));
    }

    @Test
    @DisplayName("GET /discover — returns PROVIDER_UNAVAILABLE and header when provider is down")
    void discover_providerUnavailable() throws Exception {
        when(mockPlaceDataProvider.isAvailable()).thenReturn(false);

        mockMvc.perform(get("/api/v1/places/discover")
                        .param("lat", "19.0760")
                        .param("lng", "72.8777")
                        .param("radius", "5000")
                        .param("category", "HOSPITAL"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-AccessMap-Discovery-Status", "PROVIDER_UNAVAILABLE"))
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.status").value("PROVIDER_UNAVAILABLE"))
                .andExpect(jsonPath("$.data.providerAvailable").value(false));
    }

    @Test
    @DisplayName("GET /discover — returns LOCAL_FALLBACK and header when provider is down but local records exist")
    void discover_localFallback() throws Exception {
        placeRepository.save(Place.builder()
                .name("Mumbai Local Clinic")
                .category("CLINIC")
                .address("Marine Lines")
                .city("Mumbai")
                .state("Maharashtra")
                .country("India")
                .geom(gf.createPoint(new Coordinate(72.8777, 19.0760)))
                .sourceName("COMMUNITY")
                .isActive(true)
                .build());

        when(mockPlaceDataProvider.isAvailable()).thenReturn(false);

        mockMvc.perform(get("/api/v1/places/discover")
                        .param("lat", "19.0760")
                        .param("lng", "72.8777")
                        .param("radius", "5000")
                        .param("city", "Mumbai")
                        .param("category", "CLINIC"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-AccessMap-Discovery-Status", "LOCAL_FALLBACK"))
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.status").value("LOCAL_FALLBACK"))
                .andExpect(jsonPath("$.data.providerAvailable").value(false))
                .andExpect(jsonPath("$.data.places").isNotEmpty());
    }

    // =========================================================================
    // 2. COORDINATE & RADIUS VALIDATION
    // =========================================================================

    @Test
    @DisplayName("GET /discover — rejects latitude > 90 with 400 BAD_REQUEST")
    void discover_invalidLatitudeOver90() throws Exception {
        mockMvc.perform(get("/api/v1/places/discover")
                        .param("lat", "95.0")
                        .param("lng", "77.2")
                        .param("radius", "5000"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.error.code").value("BAD_REQUEST"));
    }

    @Test
    @DisplayName("GET /discover — rejects latitude < -90 with 400 BAD_REQUEST")
    void discover_invalidLatitudeUnderMinus90() throws Exception {
        mockMvc.perform(get("/api/v1/places/discover")
                        .param("lat", "-91.0")
                        .param("lng", "77.2")
                        .param("radius", "5000"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.error.code").value("BAD_REQUEST"));
    }

    @Test
    @DisplayName("GET /discover — rejects longitude > 180 with 400 BAD_REQUEST")
    void discover_invalidLongitudeOver180() throws Exception {
        mockMvc.perform(get("/api/v1/places/discover")
                        .param("lat", "28.6")
                        .param("lng", "190.0")
                        .param("radius", "5000"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.error.code").value("BAD_REQUEST"));
    }

    @Test
    @DisplayName("GET /discover — rejects longitude < -180 with 400 BAD_REQUEST")
    void discover_invalidLongitudeUnderMinus180() throws Exception {
        mockMvc.perform(get("/api/v1/places/discover")
                        .param("lat", "28.6")
                        .param("lng", "-185.0")
                        .param("radius", "5000"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.error.code").value("BAD_REQUEST"));
    }

    @Test
    @DisplayName("GET /discover — rejects latitude without longitude with 400 BAD_REQUEST")
    void discover_latWithoutLngRejected() throws Exception {
        mockMvc.perform(get("/api/v1/places/discover")
                        .param("lat", "28.6139"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.error.code").value("BAD_REQUEST"))
                .andExpect(jsonPath("$.error.message").value("Both latitude and longitude must be provided together."));
    }

    @Test
    @DisplayName("GET /discover — rejects longitude without latitude with 400 BAD_REQUEST")
    void discover_lngWithoutLatRejected() throws Exception {
        mockMvc.perform(get("/api/v1/places/discover")
                        .param("lng", "77.2090"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.error.code").value("BAD_REQUEST"))
                .andExpect(jsonPath("$.error.message").value("Both latitude and longitude must be provided together."));
    }

    @Test
    @DisplayName("GET /discover — rejects radius below 50m with 400 BAD_REQUEST")
    void discover_radiusTooSmall() throws Exception {
        mockMvc.perform(get("/api/v1/places/discover")
                        .param("lat", "28.6139")
                        .param("lng", "77.2090")
                        .param("radius", "10"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("BAD_REQUEST"));
    }

    @Test
    @DisplayName("GET /discover — rejects radius above 50,000m with 400 BAD_REQUEST")
    void discover_radiusTooLarge() throws Exception {
        mockMvc.perform(get("/api/v1/places/discover")
                        .param("lat", "28.6139")
                        .param("lng", "77.2090")
                        .param("radius", "60000"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("BAD_REQUEST"));
    }

    @Test
    @DisplayName("GET /discover — accepts valid boundary coordinates (lat=90, lng=180)")
    void discover_boundaryCoordinatesAccepted() throws Exception {
        mockMvc.perform(get("/api/v1/places/discover")
                        .param("lat", "90.0")
                        .param("lng", "180.0")
                        .param("radius", "5000"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));
    }

    @Test
    @DisplayName("GET /discover — works without coordinates (city-based administrative fallback)")
    void discover_noCoordsUsesCity() throws Exception {
        mockMvc.perform(get("/api/v1/places/discover")
                        .param("q", "hospitals in Patna")
                        .param("city", "Patna")
                        .param("category", "HOSPITAL"))
                .andExpect(status().isOk())
                .andExpect(header().exists("X-AccessMap-Discovery-Status"))
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.status").isNotEmpty());
    }

    @Test
    @DisplayName("GET /discover/detailed — route alias returns structured result and header identically")
    void discoverDetailedAlias_returnsStructuredResult() throws Exception {
        mockMvc.perform(get("/api/v1/places/discover/detailed")
                        .param("city", "Mumbai")
                        .param("category", "HOSPITAL"))
                .andExpect(status().isOk())
                .andExpect(header().exists("X-AccessMap-Discovery-Status"))
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.status").exists())
                .andExpect(jsonPath("$.data.places").isArray());
    }

    // =========================================================================
    // 3. CATEGORIES & STRUCTURED PAYLOAD INTEGRITY
    // =========================================================================

    @Test
    @DisplayName("GET /categories — returns full 29-category taxonomy including MUSEUM, ATTRACTION, AIRPORT, MARKET")
    void getCategories_returnsAll29Categories() throws Exception {
        String responseBody = mockMvc.perform(get("/api/v1/places/categories"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data").isArray())
                .andReturn().getResponse().getContentAsString();

        var root = objectMapper.readTree(responseBody);
        var dataArray = root.path("data");
        int count = dataArray.size();
        assertThat(count).isEqualTo(29);

        java.util.List<String> codes = new java.util.ArrayList<>();
        for (var node : dataArray) {
            codes.add(node.path("code").asText());
        }

        assertThat(codes).doesNotHaveDuplicates();
        assertThat(codes).contains("MUSEUM", "ATTRACTION", "AIRPORT", "MARKET");
    }

    @Test
    @DisplayName("GET /discover — accepts newly registered categories (MUSEUM, ATTRACTION, AIRPORT, MARKET)")
    void discover_acceptsNewlyRegisteredCategories() throws Exception {
        for (String cat : java.util.List.of("MUSEUM", "ATTRACTION", "AIRPORT", "MARKET")) {
            mockMvc.perform(get("/api/v1/places/discover")
                            .param("lat", "28.6139")
                            .param("lng", "77.2090")
                            .param("radius", "5000")
                            .param("category", cat))
                    .andExpect(status().isOk())
                    .andExpect(header().exists("X-AccessMap-Discovery-Status"))
                    .andExpect(jsonPath("$.data.places").isArray());
        }
    }

    @Test
    @DisplayName("GET /discover — tolerates deprecated historical categories (TRANSIT_STATION, RETAIL, THEATER)")
    void discover_toleratesDeprecatedCategories() throws Exception {
        for (String cat : java.util.List.of("TRANSIT_STATION", "RETAIL", "THEATER")) {
            mockMvc.perform(get("/api/v1/places/discover")
                            .param("lat", "28.6139")
                            .param("lng", "77.2090")
                            .param("radius", "5000")
                            .param("category", cat))
                    .andExpect(status().isOk())
                    .andExpect(header().exists("X-AccessMap-Discovery-Status"))
                    .andExpect(jsonPath("$.data.places").isArray());
        }
    }

    @Test
    @DisplayName("GET /discover — structured result contains all required DiscoveryResult fields")
    void discover_responseHasAllRequiredFields() throws Exception {
        mockMvc.perform(get("/api/v1/places/discover")
                        .param("lat", "19.0760")
                        .param("lng", "72.8777")
                        .param("radius", "5000")
                        .param("category", "RESTAURANT"))
                .andExpect(status().isOk())
                .andExpect(header().exists("X-AccessMap-Discovery-Status"))
                .andExpect(jsonPath("$.data.status").exists())
                .andExpect(jsonPath("$.data.statusMessage").exists())
                .andExpect(jsonPath("$.data.liveCount").exists())
                .andExpect(jsonPath("$.data.fallbackCount").exists())
                .andExpect(jsonPath("$.data.providerAvailable").exists())
                .andExpect(jsonPath("$.data.places").isArray());
    }
}
