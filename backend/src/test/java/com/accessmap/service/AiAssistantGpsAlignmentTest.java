package com.accessmap.service;

import com.accessmap.ai.AiRateLimiterService;
import com.accessmap.ai.OpenAiCompatibleAiClient;
import com.accessmap.ai.RuleBasedFallbackAiClient;
import com.accessmap.config.AiConfigProperties;
import com.accessmap.dto.PlaceDto;
import com.accessmap.dto.ai.AiSearchRequest;
import com.accessmap.dto.ai.AiSearchResponse;
import com.accessmap.repository.AccessibilityReportRepository;
import com.accessmap.repository.PlaceRepository;
import com.accessmap.service.ai.ClueInterpretationService;
import com.accessmap.service.ai.LanguageDetectionService;
import com.accessmap.service.ai.MultilingualResponseService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AiAssistantGpsAlignmentTest {

    private PlaceService placeService;
    private PlaceDiscoveryService placeDiscoveryService;
    private AiAssistantService aiAssistantService;

    @BeforeEach
    void setUp() {
        AiConfigProperties props = new AiConfigProperties();
        OpenAiCompatibleAiClient openAiClient = mock(OpenAiCompatibleAiClient.class);
        when(openAiClient.isAvailable()).thenReturn(false);

        RuleBasedFallbackAiClient fallbackClient = new RuleBasedFallbackAiClient();
        AiRateLimiterService rateLimiterService = new AiRateLimiterService(props);
        placeService = mock(PlaceService.class);
        AccessibilityService accessibilityService = mock(AccessibilityService.class);
        PlaceRepository placeRepository = mock(PlaceRepository.class);
        AccessibilityReportRepository reportRepository = mock(AccessibilityReportRepository.class);
        IndianLocationService indianLocationService = new IndianLocationService();
        RecommendationBuilderService recommendationBuilder = new RecommendationBuilderService();
        placeDiscoveryService = mock(PlaceDiscoveryService.class);

        when(placeDiscoveryService.getSupportedCategories()).thenReturn(List.of(
                new PlaceDiscoveryService.CategoryMeta("HOSPITAL", "Hospitals", "HEALTHCARE", "Hospital"),
                new PlaceDiscoveryService.CategoryMeta("AIRPORT", "Airports", "PUBLIC", "Plane"),
                new PlaceDiscoveryService.CategoryMeta("MUSEUM", "Museums", "PUBLIC", "Landmark"),
                new PlaceDiscoveryService.CategoryMeta("MARKET", "Markets", "COMMERCIAL", "Store")
        ));

        aiAssistantService = new AiAssistantService(
                props,
                openAiClient,
                fallbackClient,
                rateLimiterService,
                placeService,
                accessibilityService,
                placeRepository,
                reportRepository,
                indianLocationService,
                recommendationBuilder,
                new ObjectMapper(),
                new LanguageDetectionService(),
                new MultilingualResponseService(),
                new ClueInterpretationService(),
                placeDiscoveryService
        );
    }

    private PlaceDto samplePlace(String name, String category) {
        return new PlaceDto(
                UUID.randomUUID(), name, "Sample", category,
                "Main Rd", "Patna", "Bihar", "800001", "India",
                25.61, 85.14, 150.0, null, null,
                true, "OPEN_STREET_MAP", "osm:node:1", OffsetDateTime.now(),
                List.of(), OffsetDateTime.now(), OffsetDateTime.now()
        );
    }

    @Test
    @DisplayName("Workstream D: GPS search passes extracted category into local nearby-place retrieval")
    void testGpsSearchPassesCategoryToLocalNearbyPlaces() {
        PlaceDto hospital = samplePlace("Patna City Hospital", "HOSPITAL");
        when(placeService.getNearbyPlaces(eq(25.61), eq(85.14), eq(3000.0), eq("HOSPITAL"), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(hospital)));

        AiSearchResponse res = aiAssistantService.naturalLanguageSearch(
                new AiSearchRequest("Find hospitals nearby", 25.61, 85.14, 3000.0),
                "user:1"
        );

        assertThat(res.extractedFilters().category()).isEqualTo("HOSPITAL");
        assertThat(res.places()).hasSize(1);
        verify(placeService).getNearbyPlaces(eq(25.61), eq(85.14), eq(3000.0), eq("HOSPITAL"), any(Pageable.class));
        verify(placeDiscoveryService, never()).discoverPlaces(any(), any(), any(), any(), any(), any(), anyBoolean(), anyInt());
    }

    @Test
    @DisplayName("Workstream D: Empty local nearby results forward lat, lng, radiusMeters, and category to dynamic discovery")
    void testEmptyLocalGpsResultsForwardCoordinatesToDiscovery() {
        PlaceDto museum = samplePlace("Bihar Museum", "MUSEUM");
        when(placeService.getNearbyPlaces(eq(25.60), eq(85.12), eq(4000.0), eq("MUSEUM"), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of()));
        when(placeDiscoveryService.discoverPlaces(
                anyString(), isNull(), eq("MUSEUM"), eq(25.60), eq(85.12), eq(4000.0), eq(false), eq(15)
        )).thenReturn(List.of(museum));

        AiSearchResponse res = aiAssistantService.naturalLanguageSearch(
                new AiSearchRequest("Find museum near me", 25.60, 85.12, 4000.0),
                "user:2"
        );

        assertThat(res.extractedFilters().category()).isEqualTo("MUSEUM");
        assertThat(res.places()).hasSize(1);
        assertThat(res.places().get(0).name()).isEqualTo("Bihar Museum");
        verify(placeDiscoveryService).discoverPlaces(
                eq("Find museum near me"), isNull(), eq("MUSEUM"),
                eq(25.60), eq(85.12), eq(4000.0), eq(false), eq(15)
        );
    }

    @Test
    @DisplayName("Workstream D: Missing coordinates use standard place search and pass null coordinates to discovery on empty results")
    void testMissingCoordinatesUseStandardSearchAndNullCoordsInDiscovery() {
        when(placeService.getPlaces(any(), eq("AIRPORT"), eq("Patna"), eq("Bihar"), anyList(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of()));
        when(placeDiscoveryService.discoverPlaces(
                anyString(), eq("Patna"), eq("AIRPORT"), isNull(), isNull(), isNull(), eq(false), eq(15)
        )).thenReturn(List.of(samplePlace("Jay Prakash Narayan Airport", "AIRPORT")));

        AiSearchResponse res = aiAssistantService.naturalLanguageSearch(
                new AiSearchRequest("Find airport in Patna", null, null, null),
                "user:3"
        );

        assertThat(res.extractedFilters().category()).isEqualTo("AIRPORT");
        assertThat(res.places()).hasSize(1);
        verify(placeService, never()).getNearbyPlaces(anyDouble(), anyDouble(), anyDouble(), any(), any());
        verify(placeDiscoveryService).discoverPlaces(
                eq("Find airport in Patna"), eq("Patna"), eq("AIRPORT"),
                isNull(), isNull(), isNull(), eq(false), eq(15)
        );
    }
}
