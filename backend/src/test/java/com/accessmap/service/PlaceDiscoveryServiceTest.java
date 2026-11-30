package com.accessmap.service;

import com.accessmap.dto.PlaceDto;
import com.accessmap.entity.FeatureStatus;
import com.accessmap.entity.FeatureType;
import com.accessmap.entity.Place;
import com.accessmap.provider.OpenStreetMapOverpassProvider;
import com.accessmap.provider.OsmAccessibilityAssertion;
import com.accessmap.provider.OsmPlace;
import com.accessmap.provider.PlaceDataProvider;
import com.accessmap.repository.AccessibilityFeatureRepository;
import com.accessmap.repository.PlaceRepository;
import com.accessmap.service.PlaceDiscoveryService.DiscoveryResult;
import com.accessmap.service.PlaceDiscoveryService.DiscoveryStatus;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.PrecisionModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class PlaceDiscoveryServiceTest {

    @Autowired
    private PlaceDiscoveryService discoveryService;

    @Autowired
    private PlaceRepository placeRepository;

    @Autowired
    private AccessibilityFeatureRepository featureRepository;

    @MockBean
    private PlaceDataProvider mockPlaceDataProvider;

    @BeforeEach
    void setUp() {
        when(mockPlaceDataProvider.isAvailable()).thenReturn(true);
        when(mockPlaceDataProvider.getProviderName()).thenReturn("Mocked OSM Provider");
    }

    @Test
    @DisplayName("Task 5 Phase 2: Dynamic place discovery retrieves and persists real-world OSM hospital in Patna")
    void testDynamicDiscoveryInPatna() {
        OsmPlace patnaHospital = new OsmPlace(
                "osm:node:9988776655",
                "Patna Medical College and Hospital (PMCH)",
                "HOSPITAL",
                25.6200, 85.1580,
                "Ashok Rajpath, Patna", "Patna", "Bihar", "800004", "India",
                "+91 612 2300080", "https://pmch.bihar.gov.in",
                "Historic government medical college hospital in Patna",
                Map.of("amenity", "hospital", "wheelchair", "yes"),
                List.of(new OsmAccessibilityAssertion(
                        FeatureType.WHEELCHAIR_ACCESSIBLE_ENTRANCE,
                        FeatureStatus.AVAILABLE,
                        "OpenStreetMap tag: wheelchair=yes (source assertion; not independently audited by AccessMap)"
                ))
        );

        when(mockPlaceDataProvider.searchByPointAndRadius(anyDouble(), anyDouble(), anyDouble(), anyList()))
                .thenReturn(List.of(patnaHospital));

        List<PlaceDto> results = discoveryService.discoverPlaces(
                "Find hospitals in Patna", "Patna", "HOSPITAL", true, 10
        );

        assertThat(results).isNotEmpty();
        PlaceDto first = results.get(0);
        assertThat(first.name()).isEqualTo("Patna Medical College and Hospital (PMCH)");
        assertThat(first.city()).isEqualTo("Patna");
        assertThat(first.sourceName()).isEqualTo("OPEN_STREET_MAP");
        assertThat(first.externalSourceId()).isEqualTo("osm:node:9988776655");
        assertThat(first.isDemo()).isFalse();

        // Verify persisted in database
        var persisted = placeRepository.findByExternalSourceId("osm:node:9988776655");
        assertThat(persisted).isPresent();
        assertThat(persisted.get().getName()).isEqualTo("Patna Medical College and Hospital (PMCH)");

        // Verify accessibility features: wheelchair entrance is AVAILABLE, other features are UNKNOWN
        var features = featureRepository.findAllByPlaceId(persisted.get().getId());
        assertThat(features).hasSize(25); // All 25 criteria tracked

        var wheelchairEntrance = features.stream()
                .filter(f -> f.getFeatureType() == FeatureType.WHEELCHAIR_ACCESSIBLE_ENTRANCE)
                .findFirst();
        assertThat(wheelchairEntrance).isPresent();
        assertThat(wheelchairEntrance.get().getStatus()).isEqualTo(FeatureStatus.AVAILABLE);
        assertThat(wheelchairEntrance.get().getNotes()).contains("wheelchair=yes");
        assertThat(wheelchairEntrance.get().getLastVerifiedAt()).isNull(); // Not an independent audit

        var elevator = features.stream()
                .filter(f -> f.getFeatureType() == FeatureType.ELEVATOR_AVAILABILITY)
                .findFirst();
        assertThat(elevator).isPresent();
        assertThat(elevator.get().getStatus()).isEqualTo(FeatureStatus.UNKNOWN);
    }

    @Test
    @DisplayName("Task 5 Phase 2: Deduplication updates existing record without duplicating")
    void testDeduplicationOnRediscovery() {
        OsmPlace clinic = new OsmPlace(
                "osm:node:11223344",
                "Jamshedpur Polyclinic",
                "CLINIC",
                22.8050, 86.2030,
                "Bistupur Main Road", "Jamshedpur", "Jharkhand", "831001", "India",
                null, null, null,
                Map.of("amenity", "clinic"),
                List.of()
        );

        when(mockPlaceDataProvider.searchByPointAndRadius(anyDouble(), anyDouble(), anyDouble(), anyList()))
                .thenReturn(List.of(clinic));

        // First discovery
        discoveryService.discoverPlaces("Clinics in Jamshedpur", "Jamshedpur", "CLINIC", true, 10);
        long count1 = placeRepository.count();

        // Second discovery of the same external venue (with updated phone number)
        OsmPlace updatedClinic = new OsmPlace(
                "osm:node:11223344",
                "Jamshedpur Polyclinic",
                "CLINIC",
                22.8050, 86.2030,
                "Bistupur Main Road", "Jamshedpur", "Jharkhand", "831001", "India",
                "+91 657 2420000", "https://polyclinic.local", null,
                Map.of("amenity", "clinic"),
                List.of()
        );
        when(mockPlaceDataProvider.searchByPointAndRadius(anyDouble(), anyDouble(), anyDouble(), anyList()))
                .thenReturn(List.of(updatedClinic));

        discoveryService.discoverPlaces("Clinics in Jamshedpur", "Jamshedpur", "CLINIC", true, 10);
        long count2 = placeRepository.count();

        // Count must not increase (deduplicated by externalSourceId)
        assertThat(count2).isEqualTo(count1);

        var record = placeRepository.findByExternalSourceId("osm:node:11223344");
        assertThat(record).isPresent();
        assertThat(record.get().getPhone()).isEqualTo("+91 657 2420000");
    }

    @Test
    @DisplayName("Task 5 Phase 2: Category Registry returns expected categories including all 29 categories")
    void testCategoryRegistry() {
        var categories = discoveryService.getSupportedCategories();
        assertThat(categories).hasSize(29);

        var codes = categories.stream().map(PlaceDiscoveryService.CategoryMeta::code).toList();
        assertThat(codes).doesNotHaveDuplicates();
        assertThat(codes).contains(
                "HOSPITAL", "CLINIC", "DOCTORS", "PHARMACY", "DIAGNOSTIC_CENTRE", "MEDICAL_CENTRE",
                "COLLEGE", "UNIVERSITY", "SCHOOL", "LIBRARY",
                "RAILWAY_STATION", "METRO_STATION", "BUS_STATION", "AIRPORT", "PUBLIC_TOILET",
                "PUBLIC_OFFICE", "COMMUNITY_CENTRE", "PARK",
                "RESTAURANT", "CAFE", "HOTEL", "SHOPPING_MALL", "SUPERMARKET", "MARKET",
                "BANK", "ATM", "PARKING", "MUSEUM", "ATTRACTION"
        );
    }

    @Test
    @DisplayName("Task 5 Phase 3: OSM Overpass Provider query builder generates category-specific Overpass QL")
    void testOverpassQueryBuilder() {
        OpenStreetMapOverpassProvider provider = new OpenStreetMapOverpassProvider();
        String query = provider.buildOverpassQuery(25.5, 85.1, 25.7, 85.3, List.of("HOSPITAL"));

        // New precise query builder: hospital/clinic/doctors in one clause, pharmacy separate
        // All three primary medical amenity values must appear
        assertThat(query).contains("hospital");
        assertThat(query).contains("clinic");
        assertThat(query).contains("doctors");
        assertThat(query).contains("25.5,85.1,25.7,85.3");
        // Should not query restaurants when only hospital requested
        assertThat(query).doesNotContain("restaurant");
        // Should not query shopping/banking when only hospital requested
        assertThat(query).doesNotContain("shop");
        assertThat(query).doesNotContain("bank");
        // Must have correct Overpass structure
        assertThat(query).startsWith("[out:json]");
        assertThat(query).endsWith(");out center tags;");
    }

    @Test
    @DisplayName("Task 5 Phase 3: OSM tag parsing extracts accessibility assertions accurately")
    void testOsmTagParsing() throws Exception {
        OpenStreetMapOverpassProvider provider = new OpenStreetMapOverpassProvider();
        ObjectMapper mapper = new ObjectMapper();

        String elementJson = """
        {
            "type": "node",
            "id": 12345678,
            "lat": 28.6139,
            "lon": 77.2090,
            "tags": {
                "name": "Delhi Metro Central Station",
                "railway": "station",
                "wheelchair": "yes",
                "wheelchair:description": "Elevator access from gate 2",
                "toilets:wheelchair": "yes",
                "tactile_paving": "yes",
                "elevator": "yes"
            }
        }
        """;

        var node = mapper.readTree(elementJson);
        OsmPlace place = provider.parseElement(node);

        assertThat(place).isNotNull();
        assertThat(place.name()).isEqualTo("Delhi Metro Central Station");
        assertThat(place.category()).isEqualTo("RAILWAY_STATION");

        var assertions = place.accessibilityAssertions();
        assertThat(assertions).hasSize(4);

        assertThat(assertions).anySatisfy(a -> {
            assertThat(a.featureType()).isEqualTo(FeatureType.WHEELCHAIR_ACCESSIBLE_ENTRANCE);
            assertThat(a.status()).isEqualTo(FeatureStatus.AVAILABLE);
            assertThat(a.notes()).contains("Elevator access from gate 2");
        });

        assertThat(assertions).anySatisfy(a -> {
            assertThat(a.featureType()).isEqualTo(FeatureType.WHEELCHAIR_ACCESSIBLE_RESTROOM);
            assertThat(a.status()).isEqualTo(FeatureStatus.AVAILABLE);
        });

        assertThat(assertions).anySatisfy(a -> {
            assertThat(a.featureType()).isEqualTo(FeatureType.TACTILE_INDICATORS);
            assertThat(a.status()).isEqualTo(FeatureStatus.AVAILABLE);
        });

        assertThat(assertions).anySatisfy(a -> {
            assertThat(a.featureType()).isEqualTo(FeatureType.ELEVATOR_AVAILABILITY);
            assertThat(a.status()).isEqualTo(FeatureStatus.AVAILABLE);
        });
    }

    private final GeometryFactory geometryFactory = new GeometryFactory(new PrecisionModel(), 4326);

    private Place createLocalPlace(String name, String category, String city, double lat, double lng) {
        Place place = Place.builder()
                .name(name)
                .category(category)
                .address("Test Road, " + city)
                .city(city)
                .state("State")
                .country("India")
                .geom(geometryFactory.createPoint(new Coordinate(lng, lat)))
                .sourceName("COMMUNITY")
                .isActive(true)
                .build();
        return placeRepository.save(place);
    }

    @Test
    @DisplayName("Stage 1: Explicit user-selected coordinates and radius are passed correctly to provider")
    void testDiscoverPlacesWithExplicitCoordinatesAndRadius() {
        double testLat = 28.6139;
        double testLng = 77.2090;
        double testRadius = 5000.0;

        OsmPlace delhiHospital = new OsmPlace(
                "osm:node:5544332211",
                "New Delhi Premier Hospital",
                "HOSPITAL",
                testLat, testLng,
                "Connaught Place, New Delhi", "New Delhi", "Delhi", "110001", "India",
                "+91 11 23456789", "https://delhihospital.org", null,
                Map.of("amenity", "hospital"),
                List.of()
        );

        when(mockPlaceDataProvider.searchByPointAndRadius(eq(testLat), eq(testLng), eq(testRadius), anyList()))
                .thenReturn(List.of(delhiHospital));

        DiscoveryResult result = discoveryService.discoverPlacesDetailed(
                "hospitals", null, "HOSPITAL", testLat, testLng, testRadius, true, 10
        );

        assertThat(result.status()).isEqualTo(DiscoveryStatus.LIVE_RESULTS);
        assertThat(result.providerAvailable()).isTrue();
        assertThat(result.liveCount()).isEqualTo(1);
        assertThat(result.places()).isNotEmpty();
        assertThat(result.places().get(0).name()).isEqualTo("New Delhi Premier Hospital");
        assertThat(result.places().get(0).latitude()).isEqualTo(testLat);
        assertThat(result.places().get(0).longitude()).isEqualTo(testLng);

        verify(mockPlaceDataProvider).searchByPointAndRadius(eq(testLat), eq(testLng), eq(testRadius), eq(List.of("HOSPITAL")));
    }

    @Test
    @DisplayName("Stage 1: Local records returned as fallback when external provider returns empty")
    void testLocalRecordsFallbackWhenProviderReturnsEmpty() {
        createLocalPlace("Patna Local Health Centre", "CLINIC", "PatnaFallbackCity", 25.5941, 85.1376);

        when(mockPlaceDataProvider.searchByPointAndRadius(anyDouble(), anyDouble(), anyDouble(), anyList()))
                .thenReturn(List.of());

        DiscoveryResult result = discoveryService.discoverPlacesDetailed(
                "clinics", "PatnaFallbackCity", "CLINIC", 25.5941, 85.1376, 5000.0, false, 10
        );

        assertThat(result.status()).isEqualTo(DiscoveryStatus.LOCAL_FALLBACK);
        assertThat(result.providerAvailable()).isTrue();
        assertThat(result.liveCount()).isEqualTo(0);
        assertThat(result.fallbackCount()).isGreaterThanOrEqualTo(1);
        assertThat(result.places()).anyMatch(p -> p.name().equals("Patna Local Health Centre"));
    }

    @Test
    @DisplayName("Stage 1: Local records do not prevent category-specific external discovery")
    void testLocalRecordsDoNotPreventCategorySpecificExternalDiscovery() {
        // Local record of HOSPITAL category exists
        createLocalPlace("Delhi General Hospital", "HOSPITAL", "CatTestCity", 28.6139, 77.2090);

        // User searches for CLINIC category
        OsmPlace discoveredClinic = new OsmPlace(
                "osm:node:8877665544",
                "Discovery Diagnostic Clinic",
                "CLINIC",
                28.6140, 77.2100,
                "Market Road", "CatTestCity", "Delhi", "110001", "India",
                null, null, null,
                Map.of("amenity", "clinic"),
                List.of()
        );

        when(mockPlaceDataProvider.searchByPointAndRadius(anyDouble(), anyDouble(), anyDouble(), eq(List.of("CLINIC"))))
                .thenReturn(List.of(discoveredClinic));

        DiscoveryResult result = discoveryService.discoverPlacesDetailed(
                "clinics", "CatTestCity", "CLINIC", 28.6139, 77.2090, 5000.0, false, 10
        );

        assertThat(result.status()).isEqualTo(DiscoveryStatus.LIVE_RESULTS);
        assertThat(result.liveCount()).isEqualTo(1);
        assertThat(result.places()).anyMatch(p -> p.name().equals("Discovery Diagnostic Clinic"));
        verify(mockPlaceDataProvider).searchByPointAndRadius(anyDouble(), anyDouble(), anyDouble(), eq(List.of("CLINIC")));
    }

    @Test
    @DisplayName("Stage 1: Returns NO_RESULTS when neither local nor external records match")
    void testNoLocalOrExternalResults() {
        when(mockPlaceDataProvider.searchByPointAndRadius(anyDouble(), anyDouble(), anyDouble(), anyList()))
                .thenReturn(List.of());

        DiscoveryResult result = discoveryService.discoverPlacesDetailed(
                "museum", "UnknownRemoteTown999", "MUSEUM", 20.0, 80.0, 5000.0, false, 10
        );

        assertThat(result.status()).isEqualTo(DiscoveryStatus.NO_RESULTS);
        assertThat(result.places()).isEmpty();
        assertThat(result.liveCount()).isEqualTo(0);
        assertThat(result.fallbackCount()).isEqualTo(0);
        assertThat(result.providerAvailable()).isTrue();
    }

    @Test
    @DisplayName("Stage 1: Returns PROVIDER_UNAVAILABLE when provider down and no local records exist")
    void testProviderUnavailableWithoutLocalRecords() {
        when(mockPlaceDataProvider.isAvailable()).thenReturn(false);

        DiscoveryResult result = discoveryService.discoverPlacesDetailed(
                "libraries", "RemoteTown987", "LIBRARY", 21.0, 81.0, 5000.0, false, 10
        );

        assertThat(result.status()).isEqualTo(DiscoveryStatus.PROVIDER_UNAVAILABLE);
        assertThat(result.places()).isEmpty();
        assertThat(result.providerAvailable()).isFalse();
    }

    @Test
    @DisplayName("Stage 1: Returns LOCAL_FALLBACK when provider down but local records exist")
    void testProviderUnavailableWithLocalFallback() {
        createLocalPlace("Jaipur Central Library", "LIBRARY", "JaipurFallbackCity", 26.9124, 75.7873);
        when(mockPlaceDataProvider.isAvailable()).thenReturn(false);

        DiscoveryResult result = discoveryService.discoverPlacesDetailed(
                "libraries", "JaipurFallbackCity", "LIBRARY", 26.9124, 75.7873, 5000.0, false, 10
        );

        assertThat(result.status()).isEqualTo(DiscoveryStatus.LOCAL_FALLBACK);
        assertThat(result.places()).isNotEmpty();
        assertThat(result.places()).anyMatch(p -> p.name().equals("Jaipur Central Library"));
        assertThat(result.fallbackCount()).isGreaterThanOrEqualTo(1);
        assertThat(result.providerAvailable()).isFalse();
    }

    @Test
    @DisplayName("Stage 1: External provider exceptions are handled gracefully without throwing")
    void testProviderThrowsExceptionHandledGracefully() {
        when(mockPlaceDataProvider.isAvailable()).thenReturn(true);
        when(mockPlaceDataProvider.searchByPointAndRadius(anyDouble(), anyDouble(), anyDouble(), anyList()))
                .thenThrow(new RuntimeException("Simulated Overpass 504 Gateway Timeout"));

        DiscoveryResult result = discoveryService.discoverPlacesDetailed(
                "hospitals", "Lucknow", "HOSPITAL", 26.8467, 80.9462, 5000.0, false, 10
        );

        // Must not throw an uncaught exception
        assertThat(result).isNotNull();
        assertThat(result.statusMessage()).contains("Simulated Overpass 504 Gateway Timeout");
        assertThat(result.providerAvailable()).isFalse();
    }

    @Test
    @DisplayName("Stage 1: Invalid coordinates fall back to administrative directory")
    void testInvalidCoordinatesFallbackSafely() {
        OsmPlace patnaHospital = new OsmPlace(
                "osm:node:9988112233",
                "Patna City Hospital",
                "HOSPITAL",
                25.5941, 85.1376,
                "Patna Main Rd", "Patna", "Bihar", "800001", "India",
                null, null, null,
                Map.of("amenity", "hospital"),
                List.of()
        );

        when(mockPlaceDataProvider.searchByPointAndRadius(eq(25.5941), eq(85.1376), anyDouble(), anyList()))
                .thenReturn(List.of(patnaHospital));

        // Pass invalid latitude/longitude (999.0, 999.0) with valid city "Patna"
        DiscoveryResult result = discoveryService.discoverPlacesDetailed(
                "hospital", "Patna", "HOSPITAL", 999.0, 999.0, 5000.0, true, 10
        );

        assertThat(result.status()).isEqualTo(DiscoveryStatus.LIVE_RESULTS);
        // Verified provider was queried using resolved Patna coordinates (25.5941, 85.1376)
        verify(mockPlaceDataProvider).searchByPointAndRadius(eq(25.5941), eq(85.1376), eq(5000.0), anyList());
    }

    @Test
    @DisplayName("Stage 1G: forceLive=false serves fresh sufficient local records without calling external provider")
    void testForceLiveFalseShortCircuitsWhenSufficientFreshLocalResultsExist() {
        double lat = 23.3441;
        double lng = 85.3096;
        for (int i = 1; i <= 5; i++) {
            Place p = Place.builder()
                    .name("Ranchi Hospital " + i)
                    .category("HOSPITAL")
                    .address("Main Road " + i)
                    .city("Ranchi")
                    .state("Jharkhand")
                    .country("India")
                    .geom(geometryFactory.createPoint(new Coordinate(lng + (i * 0.0005), lat + (i * 0.0005))))
                    .sourceName("OPEN_STREET_MAP")
                    .externalSourceId("osm:node:ranchi-" + i)
                    .lastImportedAt(OffsetDateTime.now().minusDays(2))
                    .isActive(true)
                    .build();
            placeRepository.save(p);
        }

        DiscoveryResult result = discoveryService.discoverPlacesDetailed(
                "hospitals", "Ranchi", "HOSPITAL", lat, lng, 5000.0, false, 10
        );

        assertThat(result.status()).isEqualTo(DiscoveryStatus.LOCAL_FALLBACK);
        assertThat(result.providerAvailable()).isTrue();
        assertThat(result.liveCount()).isEqualTo(0);
        assertThat(result.fallbackCount()).isGreaterThanOrEqualTo(5);
        verify(mockPlaceDataProvider, never()).isAvailable();
        verify(mockPlaceDataProvider, never()).searchByPointAndRadius(anyDouble(), anyDouble(), anyDouble(), anyList());
    }

    @Test
    @DisplayName("Stage 1G: forceLive=true bypasses local cache and queries external provider")
    void testForceLiveTrueQueriesProviderEvenWhenSufficientLocalResultsExist() {
        double lat = 23.3441;
        double lng = 85.3096;
        for (int i = 1; i <= 5; i++) {
            Place p = Place.builder()
                    .name("Ranchi Clinic " + i)
                    .category("CLINIC")
                    .address("Station Road " + i)
                    .city("Ranchi")
                    .state("Jharkhand")
                    .country("India")
                    .geom(geometryFactory.createPoint(new Coordinate(lng + (i * 0.0005), lat + (i * 0.0005))))
                    .sourceName("OPEN_STREET_MAP")
                    .externalSourceId("osm:node:ranchi-clinic-" + i)
                    .lastImportedAt(OffsetDateTime.now().minusDays(1))
                    .isActive(true)
                    .build();
            placeRepository.save(p);
        }

        OsmPlace liveClinic = new OsmPlace(
                "osm:node:ranchi-clinic-live-99",
                "Ranchi Live Refresh Clinic",
                "CLINIC",
                lat, lng,
                "Circular Road", "Ranchi", "Jharkhand", "834001", "India",
                null, null, null,
                Map.of("amenity", "clinic"),
                List.of()
        );
        when(mockPlaceDataProvider.searchByPointAndRadius(eq(lat), eq(lng), eq(5000.0), eq(List.of("CLINIC"))))
                .thenReturn(List.of(liveClinic));

        DiscoveryResult result = discoveryService.discoverPlacesDetailed(
                "clinics", "Ranchi", "CLINIC", lat, lng, 5000.0, true, 10
        );

        assertThat(result.status()).isEqualTo(DiscoveryStatus.LIVE_RESULTS);
        assertThat(result.liveCount()).isEqualTo(1);
        assertThat(result.places()).anyMatch(p -> p.name().equals("Ranchi Live Refresh Clinic"));
        verify(mockPlaceDataProvider).isAvailable();
        verify(mockPlaceDataProvider).searchByPointAndRadius(eq(lat), eq(lng), eq(5000.0), eq(List.of("CLINIC")));
    }

    @Test
    @DisplayName("Stage 1G: Small number of local records (< 5) does not suppress live discovery")
    void testSmallNumberOfLocalRecordsDoesNotSuppressLiveDiscovery() {
        double lat = 22.5726;
        double lng = 88.3639;
        for (int i = 1; i <= 2; i++) {
            Place p = Place.builder()
                    .name("Kolkata Local Pharmacy " + i)
                    .category("PHARMACY")
                    .address("Park Street " + i)
                    .city("Kolkata")
                    .state("West Bengal")
                    .country("India")
                    .geom(geometryFactory.createPoint(new Coordinate(lng + (i * 0.0005), lat + (i * 0.0005))))
                    .sourceName("OPEN_STREET_MAP")
                    .externalSourceId("osm:node:kolkata-pharm-" + i)
                    .lastImportedAt(OffsetDateTime.now().minusDays(1))
                    .isActive(true)
                    .build();
            placeRepository.save(p);
        }

        OsmPlace livePharmacy = new OsmPlace(
                "osm:node:kolkata-pharm-live",
                "Kolkata Live Pharmacy",
                "PHARMACY",
                lat, lng,
                "Park Street", "Kolkata", "West Bengal", "700016", "India",
                null, null, null,
                Map.of("amenity", "pharmacy"),
                List.of()
        );
        when(mockPlaceDataProvider.searchByPointAndRadius(eq(lat), eq(lng), eq(5000.0), eq(List.of("PHARMACY"))))
                .thenReturn(List.of(livePharmacy));

        DiscoveryResult result = discoveryService.discoverPlacesDetailed(
                "pharmacies", "Kolkata", "PHARMACY", lat, lng, 5000.0, false, 10
        );

        assertThat(result.status()).isEqualTo(DiscoveryStatus.LIVE_RESULTS);
        verify(mockPlaceDataProvider).searchByPointAndRadius(eq(lat), eq(lng), eq(5000.0), eq(List.of("PHARMACY")));
    }

    @Test
    @DisplayName("Stage 1G: Stale local records (> 30 days) trigger live refresh even when forceLive=false")
    void testStaleLocalRecordsTriggerLiveDiscovery() {
        double lat = 19.0760;
        double lng = 72.8777;
        for (int i = 1; i <= 5; i++) {
            Place p = Place.builder()
                    .name("Stale Mumbai Bank " + i)
                    .category("BANK")
                    .address("Fort " + i)
                    .city("Mumbai")
                    .state("Maharashtra")
                    .country("India")
                    .geom(geometryFactory.createPoint(new Coordinate(lng + (i * 0.0005), lat + (i * 0.0005))))
                    .sourceName("OPEN_STREET_MAP")
                    .externalSourceId("osm:node:mumbai-stale-" + i)
                    .lastImportedAt(OffsetDateTime.now().minusDays(45))
                    .isActive(true)
                    .build();
            placeRepository.save(p);
        }

        OsmPlace liveBank = new OsmPlace(
                "osm:node:mumbai-bank-fresh",
                "Fresh Mumbai Bank",
                "BANK",
                lat, lng,
                "Nariman Point", "Mumbai", "Maharashtra", "400021", "India",
                null, null, null,
                Map.of("amenity", "bank"),
                List.of()
        );
        when(mockPlaceDataProvider.searchByPointAndRadius(eq(lat), eq(lng), eq(5000.0), eq(List.of("BANK"))))
                .thenReturn(List.of(liveBank));

        DiscoveryResult result = discoveryService.discoverPlacesDetailed(
                "banks", "Mumbai", "BANK", lat, lng, 5000.0, false, 10
        );

        assertThat(result.status()).isEqualTo(DiscoveryStatus.LIVE_RESULTS);
        verify(mockPlaceDataProvider).searchByPointAndRadius(eq(lat), eq(lng), eq(5000.0), eq(List.of("BANK")));
    }
}
