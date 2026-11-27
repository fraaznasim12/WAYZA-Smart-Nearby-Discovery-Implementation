package com.accessmap.service;

import com.accessmap.dto.AccessibilityFeatureDto;
import com.accessmap.dto.PlaceDto;
import com.accessmap.dto.ai.AiPlaceRecommendation;
import com.accessmap.dto.ai.AiSearchFiltersDto;
import com.accessmap.entity.FeatureStatus;
import com.accessmap.entity.FeatureType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Task 4F — Unit tests for data provenance and evidence level separation in
 * {@link RecommendationBuilderService}.
 *
 * <p>Verifies:
 * <ul>
 *   <li>All OpenStreetMap source name variants resolve to "OPEN_STREET_MAP".</li>
 *   <li>PLATFORM_SEED is never returned as an accessibility evidence level.</li>
 *   <li>Unaudited venues always receive "INSUFFICIENT_DATA".</li>
 *   <li>Data provenance (dataSource) and evidence level remain separate concepts.</li>
 * </ul>
 */
class RecommendationBuilderServiceTest {

    private RecommendationBuilderService service;

    @BeforeEach
    void setUp() {
        service = new RecommendationBuilderService();
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    /** Call the private classifyDataSource method via reflection. */
    private String classifyDataSource(String sourceName) throws Exception {
        PlaceDto place = new PlaceDto(
                UUID.randomUUID(), "Test Venue", null, "HOSPITAL",
                "Test Address", "Delhi", "Delhi", "110001", "India",
                28.5, 77.2, null, null, null, true,
                sourceName, null, null, List.of(), null, null
        );
        Method m = RecommendationBuilderService.class
                .getDeclaredMethod("classifyDataSource", PlaceDto.class);
        m.setAccessible(true);
        return (String) m.invoke(service, place);
    }

    /** Build a minimal PlaceDto with the given source name and features. */
    private PlaceDto buildPlace(String sourceName, List<AccessibilityFeatureDto> features) {
        return new PlaceDto(
                UUID.randomUUID(), "Test Venue", null, "HOSPITAL",
                "Test Address", "Delhi", "Delhi", "110001", "India",
                28.5, 77.2, null, null, null, true,
                sourceName, "osm:node:4019283741", null, features,
                OffsetDateTime.now(), OffsetDateTime.now()
        );
    }

    private AccessibilityFeatureDto unknownFeature(FeatureType type) {
        return new AccessibilityFeatureDto(UUID.randomUUID(), type, FeatureStatus.UNKNOWN, null, null);
    }

    private AccessibilityFeatureDto availableFeature(FeatureType type) {
        return new AccessibilityFeatureDto(UUID.randomUUID(), type, FeatureStatus.AVAILABLE, null, OffsetDateTime.now());
    }

    private AiSearchFiltersDto noFilters() {
        return new AiSearchFiltersDto("HOSPITAL", null, null, List.of(), null, List.of(), null, null);
    }

    // -------------------------------------------------------------------------
    // Task 4F.E.1 — classifyDataSource: OSM variant recognition
    // -------------------------------------------------------------------------

    @Test
    @DisplayName("Task 4F: 'OPEN_STREET_MAP' resolves to OPEN_STREET_MAP")
    void classifyDataSource_uppercaseUnderscore_resolvesToOSM() throws Exception {
        assertThat(classifyDataSource("OPEN_STREET_MAP")).isEqualTo("OPEN_STREET_MAP");
    }

    @Test
    @DisplayName("Task 4F: 'open_street_map' (lowercase) resolves to OPEN_STREET_MAP")
    void classifyDataSource_lowercaseUnderscore_resolvesToOSM() throws Exception {
        assertThat(classifyDataSource("open_street_map")).isEqualTo("OPEN_STREET_MAP");
    }

    @Test
    @DisplayName("Task 4F: 'OSM' resolves to OPEN_STREET_MAP")
    void classifyDataSource_osmAcronym_resolvesToOSM() throws Exception {
        assertThat(classifyDataSource("OSM")).isEqualTo("OPEN_STREET_MAP");
    }

    @Test
    @DisplayName("Task 4F: 'OpenStreetMap' (mixed case) resolves to OPEN_STREET_MAP")
    void classifyDataSource_mixedCase_resolvesToOSM() throws Exception {
        assertThat(classifyDataSource("OpenStreetMap")).isEqualTo("OPEN_STREET_MAP");
    }

    @Test
    @DisplayName("Task 4F: 'PLATFORM_SEED' resolves to PLATFORM_SEED")
    void classifyDataSource_platformSeed_resolves() throws Exception {
        assertThat(classifyDataSource("PLATFORM_SEED")).isEqualTo("PLATFORM_SEED");
    }

    @Test
    @DisplayName("Task 4F: null sourceName resolves to PLATFORM_SEED")
    void classifyDataSource_null_resolves() throws Exception {
        assertThat(classifyDataSource(null)).isEqualTo("PLATFORM_SEED");
    }

    // -------------------------------------------------------------------------
    // Task 4F.E.1 — evidenceLevel: PLATFORM_SEED never returned as evidence level
    // -------------------------------------------------------------------------

    @Test
    @DisplayName("Task 4F: Unaudited OSM venue receives INSUFFICIENT_DATA evidenceLevel, never PLATFORM_SEED")
    void evidenceLevel_unauditedOsmVenue_isInsufficientData() {
        List<AccessibilityFeatureDto> features = List.of(
                unknownFeature(FeatureType.WHEELCHAIR_ACCESSIBLE_ENTRANCE),
                unknownFeature(FeatureType.ELEVATOR_AVAILABILITY),
                unknownFeature(FeatureType.ACCESSIBLE_PARKING)
        );
        PlaceDto place = buildPlace("OPEN_STREET_MAP", features);

        List<AiPlaceRecommendation> recs = service.buildRankedRecommendations(
                List.of(place), noFilters(), "Find hospitals in Delhi"
        );

        assertThat(recs).hasSize(1);
        AiPlaceRecommendation rec = recs.get(0);

        // Data provenance must be OPEN_STREET_MAP
        assertThat(rec.dataSource()).isEqualTo("OPEN_STREET_MAP");

        // Accessibility evidence level must be INSUFFICIENT_DATA — never PLATFORM_SEED
        assertThat(rec.evidenceLevel())
                .as("PLATFORM_SEED must never be used as an accessibility evidence level")
                .isNotEqualTo("PLATFORM_SEED")
                .isEqualTo("INSUFFICIENT_DATA");

        // No confirmed features
        assertThat(rec.confirmedFeatures()).isEmpty();
    }

    @Test
    @DisplayName("Task 4F: Unaudited PLATFORM_SEED venue receives INSUFFICIENT_DATA, not PLATFORM_SEED evidenceLevel")
    void evidenceLevel_unauditedPlatformSeedVenue_isInsufficientData() {
        List<AccessibilityFeatureDto> features = List.of(
                unknownFeature(FeatureType.STEP_FREE_ENTRANCE)
        );
        PlaceDto place = buildPlace("PLATFORM_SEED", features);

        List<AiPlaceRecommendation> recs = service.buildRankedRecommendations(
                List.of(place), noFilters(), "clinics in Delhi"
        );

        assertThat(recs).hasSize(1);
        assertThat(recs.get(0).evidenceLevel())
                .as("No confirmed features should yield INSUFFICIENT_DATA not PLATFORM_SEED")
                .isNotEqualTo("PLATFORM_SEED")
                .isEqualTo("INSUFFICIENT_DATA");
    }

    @Test
    @DisplayName("Task 4F: Venue with verified AVAILABLE feature receives HIGH_EVIDENCE")
    void evidenceLevel_verifiedFeature_isHighEvidence() {
        List<AccessibilityFeatureDto> features = List.of(
                availableFeature(FeatureType.WHEELCHAIR_ACCESSIBLE_ENTRANCE)
        );
        PlaceDto place = buildPlace("OPEN_STREET_MAP", features);

        AiSearchFiltersDto filters = new AiSearchFiltersDto(
                "HOSPITAL", null, null,
                List.of("WHEELCHAIR_ACCESSIBLE_ENTRANCE"),
                null, List.of(), null, null
        );

        List<AiPlaceRecommendation> recs = service.buildRankedRecommendations(
                List.of(place), filters, "wheelchair hospital Delhi"
        );

        assertThat(recs).hasSize(1);
        assertThat(recs.get(0).evidenceLevel()).isEqualTo("HIGH_EVIDENCE");
        assertThat(recs.get(0).confirmedFeatures()).isNotEmpty();
    }

    @Test
    @DisplayName("Task 4F: Data provenance (dataSource) and evidenceLevel are separate — OSM source with no audit is still INSUFFICIENT_DATA evidence")
    void provenanceAndEvidenceAreSeparateConcepts() {
        // OSM data provenance does NOT imply verified accessibility evidence
        PlaceDto place = buildPlace("OPEN_STREET_MAP", List.of(unknownFeature(FeatureType.ACCESSIBLE_PARKING)));

        List<AiPlaceRecommendation> recs = service.buildRankedRecommendations(
                List.of(place), noFilters(), "find parking"
        );

        assertThat(recs).hasSize(1);
        AiPlaceRecommendation rec = recs.get(0);

        // Provenance field tells us where the record came from
        assertThat(rec.dataSource()).isEqualTo("OPEN_STREET_MAP");

        // Evidence level tells us what we know about accessibility — not where the data came from
        assertThat(rec.evidenceLevel()).isEqualTo("INSUFFICIENT_DATA");

        // These must be different concepts: OSM origin ≠ verified accessibility
        assertThat(rec.dataSource()).isNotEqualTo(rec.evidenceLevel());
    }
}
