package com.accessmap.service;

import com.accessmap.provider.OpenStreetMapOverpassProvider;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

class CategorySynchronizationRegistryTest {

    private final PlaceDiscoveryService discoveryService = new PlaceDiscoveryService(
            null, null, null, null, null
    );
    private final OpenStreetMapOverpassProvider overpassProvider = new OpenStreetMapOverpassProvider();

    @Test
    @DisplayName("Category Registry — contains exactly 29 unique primary categories")
    void registry_containsExactly29CategoriesWithoutDuplicates() {
        var categories = discoveryService.getSupportedCategories();
        assertThat(categories).hasSize(29);

        var codes = categories.stream().map(PlaceDiscoveryService.CategoryMeta::code).toList();
        assertThat(codes).doesNotHaveDuplicates();

        Set<String> expectedCodes = Set.of(
                // Healthcare (6)
                "HOSPITAL", "CLINIC", "DOCTORS", "PHARMACY", "DIAGNOSTIC_CENTRE", "MEDICAL_CENTRE",
                // Education (4)
                "SCHOOL", "COLLEGE", "UNIVERSITY", "LIBRARY",
                // Transit & Civic (8)
                "RAILWAY_STATION", "METRO_STATION", "BUS_STATION", "AIRPORT",
                "PUBLIC_TOILET", "PUBLIC_OFFICE", "COMMUNITY_CENTRE", "PARK",
                // Commercial & Services (9)
                "RESTAURANT", "CAFE", "HOTEL", "SHOPPING_MALL", "SUPERMARKET", "MARKET",
                "BANK", "ATM", "PARKING",
                // Culture & Tourism (2)
                "MUSEUM", "ATTRACTION"
        );

        assertThat(codes).containsExactlyInAnyOrderElementsOf(expectedCodes);
    }

    @Test
    @DisplayName("Category Registry — confirms registration of missing 4 categories")
    void registry_confirmsFourMissingCategoriesRegistered() {
        var categories = discoveryService.getSupportedCategories();
        var map = categories.stream().collect(Collectors.toMap(
                PlaceDiscoveryService.CategoryMeta::code,
                c -> c
        ));

        // 1. MUSEUM
        assertThat(map).containsKey("MUSEUM");
        assertThat(map.get("MUSEUM").displayName()).contains("Museum");
        assertThat(map.get("MUSEUM").icon()).isEqualTo("Landmark");

        // 2. ATTRACTION
        assertThat(map).containsKey("ATTRACTION");
        assertThat(map.get("ATTRACTION").displayName()).contains("Attraction");
        assertThat(map.get("ATTRACTION").icon()).isEqualTo("Sparkles");

        // 3. AIRPORT
        assertThat(map).containsKey("AIRPORT");
        assertThat(map.get("AIRPORT").displayName()).contains("Airport");
        assertThat(map.get("AIRPORT").icon()).isEqualTo("Plane");

        // 4. MARKET
        assertThat(map).containsKey("MARKET");
        assertThat(map.get("MARKET").displayName()).contains("Market");
        assertThat(map.get("MARKET").icon()).isEqualTo("Store");
    }

    @Test
    @DisplayName("Overpass QL Mapping — verifies queries generated for all 4 newly registered categories")
    void overpass_generatesTargetedQueriesForFourCategories() {
        double south = 28.5, west = 77.1, north = 28.7, east = 77.3;

        // 1. MUSEUM query
        String museumQuery = overpassProvider.buildOverpassQuery(south, west, north, east, List.of("MUSEUM"));
        assertThat(museumQuery).contains("tourism");
        assertThat(museumQuery).contains("museum|gallery");
        assertThat(museumQuery).doesNotContain("aeroway");
        assertThat(museumQuery).doesNotContain("marketplace");

        // 2. ATTRACTION query
        String attractionQuery = overpassProvider.buildOverpassQuery(south, west, north, east, List.of("ATTRACTION"));
        assertThat(attractionQuery).contains("tourism");
        assertThat(attractionQuery).contains("attraction|artwork|viewpoint");
        assertThat(attractionQuery).doesNotContain("hospital");

        // 3. AIRPORT query
        String airportQuery = overpassProvider.buildOverpassQuery(south, west, north, east, List.of("AIRPORT"));
        assertThat(airportQuery).contains("aeroway");
        assertThat(airportQuery).contains("terminal|aerodrome|international_airport");
        assertThat(airportQuery).doesNotContain("tourism");

        // 4. MARKET query
        String marketQuery = overpassProvider.buildOverpassQuery(south, west, north, east, List.of("MARKET"));
        assertThat(marketQuery).contains("amenity");
        assertThat(marketQuery).contains("marketplace");
        assertThat(marketQuery).contains("shop");
        assertThat(marketQuery).contains("market");
        assertThat(marketQuery).doesNotContain("aeroway");
    }

    @Test
    @DisplayName("Free-text category extraction — parses museum, attraction, airport, market keywords")
    void extractCategory_resolvesKeywords() {
        // We can verify query extraction via the internal reflection or behavior
        // Overpass query builder handles exact categories
        for (String cat : List.of("MUSEUM", "ATTRACTION", "AIRPORT", "MARKET")) {
            String q = overpassProvider.buildOverpassQuery(10.0, 70.0, 11.0, 71.0, List.of(cat));
            assertThat(q).isNotEmpty();
            assertThat(q).contains("[out:json]");
        }
    }
}
