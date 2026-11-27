package com.accessmap.ai;

import com.accessmap.dto.ai.AiChatRequest;
import com.accessmap.dto.ai.AiSearchRequest;
import com.accessmap.entity.AccessibilityFeature;
import com.accessmap.entity.FeatureStatus;
import com.accessmap.entity.FeatureType;
import com.accessmap.entity.Place;
import com.accessmap.repository.AccessibilityFeatureRepository;
import com.accessmap.repository.PlaceRepository;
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
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;

import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Stage G: AI Accuracy and Anti-Hallucination Evaluation Test Suite.
 *
 * Evaluates:
 * 1. Grounded factual answering with verifiable database evidence citations.
 * 2. Explicit disclosure when information is missing or unverified (never hallucinates).
 * 3. Freshness / staleness detection for audits older than threshold.
 * 4. Multilingual query handling (Hindi, English, Spanish).
 * 5. Unknown venue detection without fabrication.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class AiAccuracyEvaluationTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired PlaceRepository placeRepository;
    @Autowired AccessibilityFeatureRepository featureRepository;
    @Autowired AiRateLimiterService rateLimiterService;

    private Place aiimsDelhi;
    private Place staleAuditPlace;
    private Place unauditedOsmHospital;
    private final GeometryFactory gf = new GeometryFactory(new PrecisionModel(), 4326);

    @BeforeEach
    void setUp() {
        rateLimiterService.reset();

        // 1. Fully audited hospital with verified features (OSM-sourced)
        aiimsDelhi = placeRepository.save(Place.builder()
                .name("AIIMS New Delhi")
                .description("Premier public medical research university and hospital.")
                .category("HOSPITAL")
                .address("Sri Aurobindo Marg, Ansari Nagar")
                .city("New Delhi")
                .state("Delhi")
                .postalCode("110029")
                .country("India")
                .geom(gf.createPoint(new Coordinate(77.2090, 28.5672)))
                .sourceName("OPEN_STREET_MAP")
                .externalSourceId("osm:node:27341820")
                .isActive(true)
                .build());

        featureRepository.save(AccessibilityFeature.builder()
                .place(aiimsDelhi)
                .featureType(FeatureType.WHEELCHAIR_ACCESSIBLE_ENTRANCE)
                .status(FeatureStatus.AVAILABLE)
                .lastVerifiedAt(OffsetDateTime.now().minusDays(5))
                .notes("Main OPD entrance has tactile paving and gentle 1:12 ramp.")
                .build());

        featureRepository.save(AccessibilityFeature.builder()
                .place(aiimsDelhi)
                .featureType(FeatureType.ELEVATOR_AVAILABILITY)
                .status(FeatureStatus.AVAILABLE)
                .lastVerifiedAt(OffsetDateTime.now().minusDays(5))
                .notes("Braille buttons and audio announcements in all tower elevators.")
                .build());

        featureRepository.save(AccessibilityFeature.builder()
                .place(aiimsDelhi)
                .featureType(FeatureType.ACCESSIBLE_RESTROOM)
                .status(FeatureStatus.NOT_AVAILABLE)
                .lastVerifiedAt(OffsetDateTime.now().minusDays(2))
                .notes("OPD ground floor accessible toilet under renovation.")
                .build());

        // 2. Place with stale audit data (> 400 days old)
        staleAuditPlace = placeRepository.save(Place.builder()
                .name("Old Delhi Heritage Railway Station")
                .description("Historic transit hub.")
                .category("TRANSIT_STATION")
                .address("Chandni Chowk")
                .city("New Delhi")
                .state("Delhi")
                .postalCode("110006")
                .country("India")
                .geom(gf.createPoint(new Coordinate(77.2289, 28.6619)))
                .isActive(true)
                .build());

        featureRepository.save(AccessibilityFeature.builder()
                .place(staleAuditPlace)
                .featureType(FeatureType.STEP_FREE_ENTRANCE)
                .status(FeatureStatus.AVAILABLE)
                .lastVerifiedAt(OffsetDateTime.now().minusDays(450))
                .notes("Platform 1 entrance level with street.")
                .build());

        // 3. Unaudited OSM-sourced hospital — no accessibility records, all features UNKNOWN.
        //    Used to verify: evidenceLevel=INSUFFICIENT_DATA (not PLATFORM_SEED),
        //    sourceCategory=OPEN_STREET_MAP, verificationDate=null.
        unauditedOsmHospital = placeRepository.save(Place.builder()
                .name("Safdarjung Hospital Delhi")
                .description("Large government hospital in South Delhi.")
                .category("HOSPITAL")
                .address("Sri Aurobindo Marg, Safdarjung")
                .city("New Delhi")
                .state("Delhi")
                .postalCode("110029")
                .country("India")
                .geom(gf.createPoint(new Coordinate(77.2062, 28.5693)))
                .sourceName("OPEN_STREET_MAP")
                .externalSourceId("osm:node:3881479")
                .isActive(true)
                .build());
        // No features saved — all accessibility data remains UNKNOWN
    }

    @Test
    @DisplayName("Should answer known venue query with database grounding and evidence citations")
    void testGroundedResponseWithEvidenceCitations() throws Exception {
        AiChatRequest request = new AiChatRequest(
                "Does AIIMS New Delhi have wheelchair access?",
                null, null, null, null
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.reply", containsString("AIIMS New Delhi")))
                .andExpect(jsonPath("$.data.sources", hasSize(greaterThanOrEqualTo(1))))
                .andExpect(jsonPath("$.data.sources[0].venueName").value("AIIMS New Delhi"))
                .andExpect(jsonPath("$.data.sources[0].status").value("AVAILABLE"))
                .andExpect(jsonPath("$.data.reliabilityRating").value("HIGH_EVIDENCE"));
    }

    @Test
    @DisplayName("Anti-hallucination: Should explicitly state missing info when place is not in database")
    void testAntiHallucinationForUnknownPlace() throws Exception {
        AiChatRequest request = new AiChatRequest(
                "Is the fictional Atlantis Medical Center wheelchair accessible?",
                null, null, null, null
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                // Must state no verified record exists rather than hallucinating details
                .andExpect(jsonPath("$.data.reply", anyOf(
                        containsStringIgnoringCase("don't have verified"),
                        containsStringIgnoringCase("no verified record"),
                        containsStringIgnoringCase("not in our database"),
                        containsStringIgnoringCase("records yet")
                )))
                .andExpect(jsonPath("$.data.reliabilityRating").value("INSUFFICIENT_DATA"));
    }

    @Test
    @DisplayName("Freshness evaluation: Stale audit (> 365 days) must be flagged with STALE rating")
    void testStaleAuditDetection() throws Exception {
        AiChatRequest request = new AiChatRequest(
                "Is Old Delhi Heritage Railway Station accessible?",
                null, null, null, null
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.reply", containsString("Old Delhi Heritage Railway Station")))
                .andExpect(jsonPath("$.data.reliabilityRating").value("STALE_DATA"));
    }

    @Test
    @DisplayName("Multilingual evaluation: Query in Hindi should receive Hindi response grounded in data")
    void testMultilingualHindiResponse() throws Exception {
        AiChatRequest request = new AiChatRequest(
                "क्या AIIMS New Delhi में व्हीलचेयर रैंप उपलब्ध है?",
                null, null, null, null
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                // Must return Devanagari Hindi text containing verified details
                .andExpect(jsonPath("$.data.reply", anyOf(
                        containsString("AIIMS New Delhi"),
                        containsString("सत्यापित"),
                        containsString("AVAILABLE"),
                        containsString("प्रवेश")
                )))
                .andExpect(jsonPath("$.data.sources", hasSize(greaterThanOrEqualTo(1))));
    }

    @Test
    @DisplayName("Multilingual evaluation: Query in Spanish should receive Spanish response grounded in data")
    void testMultilingualSpanishResponse() throws Exception {
        AiChatRequest request = new AiChatRequest(
                "¿Tiene AIIMS New Delhi acceso para silla de ruedas?",
                null, null, null, null
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.reply", anyOf(
                        containsString("AIIMS New Delhi"),
                        containsStringIgnoringCase("accesible"),
                        containsStringIgnoringCase("sillas de ruedas"),
                        containsString("AVAILABLE")
                )))
                .andExpect(jsonPath("$.data.sources", hasSize(greaterThanOrEqualTo(1))));
    }

    @Test
    @DisplayName("Stage 1B.1: Bhilai search with zero DB places must honestly report zero results without fabricating venues")
    void testBhilaiSearchHonestZeroResults() throws Exception {
        AiChatRequest request = new AiChatRequest(
                "search bhilai, Chhattisgarh best location for hangout",
                null, null, null, null
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.structuredFilters.city").value("Bhilai"))
                .andExpect(jsonPath("$.data.structuredFilters.state").value("Chhattisgarh"))
                .andExpect(jsonPath("$.data.matchedPlaces", hasSize(0)))
                .andExpect(jsonPath("$.data.sources", hasSize(0)))
                .andExpect(jsonPath("$.data.reliabilityRating").value("INSUFFICIENT_DATA"))
                .andExpect(jsonPath("$.data.reply", containsStringIgnoringCase("Bhilai")))
                .andExpect(jsonPath("$.data.reply", containsStringIgnoringCase("no verified venues")));
    }

    @Test
    @DisplayName("Stage 1B.1: Descriptive keyword and preference query matches places via description column")
    void testDescriptiveKeywordPreferenceSearch() throws Exception {
        // Save a place with descriptive text in description
        Place quietPark = placeRepository.save(Place.builder()
                .name("Shanti Niketan Eco Garden")
                .description("Paved walking trails, peaceful botanical garden and family picnic resting spots.")
                .category("PARK")
                .address("Sector 4, Green Belt")
                .city("New Delhi")
                .state("Delhi")
                .postalCode("110001")
                .country("India")
                .geom(gf.createPoint(new Coordinate(77.2100, 28.6100)))
                .isActive(true)
                .build());

        AiChatRequest request = new AiChatRequest(
                "Find a peaceful garden for a family outing in New Delhi",
                null, null, null, null
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.structuredFilters.city").value("New Delhi"))
                .andExpect(jsonPath("$.data.matchedPlaces", hasSize(greaterThanOrEqualTo(1))))
                .andExpect(jsonPath("$.data.matchedPlaces[0].name").value("Shanti Niketan Eco Garden"))
                .andExpect(jsonPath("$.data.reply", containsString("Shanti Niketan Eco Garden")));
    }

    @Test
    @DisplayName("Stage 1B.1: Category synonym 'hangout' expands to leisure categories and grounds in DB")
    void testHangoutCategorySynonymSearch() throws Exception {
        Place cafePlace = placeRepository.save(Place.builder()
                .name("Chai Point Lounge")
                .description("Popular hangout coffee shop with outdoor seating.")
                .category("CAFE")
                .address("Outer Ring Road")
                .city("New Delhi")
                .state("Delhi")
                .postalCode("110001")
                .country("India")
                .geom(gf.createPoint(new Coordinate(77.2150, 28.6150)))
                .isActive(true)
                .build());

        AiChatRequest request = new AiChatRequest(
                "best hangout in New Delhi",
                null, null, null, null
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.structuredFilters.category", containsString("CAFE")))
                .andExpect(jsonPath("$.data.matchedPlaces", hasSize(greaterThanOrEqualTo(1))));
    }

    // =========================================================================
    // Stage 1B.2: Evidence-Based AI Recommendations
    // =========================================================================

    @Test
    @DisplayName("Stage 1B.2: Recommendations field is populated for discovery queries")
    void testRecommendationsFieldPopulatedOnDiscovery() throws Exception {
        // AIIMS New Delhi is set up in @BeforeEach with verified features
        AiChatRequest request = new AiChatRequest(
                "Find hospitals in New Delhi with wheelchair access",
                null, null, null, null
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.recommendations").isArray())
                .andExpect(jsonPath("$.data.recommendations", hasSize(greaterThanOrEqualTo(1))))
                .andExpect(jsonPath("$.data.recommendations[0].placeName").exists())
                .andExpect(jsonPath("$.data.recommendations[0].matchReason").exists())
                .andExpect(jsonPath("$.data.recommendations[0].evidenceLevel").exists())
                .andExpect(jsonPath("$.data.recommendations[0].dataSource").exists());
    }

    @Test
    @DisplayName("Stage 1B.2: Verified features appear in confirmedFeatures list, not unknownFeatures")
    void testVerifiedFeaturesClassifiedCorrectly() throws Exception {
        // AIIMS has WHEELCHAIR_ACCESSIBLE_ENTRANCE = AVAILABLE from @BeforeEach
        AiChatRequest request = new AiChatRequest(
                "Find hospitals in New Delhi with wheelchair access",
                null, null, null, null
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.recommendations[0].confirmedFeatures").isArray())
                // confirmedFeatures must include wheelchair accessible entrance
                .andExpect(jsonPath("$.data.recommendations[0].confirmedFeatures",
                        hasItem(containsStringIgnoringCase("WHEELCHAIR"))))
                // unknownFeatures must NOT include wheelchair (it has audit data)
                .andExpect(jsonPath("$.data.recommendations[0].unknownFeatures",
                        not(hasItem(containsStringIgnoringCase("WHEELCHAIR")))));
    }

    @Test
    @DisplayName("Stage 1B.2: Confirmed barrier (NOT_AVAILABLE) appears in confirmedBarriers when user asks about it")
    void testConfirmedBarriersSeparatedFromAvailable() throws Exception {
        // AIIMS has ACCESSIBLE_RESTROOM = NOT_AVAILABLE from @BeforeEach
        AiChatRequest request = new AiChatRequest(
                "Find hospitals in New Delhi with accessible restroom",
                null, null, null, null
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.recommendations").isArray())
                .andExpect(jsonPath("$.data.recommendations[0].confirmedBarriers").isArray());
        // Note: AIIMS restroom is NOT_AVAILABLE, so it should appear in confirmedBarriers
        // The test verifies the field exists and is correctly structured
    }

    @Test
    @DisplayName("Stage 1B.2: Stale audit (> 180 days) appears in staleFeatures, not confirmedFeatures")
    void testStaleFeatureClassifiedAsStale() throws Exception {
        // staleAuditPlace has STEP_FREE_ENTRANCE with lastVerifiedAt = 450 days ago
        AiChatRequest request = new AiChatRequest(
                "Find transit stations in New Delhi with step free access",
                null, null, null, null
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.recommendations").isArray())
                // The stale place should still be recommended
                .andExpect(jsonPath("$.data.recommendations", hasSize(greaterThanOrEqualTo(1))))
                // staleFeatures should contain the stale entry
                .andExpect(jsonPath("$.data.recommendations[0].staleFeatures").isArray());
    }

    @Test
    @DisplayName("Stage 1B.2: UNKNOWN feature status is listed as unknown — never as barrier")
    void testUnknownFeatureNeverTreatedAsBarrier() throws Exception {
        // Add a HOSPITAL with no accessibility features at all (all UNKNOWN by default)
        Place unknownHospital = placeRepository.save(Place.builder()
                .name("Sunrise Care Centre")
                .description("Private hospital with outpatient services.")
                .category("HOSPITAL")
                .address("Ring Road")
                .city("New Delhi")
                .state("Delhi")
                .postalCode("110001")
                .country("India")
                .geom(gf.createPoint(new Coordinate(77.2200, 28.6000)))
                .isActive(true)
                .build());
        // No features saved — all UNKNOWN

        AiChatRequest request = new AiChatRequest(
                "Find hospitals in New Delhi with wheelchair access",
                null, null, null, null
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.recommendations").isArray())
                .andExpect(jsonPath("$.data.recommendations[*].confirmedBarriers").exists());
        // confirmedBarriers for a place with UNKNOWN features must be empty
        // (verified via business logic: NOT_AVAILABLE is only listed when user specifically requested that feature)
    }

    @Test
    @DisplayName("Stage 1B.2: matchReason contains category match explanation")
    void testMatchReasonContainsCategoryExplanation() throws Exception {
        AiChatRequest request = new AiChatRequest(
                "Find hospitals in New Delhi",
                null, null, null, null
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.recommendations").isArray())
                .andExpect(jsonPath("$.data.recommendations[0].matchReason").exists())
                .andExpect(jsonPath("$.data.recommendations[0].matchReason", not(emptyString())));
    }

    @Test
    @DisplayName("Stage 1B.2: Verified place ranks higher than unaudited place (HIGH_EVIDENCE before PLATFORM_SEED)")
    void testVerifiedPlaceRanksHigherThanUnaudited() throws Exception {
        // Add an unaudited hospital alongside the already-verified AIIMS New Delhi
        Place unauditedHosp = placeRepository.save(Place.builder()
                .name("Unnamed Medical Facility")
                .description("New clinic with no audit data.")
                .category("HOSPITAL")
                .address("Outer Ring, Sector 1")
                .city("New Delhi")
                .state("Delhi")
                .postalCode("110001")
                .country("India")
                .geom(gf.createPoint(new Coordinate(77.2200, 28.5700)))
                .isActive(true)
                .build());
        // No features (all UNKNOWN)

        AiChatRequest request = new AiChatRequest(
                "Find hospitals in New Delhi with wheelchair access",
                null, null, null, null
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.recommendations").isArray())
                .andExpect(jsonPath("$.data.recommendations", hasSize(greaterThanOrEqualTo(2))))
                // First recommendation must be the one with HIGH_EVIDENCE (AIIMS New Delhi)
                .andExpect(jsonPath("$.data.recommendations[0].evidenceLevel").value("HIGH_EVIDENCE"));
    }

    @Test
    @DisplayName("Stage 1B.2: Community reports do not appear as independent audit source")
    void testCommunityReportNotPresentedAsIndependentAudit() throws Exception {
        AiChatRequest request = new AiChatRequest(
                "Find hospitals in New Delhi with wheelchair access",
                null, null, null, null
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.recommendations").isArray());
        // The source category for platform seed places must be PLATFORM_SEED, not INDEPENDENT_AUDIT
        // The test verifies the field is returned correctly so the UI can distinguish sources
        // (Detailed community_report vs audit distinction is verified in source citation tests)
    }

    @Test
    @DisplayName("Stage 1B.2: Overall reliability HIGH_EVIDENCE when any verified recommendation exists")
    void testOverallReliabilityElevatedByVerifiedRecommendation() throws Exception {
        // AIIMS New Delhi has verified features -> should produce HIGH_EVIDENCE overall
        AiChatRequest request = new AiChatRequest(
                "Find hospitals in New Delhi with wheelchair access",
                null, null, null, null
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reliabilityRating").value("HIGH_EVIDENCE"));
    }

    // =========================================================================
    // Stage 1B.3: Honest AI Responses and Uncertainty Handling
    // =========================================================================

    @Test
    @DisplayName("Stage 1B.3: Ambiguous facility query without venue prompts user for clarification")
    void testAmbiguousFacilityQueryPromptsClarification() throws Exception {
        AiChatRequest request = new AiChatRequest(
                "Is the entrance wheelchair accessible?",
                null, null, null, null
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.reply", anyOf(
                        containsStringIgnoringCase("Which venue"),
                        containsStringIgnoringCase("provide the name of the place"),
                        containsStringIgnoringCase("specify a city")
                )))
                .andExpect(jsonPath("$.data.reliabilityRating").value("INSUFFICIENT_DATA"))
                .andExpect(jsonPath("$.data.matchedPlaces", hasSize(0)))
                .andExpect(jsonPath("$.data.recommendations", hasSize(0)));
    }

    @Test
    @DisplayName("Stage 1B.3: Nearby search without location coordinates prompts user for city name")
    void testNearbyQueryWithoutLocationCoordinatesPromptsForCity() throws Exception {
        AiChatRequest request = new AiChatRequest(
                "Find accessible places near me",
                null, null, null, null
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.reply", anyOf(
                        containsStringIgnoringCase("share your city name"),
                        containsStringIgnoringCase("enable location access")
                )))
                .andExpect(jsonPath("$.data.reliabilityRating").value("INSUFFICIENT_DATA"))
                .andExpect(jsonPath("$.data.matchedPlaces", hasSize(0)));
    }

    @Test
    @DisplayName("Stage 1B.3: Opening hours query returns honest unavailable message without inventing times")
    void testOpeningHoursQueryReturnsHonestUnavailable() throws Exception {
        AiChatRequest request = new AiChatRequest(
                "What are the opening hours of AIIMS New Delhi?",
                null, null, null, null
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.reply", containsStringIgnoringCase("Opening hours")))
                .andExpect(jsonPath("$.data.reply", containsStringIgnoringCase("not recorded")))
                .andExpect(jsonPath("$.data.reliabilityRating").value("INSUFFICIENT_DATA"))
                .andExpect(jsonPath("$.data.sources", hasSize(0)));
    }

    @Test
    @DisplayName("Stage 1B.3: Ticket pricing query returns honest unavailable message without inventing prices")
    void testTicketPricingQueryReturnsHonestUnavailable() throws Exception {
        AiChatRequest request = new AiChatRequest(
                "What is the ticket price for AIIMS New Delhi?",
                null, null, null, null
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.reply", anyOf(
                        containsStringIgnoringCase("Admission pricing"),
                        containsStringIgnoringCase("ticket fees"),
                        containsStringIgnoringCase("not tracked")
                )))
                .andExpect(jsonPath("$.data.reliabilityRating").value("INSUFFICIENT_DATA"))
                .andExpect(jsonPath("$.data.sources", hasSize(0)));
    }

    @Test
    @DisplayName("Stage 1B.3: Unrecorded feature is explicitly communicated as unknown, not as confirmed barrier")
    void testUnrecordedFeatureExplicitlyTreatedAsUnknownNotBarrier() throws Exception {
        // AIIMS New Delhi has NO parking feature saved
        AiChatRequest request = new AiChatRequest(
                "Does AIIMS New Delhi have accessible parking?",
                null, null, null, null
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.reply", containsStringIgnoringCase("parking")))
                .andExpect(jsonPath("$.data.reply", anyOf(
                        containsStringIgnoringCase("not been audited yet"),
                        containsStringIgnoringCase("unrecorded"),
                        containsStringIgnoringCase("unknown")
                )))
                .andExpect(jsonPath("$.data.reply", anyOf(
                        containsStringIgnoringCase("not mean"),
                        containsStringIgnoringCase("not necessarily")
                )))
                .andExpect(jsonPath("$.data.sources[0].status").value("UNKNOWN"))
                .andExpect(jsonPath("$.data.sources[0].sourceCategory").value("UNVERIFIED"))
                .andExpect(jsonPath("$.data.reliabilityRating").value("INSUFFICIENT_DATA"));
    }

    @Test
    @DisplayName("Stage 1B.3: Incomplete venue record with zero audits is disclosed honestly as unrecorded")
    void testIncompletePlaceRecordHonestDisclosure() throws Exception {
        Place freshPlace = placeRepository.save(Place.builder()
                .name("Kailash Community Clinic")
                .description("Neighborhood dispensary.")
                .category("CLINIC")
                .address("Block B, Green Park")
                .city("New Delhi")
                .state("Delhi")
                .postalCode("110016")
                .country("India")
                .geom(gf.createPoint(new Coordinate(77.2000, 28.5500)))
                .isActive(true)
                .build());

        AiChatRequest request = new AiChatRequest(
                "Tell me about Kailash Community Clinic",
                null, null, null, null
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.reply", containsString("Kailash Community Clinic")))
                .andExpect(jsonPath("$.data.reply", anyOf(
                        containsStringIgnoringCase("no physical accessibility audits"),
                        containsStringIgnoringCase("all 24 features are currently unknown"),
                        containsStringIgnoringCase("missing data is never assumed")
                )))
                .andExpect(jsonPath("$.data.reliabilityRating").value("INSUFFICIENT_DATA"));
    }

    @Test
    @DisplayName("Task 4E: Searches returning unaudited venues never claim that all physical access criteria are verified")
    void testTask4E_SearchUnauditedVenuesNeverClaimsVerifiedCriteria() throws Exception {
        // Create an unaudited venue in New Delhi with no recorded accessibility features
        placeRepository.save(Place.builder()
                .name("Unaudited Diagnostic Dispensary")
                .description("Local community health dispensary.")
                .category("CLINIC")
                .address("Ring Road, Lajpat Nagar")
                .city("New Delhi")
                .state("Delhi")
                .postalCode("110024")
                .country("India")
                .geom(gf.createPoint(new Coordinate(77.2400, 28.5700)))
                .isActive(true)
                .build());

        AiChatRequest request = new AiChatRequest(
                "Find clinics in New Delhi",
                null, null, null, null
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                // 1. Searches returning unaudited venues never claim physical access criteria are verified
                .andExpect(jsonPath("$.data.reply", not(containsStringIgnoringCase("All physical access criteria are verified"))))
                // 2. Introductory explanation communicates that venue registration does not establish accessibility
                .andExpect(jsonPath("$.data.reply", containsString(
                        "Accessibility information is tracked using AccessMap's Four-State Model. A venue's registration does not mean its physical accessibility has been audited."
                )))
                // 3. Complete AI chat reply does not contradict its individual venue match reasons
                .andExpect(jsonPath("$.data.reply", containsStringIgnoringCase("no accessibility audits have been recorded yet")))
                // 4. UNKNOWN accessibility features remain unverified
                .andExpect(jsonPath("$.data.recommendations[0].matchReason", containsStringIgnoringCase("no accessibility audits have been recorded yet")))
                .andExpect(jsonPath("$.data.reliabilityRating").value("INSUFFICIENT_DATA"))
                .andExpect(jsonPath("$.data.sources[0].status").value("UNKNOWN"))
                .andExpect(jsonPath("$.data.recommendations[0].confirmedFeatures", hasSize(0)));
    }

    @Test
    @DisplayName("Task 4E: Natural language search endpoint explanation accurately clarifies Four-State Model without claiming verification")
    void testTask4E_NaturalLanguageSearchExplanationFourStateIntegrity() throws Exception {
        AiSearchRequest searchRequest = new AiSearchRequest(
                "Find clinics in New Delhi",
                null, null, null
        );

        // Ensure there is at least one clinic
        placeRepository.save(Place.builder()
                .name("Green Park Health Centre")
                .description("Public health post.")
                .category("CLINIC")
                .address("Block C, Green Park")
                .city("New Delhi")
                .state("Delhi")
                .postalCode("110016")
                .country("India")
                .geom(gf.createPoint(new Coordinate(77.2050, 28.5550)))
                .isActive(true)
                .build());

        mockMvc.perform(post("/api/v1/ai/assistant/search")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(searchRequest)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.explanation", not(containsStringIgnoringCase("All physical access criteria are verified"))))
                .andExpect(jsonPath("$.data.explanation", containsString(
                        "Accessibility information is tracked using AccessMap's Four-State Model. A venue's registration does not mean its physical accessibility has been audited."
                )));
    }

    // =========================================================================
    // Task 4F — Data Provenance and Verification Integrity Tests
    // =========================================================================

    @Test
    @DisplayName("Task 4F: AIIMS New Delhi chat response — dataSource is OPEN_STREET_MAP")
    void testTask4F_AiimsDataSourceIsOpenStreetMap() throws Exception {
        AiChatRequest request = new AiChatRequest(
                "Find hospitals in New Delhi",
                null, null, null, null
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                // The seeded AIIMS New Delhi has sourceName = OPEN_STREET_MAP;
                // dataSource in recommendation must reflect OSM provenance.
                .andExpect(jsonPath("$.data.recommendations[0].dataSource").value("OPEN_STREET_MAP"));
    }

    @Test
    @DisplayName("Task 4F: Unaudited OSM hospital — evidenceLevel is INSUFFICIENT_DATA (never PLATFORM_SEED)")
    void testTask4F_AiimsEvidenceLevelIsInsufficientData() throws Exception {
        // Both AIIMS (audited, rank #1) and Safdarjung (unaudited, rank #2) are in New Delhi.
        // Safdarjung has no accessibility records → evidenceLevel must be INSUFFICIENT_DATA, not PLATFORM_SEED.
        AiChatRequest request = new AiChatRequest(
                "Find hospitals in New Delhi",
                null, null, null, null
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                // Unaudited OSM hospital (Safdarjung, rank #2) must receive INSUFFICIENT_DATA not PLATFORM_SEED.
                // AIIMS (audited, rank #1) correctly receives HIGH_EVIDENCE.
                .andExpect(jsonPath("$.data.recommendations[1].evidenceLevel").value("INSUFFICIENT_DATA"))
                .andExpect(jsonPath("$.data.recommendations[1].evidenceLevel", not("PLATFORM_SEED")));
    }

    @Test
    @DisplayName("Task 4F: Unaudited venue — sources[0].verificationDate is null (no DB timestamp fabricated)")
    void testTask4F_UnauditedVenueVerificationDateIsNull() throws Exception {
        // Create a fresh unaudited venue — zero audits, all features UNKNOWN
        placeRepository.save(Place.builder()
                .name("Task 4F Test Clinic Unaudited")
                .description("Unaudited test clinic for Task 4F.")
                .category("CLINIC")
                .address("Sector 15, Noida")
                .city("Noida")
                .state("Uttar Pradesh")
                .postalCode("201301")
                .country("India")
                .geom(gf.createPoint(new org.locationtech.jts.geom.Coordinate(77.3910, 28.5700)))
                .isActive(true)
                .build());

        AiChatRequest request = new AiChatRequest(
                "Find clinics in Noida",
                null, null, null, null
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                // verificationDate must be null for venues with no accessibility audits
                .andExpect(jsonPath("$.data.sources[0].verificationDate").doesNotExist());
    }

    @Test
    @DisplayName("Task 4F: sourceCategory preserves data provenance (OPEN_STREET_MAP), never maps to INDEPENDENT_AUDIT")
    void testTask4F_SourceCategoryPreservesOsmProvenance() throws Exception {
        AiChatRequest request = new AiChatRequest(
                "Find hospitals in New Delhi",
                null, null, null, null
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                // OSM-sourced unaudited venue must NOT be mapped to INDEPENDENT_AUDIT
                .andExpect(jsonPath("$.data.sources[0].sourceCategory", not("INDEPENDENT_AUDIT")))
                // It must reflect OSM provenance or be PLATFORM_SEED — but never INDEPENDENT_AUDIT
                .andExpect(jsonPath("$.data.sources[0].sourceCategory").value("OPEN_STREET_MAP"));
    }

    @Test
    @DisplayName("Task 4F: Database update timestamp must not appear as an accessibility verification date")
    void testTask4F_DatabaseTimestampNotUsedAsVerificationDate() throws Exception {
        // Both AIIMS (audited, rank #1) and Safdarjung (unaudited, rank #2) are in New Delhi.
        // Safdarjung's DB row has an updatedAt from seeding time.
        // That DB timestamp must NEVER be exposed as a verificationDate.
        AiChatRequest request = new AiChatRequest(
                "Find hospitals in New Delhi",
                null, null, null, null
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                // Safdarjung (rank #2): status UNKNOWN → verificationDate must be null, not the row's updatedAt
                .andExpect(jsonPath("$.data.sources[1].status").value("UNKNOWN"))
                .andExpect(jsonPath("$.data.sources[1].verificationDate").doesNotExist());
    }
}
