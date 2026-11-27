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

import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Stage 1C: Comprehensive Multilingual AI & Indian Regional Language Adaptation Test Suite.
 *
 * Verifies that AccessMap AI Assistant supports 13 language modes:
 * 1. Hindi (hi)
 * 2. Bengali (bn)
 * 3. Odia (or)
 * 4. Tamil (ta)
 * 5. Telugu (te)
 * 6. Marathi (mr)
 * 7. Gujarati (gu)
 * 8. Punjabi (pa)
 * 9. Kannada (kn)
 * 10. Malayalam (ml)
 * 11. Urdu (ur)
 * 12. English (en)
 * 13. Hinglish (hi-Latn)
 *
 * Tests:
 * - Native script language detection
 * - Romanized / mixed Hinglish input handling
 * - Explicit language preference override
 * - Preservation of place names and identifiers across all languages
 * - Grounded database retrieval with Indian script keywords
 * - Evidence tier preservation across languages (HIGH_EVIDENCE / sources)
 * - Anti-hallucination and honest uncertainty across languages
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class AiMultilingualEvaluationTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired PlaceRepository placeRepository;
    @Autowired AccessibilityFeatureRepository featureRepository;
    @Autowired AiRateLimiterService rateLimiterService;

    private Place aiimsDelhi;
    private final GeometryFactory gf = new GeometryFactory(new PrecisionModel(), 4326);

    @BeforeEach
    void setUp() {
        rateLimiterService.reset();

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
    }

    @Test
    @DisplayName("Stage 1C - Test 1: Hindi native script query returns Hindi response with Devanagari text")
    void test1_HindiNativeScriptQuery() throws Exception {
        AiChatRequest request = new AiChatRequest(
                "क्या AIIMS New Delhi में व्हीलचेयर रैंप उपलब्ध है?",
                null, null, null, null
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.detectedLanguage").value("hi"))
                .andExpect(jsonPath("$.data.reply", containsString("AIIMS New Delhi")))
                .andExpect(jsonPath("$.data.reply", containsString("सत्यापित")))
                .andExpect(jsonPath("$.data.reply", containsString("AVAILABLE")))
                .andExpect(jsonPath("$.data.sources", hasSize(greaterThanOrEqualTo(1))));
    }

    @Test
    @DisplayName("Stage 1C - Test 2: Romanized Hindi query returns Hinglish response with Roman script")
    void test2_RomanizedHindiQuery() throws Exception {
        AiChatRequest request = new AiChatRequest(
                "kya AIIMS New Delhi me wheelchair ramp available hai?",
                null, null, null, null
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.detectedLanguage").value("hinglish"))
                .andExpect(jsonPath("$.data.reply", containsString("AIIMS New Delhi")))
                .andExpect(jsonPath("$.data.reply", anyOf(
                        containsString("AVAILABLE"),
                        containsString("verified")
                )))
                .andExpect(jsonPath("$.data.sources", hasSize(greaterThanOrEqualTo(1))));
    }

    @Test
    @DisplayName("Stage 1C - Test 3: Mixed Hinglish query detects Hinglish communication style")
    void test3_HinglishMixedQuery() throws Exception {
        AiChatRequest request = new AiChatRequest(
                "Find hospitals near me Delhi mein chahiye",
                null, null, null, null
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.detectedLanguage").value("hinglish"));
    }

    @Test
    @DisplayName("Stage 1C - Test 4: Bengali native script query returns Bengali response")
    void test4_BengaliNativeScriptQuery() throws Exception {
        AiChatRequest request = new AiChatRequest(
                "AIIMS New Delhi-তে কি হুইলচেয়ার র‍্যাম্প আছে?",
                null, null, null, null
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.detectedLanguage").value("bn"))
                .andExpect(jsonPath("$.data.reply", containsString("AIIMS New Delhi")))
                .andExpect(jsonPath("$.data.reply", containsString("AVAILABLE")))
                .andExpect(jsonPath("$.data.sources", hasSize(greaterThanOrEqualTo(1))));
    }

    @Test
    @DisplayName("Stage 1C - Test 5: Odia native script query returns Odia response")
    void test5_OdiaNativeScriptQuery() throws Exception {
        AiChatRequest request = new AiChatRequest(
                "AIIMS New Delhi ରେ କଣ ହ୍ୱିଲଚେୟାର ରାମ୍ପ ଅଛି?",
                null, null, null, null
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.detectedLanguage").value("or"))
                .andExpect(jsonPath("$.data.reply", containsString("AIIMS New Delhi")))
                .andExpect(jsonPath("$.data.reply", containsString("AVAILABLE")))
                .andExpect(jsonPath("$.data.sources", hasSize(greaterThanOrEqualTo(1))));
    }

    @Test
    @DisplayName("Stage 1C - Test 6: Tamil native script query returns Tamil response")
    void test6_TamilNativeScriptQuery() throws Exception {
        AiChatRequest request = new AiChatRequest(
                "AIIMS New Delhi-ல் சக்கர நாற்காலி சாய்வுதளம் உள்ளதா?",
                null, null, null, null
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.detectedLanguage").value("ta"))
                .andExpect(jsonPath("$.data.reply", containsString("AIIMS New Delhi")))
                .andExpect(jsonPath("$.data.reply", containsString("AVAILABLE")))
                .andExpect(jsonPath("$.data.sources", hasSize(greaterThanOrEqualTo(1))));
    }

    @Test
    @DisplayName("Stage 1C - Test 7: Telugu native script query returns Telugu response")
    void test7_TeluguNativeScriptQuery() throws Exception {
        AiChatRequest request = new AiChatRequest(
                "AIIMS New Delhi లో వీల్ చైర్ ర్యాంప్ అందుబాటులో ఉందా?",
                null, null, null, null
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.detectedLanguage").value("te"))
                .andExpect(jsonPath("$.data.reply", containsString("AIIMS New Delhi")))
                .andExpect(jsonPath("$.data.reply", containsString("AVAILABLE")))
                .andExpect(jsonPath("$.data.sources", hasSize(greaterThanOrEqualTo(1))));
    }

    @Test
    @DisplayName("Stage 1C - Test 8: Marathi native script query returns Marathi response with distinctive grammar")
    void test8_MarathiNativeScriptQuery() throws Exception {
        AiChatRequest request = new AiChatRequest(
                "AIIMS New Delhi मध्ये रॅम्प आणि लिफ्टची सुविधा उपलब्ध आहे का?",
                null, null, null, null
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.detectedLanguage").value("mr"))
                .andExpect(jsonPath("$.data.reply", containsString("AIIMS New Delhi")))
                .andExpect(jsonPath("$.data.reply", containsString("AVAILABLE")))
                .andExpect(jsonPath("$.data.sources", hasSize(greaterThanOrEqualTo(1))));
    }

    @Test
    @DisplayName("Stage 1C - Test 9: Gujarati native script query returns Gujarati response")
    void test9_GujaratiNativeScriptQuery() throws Exception {
        AiChatRequest request = new AiChatRequest(
                "શું AIIMS New Delhi માં વ્હીલચેર રેમ્પ ઉપલબ્ધ છે?",
                null, null, null, null
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.detectedLanguage").value("gu"))
                .andExpect(jsonPath("$.data.reply", containsString("AIIMS New Delhi")))
                .andExpect(jsonPath("$.data.reply", containsString("AVAILABLE")))
                .andExpect(jsonPath("$.data.sources", hasSize(greaterThanOrEqualTo(1))));
    }

    @Test
    @DisplayName("Stage 1C - Test 10: Punjabi Gurmukhi script query returns Punjabi response")
    void test10_PunjabiNativeScriptQuery() throws Exception {
        AiChatRequest request = new AiChatRequest(
                "ਕੀ AIIMS New Delhi ਵਿੱਚ ਵ੍ਹੀਲਚੇਅਰ ਰੈਂਪ ਉਪਲਬਧ ਹੈ?",
                null, null, null, null
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.detectedLanguage").value("pa"))
                .andExpect(jsonPath("$.data.reply", containsString("AIIMS New Delhi")))
                .andExpect(jsonPath("$.data.reply", containsString("AVAILABLE")))
                .andExpect(jsonPath("$.data.sources", hasSize(greaterThanOrEqualTo(1))));
    }

    @Test
    @DisplayName("Stage 1C - Test 11: Kannada native script query returns Kannada response")
    void test11_KannadaNativeScriptQuery() throws Exception {
        AiChatRequest request = new AiChatRequest(
                "AIIMS New Delhi ನಲ್ಲಿ ಗಾಲಿಕುರ್ಚಿ ಇಳಿಜಾರು ಲಭ್ಯವಿದೆಯೇ?",
                null, null, null, null
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.detectedLanguage").value("kn"))
                .andExpect(jsonPath("$.data.reply", containsString("AIIMS New Delhi")))
                .andExpect(jsonPath("$.data.reply", containsString("AVAILABLE")))
                .andExpect(jsonPath("$.data.sources", hasSize(greaterThanOrEqualTo(1))));
    }

    @Test
    @DisplayName("Stage 1C - Test 12: Malayalam native script query returns Malayalam response")
    void test12_MalayalamNativeScriptQuery() throws Exception {
        AiChatRequest request = new AiChatRequest(
                "AIIMS New Delhi-ൽ വീൽചെയർ റാംപ് ലഭ്യമാണോ?",
                null, null, null, null
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.detectedLanguage").value("ml"))
                .andExpect(jsonPath("$.data.reply", containsString("AIIMS New Delhi")))
                .andExpect(jsonPath("$.data.reply", containsString("AVAILABLE")))
                .andExpect(jsonPath("$.data.sources", hasSize(greaterThanOrEqualTo(1))));
    }

    @Test
    @DisplayName("Stage 1C - Test 13: Urdu native script query returns Urdu response")
    void test13_UrduNativeScriptQuery() throws Exception {
        AiChatRequest request = new AiChatRequest(
                "کیا AIIMS New Delhi میں وہیل چیئر ریمپ دستیاب ہے؟",
                null, null, null, null
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.detectedLanguage").value("ur"))
                .andExpect(jsonPath("$.data.reply", containsString("AIIMS New Delhi")))
                .andExpect(jsonPath("$.data.reply", containsString("AVAILABLE")))
                .andExpect(jsonPath("$.data.sources", hasSize(greaterThanOrEqualTo(1))));
    }

    @Test
    @DisplayName("Stage 1C - Test 14: English query returns English response with en language code")
    void test14_EnglishQuery() throws Exception {
        AiChatRequest request = new AiChatRequest(
                "Does AIIMS New Delhi have a wheelchair accessible entrance?",
                null, null, null, null
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.detectedLanguage").value("en"))
                .andExpect(jsonPath("$.data.reply", containsString("AIIMS New Delhi")))
                .andExpect(jsonPath("$.data.reply", containsString("AVAILABLE")))
                .andExpect(jsonPath("$.data.sources", hasSize(greaterThanOrEqualTo(1))));
    }

    @Test
    @DisplayName("Stage 1C - Test 15: Explicit preferredLanguage 'hi' overrides English text to return Hindi")
    void test15_ExplicitLanguageSelectionHindi() throws Exception {
        AiChatRequest request = new AiChatRequest(
                "Does AIIMS New Delhi have a wheelchair entrance?",
                null, null, null, null, "hi"
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.detectedLanguage").value("hi"))
                .andExpect(jsonPath("$.data.reply", containsString("AIIMS New Delhi")))
                .andExpect(jsonPath("$.data.reply", containsString("सत्यापित")));
    }

    @Test
    @DisplayName("Stage 1C - Test 16: Explicit preferredLanguage 'ta' overrides English text to return Tamil")
    void test16_ExplicitLanguageSelectionTamil() throws Exception {
        AiChatRequest request = new AiChatRequest(
                "Does AIIMS New Delhi have wheelchair access?",
                null, null, null, null, "ta"
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.detectedLanguage").value("ta"))
                .andExpect(jsonPath("$.data.reply", containsString("AIIMS New Delhi")))
                .andExpect(jsonPath("$.data.reply", containsString("AVAILABLE")));
    }

    @Test
    @DisplayName("Stage 1C - Test 17: Unrecorded venue honesty in Hindi does not fabricate records")
    void test17_UnrecordedPlaceHonestyHindi() throws Exception {
        AiChatRequest request = new AiChatRequest(
                "क्या City Public School में व्हीलचेयर रैंप है?",
                null, null, null, null
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.detectedLanguage").value("hi"))
                .andExpect(jsonPath("$.data.reliabilityRating").value("INSUFFICIENT_DATA"))
                .andExpect(jsonPath("$.data.reply", containsString("City Public School")))
                .andExpect(jsonPath("$.data.reply", containsString("AccessMap")));
    }

    @Test
    @DisplayName("Stage 1C - Test 18: Ambiguous query in Bengali prompts localized clarification")
    void test18_AmbiguousQueryClarificationBengali() throws Exception {
        AiChatRequest request = new AiChatRequest(
                "আমার কাছাকাছি অ্যাক্সেসযোগ্য স্থানগুলো",
                null, null, null, null
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.detectedLanguage").value("bn"))
                .andExpect(jsonPath("$.data.reliabilityRating").value("INSUFFICIENT_DATA"))
                .andExpect(jsonPath("$.data.reply", containsString("লোকেশন")));
    }

    @Test
    @DisplayName("Stage 1C - Test 19: Database retrieval with Hindi keywords resolves location and category")
    void test19_DatabaseRetrievalInHindi() throws Exception {
        AiChatRequest request = new AiChatRequest(
                "नई दिल्ली में अस्पताल खोजें",
                null, null, null, null
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.detectedLanguage").value("hi"))
                .andExpect(jsonPath("$.data.structuredFilters.city").value("New Delhi"))
                .andExpect(jsonPath("$.data.structuredFilters.category").value("HOSPITAL"))
                .andExpect(jsonPath("$.data.matchedPlaces", hasSize(greaterThanOrEqualTo(1))))
                .andExpect(jsonPath("$.data.matchedPlaces[0].name").value("AIIMS New Delhi"));
    }

    @Test
    @DisplayName("Stage 1C - Test 20: Evidence preservation across languages preserves HIGH_EVIDENCE rating")
    void test20_EvidencePreservationAcrossLanguages() throws Exception {
        AiChatRequest request = new AiChatRequest(
                "AIIMS New Delhi-ல் சக்கர நாற்காலி சாய்வுதளம் உள்ளதா?",
                null, null, null, null
        );

        mockMvc.perform(post("/api/v1/ai/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.reliabilityRating").value("HIGH_EVIDENCE"))
                .andExpect(jsonPath("$.data.sources", hasSize(greaterThanOrEqualTo(1))))
                .andExpect(jsonPath("$.data.sources[0].venueName").value("AIIMS New Delhi"))
                .andExpect(jsonPath("$.data.sources[0].status").value("AVAILABLE"))
                .andExpect(jsonPath("$.data.sources[0].sourceCategory").value("INDEPENDENT_AUDIT"));
    }
}

