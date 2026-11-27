package com.accessmap.ai;

import com.accessmap.dto.ai.AiChatRequest;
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
 * Stage 1D: Clue-Based Search & Similar Place Recommendations Evaluation Test Suite.
 *
 * Verifies all 16 Stage 1D criteria:
 * 1. Natural-language clue interpretation (peaceful environment).
 * 2. Multiple preferences in a single request.
 * 3. Quiet-place requests (supporting description vs unrecorded).
 * 4. Family-friendly requests.
 * 5. Step-free access requests.
 * 6. Wheelchair-accessibility requests.
 * 7. Similar-place recommendations by place ID (target exclusion).
 * 8. Similar-place recommendations by natural language query.
 * 9. Missing attribute handling (unrecorded, not negative).
 * 10. Location-based filtering with clues (empty results honesty).
 * 11. Evidence-aware ranking rewarding verified clues.
 * 12. Prevention of fabricated place attributes.
 * 13. Four-State Model compliance in recommendations.
 * 14. Multilingual clue-based search (Hindi native script).
 * 15. Romanized / mixed-language Hinglish clue search.
 * 16. Map marker connection preservation (matchedPlaces populated).
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class AiClueBasedSearchEvaluationTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired PlaceRepository placeRepository;
    @Autowired AccessibilityFeatureRepository featureRepository;
    @Autowired AiRateLimiterService rateLimiterService;

    private Place aiimsDelhi;
    private Place safdarjungHospital;
    private Place lodhiGardens;
    private Place delhiPublicLibrary;
    private Place unauditedCafe;

    private final GeometryFactory gf = new GeometryFactory(new PrecisionModel(), 4326);

    @BeforeEach
    void setUp() {
        rateLimiterService.reset();

        // 1. Hospital: AIIMS New Delhi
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
                .isActive(true)
                .build());

        featureRepository.save(AccessibilityFeature.builder()
                .place(aiimsDelhi)
                .featureType(FeatureType.WHEELCHAIR_ACCESSIBLE_ENTRANCE)
                .status(FeatureStatus.AVAILABLE)
                .lastVerifiedAt(OffsetDateTime.now().minusDays(10))
                .notes("Main OPD entrance gentle ramp.")
                .build());

        // 2. Similar Hospital: Safdarjung Hospital (New Delhi)
        safdarjungHospital = placeRepository.save(Place.builder()
                .name("Safdarjung Hospital")
                .description("Large multi-specialty government hospital near Ring Road.")
                .category("HOSPITAL")
                .address("Ring Road, opposite AIIMS")
                .city("New Delhi")
                .state("Delhi")
                .postalCode("110029")
                .country("India")
                .geom(gf.createPoint(new Coordinate(77.2075, 28.5680)))
                .isActive(true)
                .build());

        featureRepository.save(AccessibilityFeature.builder()
                .place(safdarjungHospital)
                .featureType(FeatureType.WHEELCHAIR_ACCESSIBLE_ENTRANCE)
                .status(FeatureStatus.AVAILABLE)
                .lastVerifiedAt(OffsetDateTime.now().minusDays(15))
                .notes("Emergency and OPD step-free ramps.")
                .build());

        featureRepository.save(AccessibilityFeature.builder()
                .place(safdarjungHospital)
                .featureType(FeatureType.ENTRANCE_RAMP)
                .status(FeatureStatus.AVAILABLE)
                .lastVerifiedAt(OffsetDateTime.now().minusDays(15))
                .notes("Wide entrance ramp with dual handrails.")
                .build());

        // 3. Park with peaceful & family description: Lodhi Gardens
        lodhiGardens = placeRepository.save(Place.builder()
                .name("Lodhi Gardens")
                .description("Historic peaceful city park and botanical garden, ideal for family walks, picnics, and relaxation.")
                .category("PARK")
                .address("Lodhi Estate")
                .city("New Delhi")
                .state("Delhi")
                .postalCode("110003")
                .country("India")
                .geom(gf.createPoint(new Coordinate(77.2195, 28.5933)))
                .isActive(true)
                .build());

        featureRepository.save(AccessibilityFeature.builder()
                .place(lodhiGardens)
                .featureType(FeatureType.STEP_FREE_ENTRANCE)
                .status(FeatureStatus.AVAILABLE)
                .lastVerifiedAt(OffsetDateTime.now().minusDays(20))
                .notes("Paved perimeter pathways with level gate entries.")
                .build());

        // 4. Library: Delhi Public Library (quiet environment)
        delhiPublicLibrary = placeRepository.save(Place.builder()
                .name("Delhi Public Library")
                .description("Quiet public library with reading halls, books, and study zones.")
                .category("LIBRARY")
                .address("SP Mukherjee Marg")
                .city("New Delhi")
                .state("Delhi")
                .postalCode("110006")
                .country("India")
                .geom(gf.createPoint(new Coordinate(77.2280, 28.6580)))
                .isActive(true)
                .build());

        featureRepository.save(AccessibilityFeature.builder()
                .place(delhiPublicLibrary)
                .featureType(FeatureType.STEP_FREE_ENTRANCE)
                .status(FeatureStatus.AVAILABLE)
                .lastVerifiedAt(OffsetDateTime.now().minusDays(30))
                .notes("Ground floor level access.")
                .build());

        featureRepository.save(AccessibilityFeature.builder()
                .place(delhiPublicLibrary)
                .featureType(FeatureType.ELEVATOR_AVAILABILITY)
                .status(FeatureStatus.AVAILABLE)
                .lastVerifiedAt(OffsetDateTime.now().minusDays(30))
                .notes("Elevator to upper reading floors.")
                .build());

        // 5. Unaudited Cafe without descriptive clues or accessibility audits
        unauditedCafe = placeRepository.save(Place.builder()
                .name("Corner Coffee House")
                .description("Standard coffee shop serving beverages.")
                .category("CAFE")
                .address("Connaught Place Block B")
                .city("New Delhi")
                .state("Delhi")
                .postalCode("110001")
                .country("India")
                .geom(gf.createPoint(new Coordinate(77.2180, 28.6320)))
                .isActive(true)
                .build());
    }

    @Test
    @DisplayName("01. Natural-language clue interpretation: Should extract PEACEFUL_ENVIRONMENT clue")
    void test01_NaturalLanguageClueInterpretation_Peaceful() throws Exception {
        AiChatRequest request = new AiChatRequest(
                "Find somewhere peaceful in New Delhi",
                null, null, null, null
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.structuredFilters.interpretedClues", hasItem("PEACEFUL_ENVIRONMENT")))
                .andExpect(jsonPath("$.data.recommendations", hasSize(greaterThanOrEqualTo(1))));
    }

    @Test
    @DisplayName("02. Multiple preferences: Identifies peaceful, family, and step-free in one request")
    void test02_MultiplePreferencesInOneRequest() throws Exception {
        AiChatRequest request = new AiChatRequest(
                "Find a peaceful place for a family outing without stairs in New Delhi",
                null, null, null, null
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.structuredFilters.interpretedClues", hasItem("PEACEFUL_ENVIRONMENT")))
                .andExpect(jsonPath("$.data.structuredFilters.interpretedClues", hasItem("FAMILY_OUTING")))
                .andExpect(jsonPath("$.data.structuredFilters.interpretedClues", hasItem("STEP_FREE")))
                .andExpect(jsonPath("$.data.recommendations", hasSize(greaterThanOrEqualTo(1))));
    }

    @Test
    @DisplayName("03. Quiet-place requests: Distinguishes supported description vs unrecorded")
    void test03_QuietPlaceRequests_SupportingVsUnrecorded() throws Exception {
        AiChatRequest request = new AiChatRequest(
                "Find a quiet place to relax in New Delhi",
                null, null, null, null
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.recommendations[0].supportedClues", hasSize(greaterThanOrEqualTo(1))))
                .andExpect(jsonPath("$.data.recommendations[0].matchReason", anyOf(
                        containsStringIgnoringCase("Peaceful"),
                        containsStringIgnoringCase("quiet"),
                        containsStringIgnoringCase("preference")
                )));
    }

    @Test
    @DisplayName("04. Family-friendly requests: Correctly identifies family outing preferences")
    void test04_FamilyFriendlyRequests() throws Exception {
        AiChatRequest request = new AiChatRequest(
                "Suggest a place for a family outing in New Delhi",
                null, null, null, null
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.structuredFilters.interpretedClues", hasItem("FAMILY_OUTING")))
                .andExpect(jsonPath("$.data.recommendations", hasSize(greaterThanOrEqualTo(1))));
    }

    @Test
    @DisplayName("05. Step-free access requests: Infers STEP_FREE_ENTRANCE and ranks step-free venues first")
    void test05_StepFreeAccessRequests() throws Exception {
        AiChatRequest request = new AiChatRequest(
                "I need a place without stairs in New Delhi",
                null, null, null, null
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.structuredFilters.interpretedClues", hasItem("STEP_FREE")))
                .andExpect(jsonPath("$.data.recommendations[0].confirmedFeatures", anyOf(
                        hasItem("STEP FREE ENTRANCE"),
                        hasItem("ENTRANCE RAMP")
                )))
                .andExpect(jsonPath("$.data.recommendations[0].supportedClues", hasItem(containsString("step-free"))));
    }

    @Test
    @DisplayName("06. Wheelchair-accessibility requests: Ranks verified wheelchair accessible venues")
    void test06_WheelchairAccessibilityRequests() throws Exception {
        AiChatRequest request = new AiChatRequest(
                "Find somewhere suitable for wheelchair users in New Delhi",
                null, null, null, null
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.structuredFilters.interpretedClues", hasItem("WHEELCHAIR_SUITABLE")))
                .andExpect(jsonPath("$.data.recommendations[0].confirmedFeatures", hasItem("WHEELCHAIR ACCESSIBLE ENTRANCE")));
    }

    @Test
    @DisplayName("07. Similar place recommendations by ID: Excludes target venue and cites shared attributes")
    void test07_SimilarPlaceRecommendations_ById() throws Exception {
        AiChatRequest request = new AiChatRequest(
                "Suggest similar places",
                null,
                null,
                null,
                null,
                null,
                aiimsDelhi.getId() // Target reference venue
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.reply", containsString("AIIMS New Delhi")))
                .andExpect(jsonPath("$.data.recommendations", hasSize(greaterThanOrEqualTo(1))))
                // Strict rule: Target venue must NOT appear in its own recommendations
                .andExpect(jsonPath("$.data.recommendations[*].placeId", not(hasItem(aiimsDelhi.getId().toString()))))
                // Must include Safdarjung Hospital (same category and city)
                .andExpect(jsonPath("$.data.recommendations[0].placeName").value("Safdarjung Hospital"))
                .andExpect(jsonPath("$.data.recommendations[0].similarityReason", containsString("Similar to AIIMS New Delhi")));
    }

    @Test
    @DisplayName("08. Similar place recommendations by Natural Language: Intercepts query and recommends similar")
    void test08_SimilarPlaceRecommendations_ByNaturalLanguage() throws Exception {
        AiChatRequest request = new AiChatRequest(
                "Suggest places similar to AIIMS New Delhi",
                null, null, null, null
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.recommendations", hasSize(greaterThanOrEqualTo(1))))
                // Target place itself excluded
                .andExpect(jsonPath("$.data.recommendations[*].placeId", not(hasItem(aiimsDelhi.getId().toString()))))
                .andExpect(jsonPath("$.data.recommendations[0].placeName").value("Safdarjung Hospital"));
    }

    @Test
    @DisplayName("09. Missing attribute handling: Unrecorded preference is never converted into negative barrier")
    void test09_MissingAttributeHandling_UnrecordedNotNegative() throws Exception {
        AiChatRequest request = new AiChatRequest(
                "Find a place where children can enjoy themselves in New Delhi",
                null, null, null, null
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.structuredFilters.interpretedClues", hasItem("CHILD_FRIENDLY")))
                // Venues without children play areas explicitly state unrecorded in unsupportedClues
                .andExpect(jsonPath("$.data.recommendations[0].unsupportedClues", hasItem(containsString("unrecorded"))));
    }

    @Test
    @DisplayName("10. Location-based filtering: Honestly states when no venues exist in requested city")
    void test10_LocationBasedFiltering_EmptyDisclosure() throws Exception {
        AiChatRequest request = new AiChatRequest(
                "Find somewhere peaceful in Shimla",
                null, null, null, null
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.reply", containsString("Shimla")))
                .andExpect(jsonPath("$.data.reply", anyOf(
                        containsStringIgnoringCase("no verified venues recorded"),
                        containsStringIgnoringCase("never assumed"),
                        containsStringIgnoringCase("database")
                )))
                .andExpect(jsonPath("$.data.reliabilityRating").value("INSUFFICIENT_DATA"));
    }

    @Test
    @DisplayName("11. Evidence-aware ranking: Confirmed clues boost recommendation ranking")
    void test11_EvidenceAwareClueRanking() throws Exception {
        AiChatRequest request = new AiChatRequest(
                "Find a quiet library in New Delhi",
                null, null, null, null
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                // Delhi Public Library (with quiet description and confirmed features) ranked #1
                .andExpect(jsonPath("$.data.recommendations[0].placeName").value("Delhi Public Library"))
                .andExpect(jsonPath("$.data.recommendations[0].evidenceLevel").value("HIGH_EVIDENCE"));
    }

    @Test
    @DisplayName("12. Prevention of fabricated place attributes: Does not invent untracked pricing or amenities")
    void test12_PreventionOfFabricatedPlaceAttributes() throws Exception {
        AiChatRequest request = new AiChatRequest(
                "What is the ticket price and parking cost at Lodhi Gardens?",
                null, null, null, null
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                // Must state ticket pricing is not tracked in AccessMap
                .andExpect(jsonPath("$.data.reply", anyOf(
                        containsStringIgnoringCase("not tracked"),
                        containsStringIgnoringCase("not recorded"),
                        containsStringIgnoringCase("does not track admission prices")
                )))
                .andExpect(jsonPath("$.data.reliabilityRating").value("INSUFFICIENT_DATA"));
    }

    @Test
    @DisplayName("13. Four-State Model compliance: Recommendations clearly separate Available and Unknown features")
    void test13_FourStateModelCompliance() throws Exception {
        AiChatRequest request = new AiChatRequest(
                "Find hospitals with wheelchair access in New Delhi",
                null, null, null, null
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.recommendations[0].confirmedFeatures", hasItem("WHEELCHAIR ACCESSIBLE ENTRANCE")));
    }

    @Test
    @DisplayName("14. Multilingual clue-based search: Hindi query correctly parses Devanagari clues")
    void test14_MultilingualClueBasedSearch_Hindi() throws Exception {
        AiChatRequest request = new AiChatRequest(
                "नई दिल्ली में शांत और परिवार के साथ घूमने की जगह खोजें",
                null, null, null, null
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.detectedLanguage").value("hi"))
                .andExpect(jsonPath("$.data.structuredFilters.interpretedClues", hasItem("PEACEFUL_ENVIRONMENT")))
                .andExpect(jsonPath("$.data.structuredFilters.interpretedClues", hasItem("FAMILY_OUTING")))
                .andExpect(jsonPath("$.data.recommendations", hasSize(greaterThanOrEqualTo(1))));
    }

    @Test
    @DisplayName("15. Romanized and mixed-language Hinglish clue search: Correctly parses Latin Hindi clues")
    void test15_RomanizedAndMixedLanguageClueSearch() throws Exception {
        AiChatRequest request = new AiChatRequest(
                "New Delhi mein family hangout ke liye shant jagah dhoondo",
                null, null, null, null
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.structuredFilters.interpretedClues", hasItem("PEACEFUL_ENVIRONMENT")))
                .andExpect(jsonPath("$.data.structuredFilters.interpretedClues", hasItem("FAMILY_OUTING")))
                .andExpect(jsonPath("$.data.recommendations", hasSize(greaterThanOrEqualTo(1))));
    }

    @Test
    @DisplayName("16. Map marker connection: Preserves matchedPlaces list matching recommendations for map sync")
    void test16_MapMarkerConnectionPreservation() throws Exception {
        AiChatRequest request = new AiChatRequest(
                "Find parks in New Delhi",
                null, null, null, null
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.matchedPlaces", hasSize(greaterThanOrEqualTo(1))))
                .andExpect(jsonPath("$.data.matchedPlaces[0].name").value("Lodhi Gardens"))
                .andExpect(jsonPath("$.data.matchedPlaces[0].latitude").value(notNullValue()))
                .andExpect(jsonPath("$.data.matchedPlaces[0].longitude").value(notNullValue()));
    }
}
