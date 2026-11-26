package com.accessmap.provider;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit tests verifying that {@link OpenStreetMapOverpassProvider#buildOverpassQuery}
 * generates category-specific, injection-safe Overpass QL for all 25 supported categories.
 *
 * <p>These tests do NOT make any network requests.
 */
class OverpassQueryCoverageTest {

    private OpenStreetMapOverpassProvider provider;

    private static final double S = 25.5;
    private static final double W = 85.0;
    private static final double N = 25.7;
    private static final double E = 85.3;

    @BeforeEach
    void setUp() {
        provider = new OpenStreetMapOverpassProvider();
    }

    // ── Shared helpers ──────────────────────────────────────────────────────

    private String queryFor(String category) {
        return provider.buildOverpassQuery(S, W, N, E, List.of(category));
    }

    private void assertBboxPresent(String query) {
        assertThat(query).contains(S + "," + W + "," + N + "," + E);
    }

    private void assertOutputClause(String query) {
        assertThat(query).endsWith(");out center tags;");
    }

    private void assertJsonTimeout(String query) {
        assertThat(query).startsWith("[out:json][timeout:");
    }

    // ── 1. Healthcare ───────────────────────────────────────────────────────

    @Test
    @DisplayName("HOSPITAL: queries amenity=hospital; does not include restaurant/shop tags")
    void testHospital() {
        String q = queryFor("HOSPITAL");
        assertJsonTimeout(q);
        assertBboxPresent(q);
        assertThat(q).contains("amenity").contains("hospital");
        assertThat(q).doesNotContain("restaurant");
        assertThat(q).doesNotContain("shop");
        assertThat(q).doesNotContain("leisure");
        assertOutputClause(q);
    }

    @Test
    @DisplayName("CLINIC: queries amenity=clinic; does not include supermarket/bank")
    void testClinic() {
        String q = queryFor("CLINIC");
        assertThat(q).contains("clinic");
        assertThat(q).doesNotContain("supermarket");
        assertThat(q).doesNotContain("bank");
    }

    @Test
    @DisplayName("DOCTORS: queries amenity=doctors; does not include tourism/hotel")
    void testDoctors() {
        String q = queryFor("DOCTORS");
        assertThat(q).contains("doctors");
        assertThat(q).doesNotContain("hotel");
        assertThat(q).doesNotContain("tourism");
    }

    @Test
    @DisplayName("PHARMACY: queries amenity=pharmacy and shop=chemist")
    void testPharmacy() {
        String q = queryFor("PHARMACY");
        assertThat(q).contains("pharmacy");
        assertThat(q).contains("chemist");
        assertThat(q).doesNotContain("restaurant");
        assertThat(q).doesNotContain("hotel");
    }

    @Test
    @DisplayName("DIAGNOSTIC_CENTRE: queries diagnostics_centre and healthcare=laboratory")
    void testDiagnosticCentre() {
        String q = queryFor("DIAGNOSTIC_CENTRE");
        assertThat(q).contains("diagnostic");
        assertThat(q).doesNotContain("restaurant");
    }

    @Test
    @DisplayName("MEDICAL_CENTRE: queries amenity=medical_centre and healthcare=centre")
    void testMedicalCentre() {
        String q = queryFor("MEDICAL_CENTRE");
        assertThat(q).contains("medical_centre");
        assertThat(q).contains("healthcare");
        assertThat(q).doesNotContain("restaurant");
        assertThat(q).doesNotContain("shop");
    }

    // ── 2. Education ────────────────────────────────────────────────────────

    @Test
    @DisplayName("SCHOOL: queries amenity=school; does not include hospital/restaurant")
    void testSchool() {
        String q = queryFor("SCHOOL");
        assertThat(q).contains("school");
        assertThat(q).doesNotContain("hospital");
        assertThat(q).doesNotContain("restaurant");
    }

    @Test
    @DisplayName("COLLEGE: queries amenity=college; does not include restaurant/hotel")
    void testCollege() {
        String q = queryFor("COLLEGE");
        assertThat(q).contains("college");
        assertThat(q).doesNotContain("restaurant");
        assertThat(q).doesNotContain("hotel");
    }

    @Test
    @DisplayName("UNIVERSITY: queries amenity=university; does not include school/hospital")
    void testUniversity() {
        String q = queryFor("UNIVERSITY");
        assertThat(q).contains("university");
        assertThat(q).doesNotContain("hospital");
        assertThat(q).doesNotContain("school");
    }

    @Test
    @DisplayName("LIBRARY: queries amenity=library; does not include supermarket/bank")
    void testLibrary() {
        String q = queryFor("LIBRARY");
        assertThat(q).contains("library");
        assertThat(q).doesNotContain("supermarket");
        assertThat(q).doesNotContain("bank");
    }

    // ── 3. Transit ──────────────────────────────────────────────────────────

    @Test
    @DisplayName("RAILWAY_STATION: queries railway=station/halt excluding subway; does not include restaurant/shop")
    void testRailwayStation() {
        String q = queryFor("RAILWAY_STATION");
        assertThat(q).contains("railway");
        assertThat(q).contains("station");
        assertThat(q).doesNotContain("restaurant");
        assertThat(q).doesNotContain("shop");
    }

    @Test
    @DisplayName("METRO_STATION: queries subway=yes stations; does not include restaurant")
    void testMetroStation() {
        String q = queryFor("METRO_STATION");
        assertThat(q).contains("subway");
        assertThat(q).doesNotContain("restaurant");
        assertThat(q).doesNotContain("hospital");
        assertThat(q).doesNotContain("shop");
    }

    @Test
    @DisplayName("RAILWAY_STATION and METRO_STATION produce different queries")
    void testRailwayVsMetroAreDifferent() {
        String rail = queryFor("RAILWAY_STATION");
        String metro = queryFor("METRO_STATION");
        assertThat(rail).isNotEqualTo(metro);
    }

    @Test
    @DisplayName("BUS_STATION: queries amenity=bus_station and highway=bus_stop; does not include railway")
    void testBusStation() {
        String q = queryFor("BUS_STATION");
        assertThat(q).contains("bus_station");
        assertThat(q).doesNotContain("railway=station");
        assertThat(q).doesNotContain("restaurant");
    }

    @Test
    @DisplayName("AIRPORT: queries aeroway=terminal|aerodrome; does not include restaurant/hotel")
    void testAirport() {
        String q = queryFor("AIRPORT");
        assertThat(q).contains("aeroway");
        assertThat(q).contains("terminal");
        assertThat(q).doesNotContain("restaurant");
        assertThat(q).doesNotContain("hotel");
    }

    // ── 4. Public Infrastructure ────────────────────────────────────────────

    @Test
    @DisplayName("PUBLIC_TOILET: queries amenity=toilets; does not include restaurant/hotel")
    void testPublicToilet() {
        String q = queryFor("PUBLIC_TOILET");
        assertThat(q).contains("toilets");
        assertThat(q).doesNotContain("restaurant");
        assertThat(q).doesNotContain("hotel");
    }

    @Test
    @DisplayName("PARK: queries leisure=park|garden; does not include amenity=hospital")
    void testPark() {
        String q = queryFor("PARK");
        assertThat(q).contains("leisure");
        assertThat(q).contains("park");
        assertThat(q).doesNotContain("hospital");
        assertThat(q).doesNotContain("restaurant");
    }

    @Test
    @DisplayName("PUBLIC_OFFICE: queries townhall|courthouse|post_office and office=government")
    void testPublicOffice() {
        String q = queryFor("PUBLIC_OFFICE");
        assertThat(q).containsAnyOf("townhall", "government", "courthouse");
        assertThat(q).doesNotContain("restaurant");
        assertThat(q).doesNotContain("hotel");
    }

    @Test
    @DisplayName("COMMUNITY_CENTRE: queries amenity=community_centre; does not include restaurant/bank")
    void testCommunityCenter() {
        String q = queryFor("COMMUNITY_CENTRE");
        assertThat(q).contains("community_centre");
        assertThat(q).doesNotContain("restaurant");
        assertThat(q).doesNotContain("bank");
    }

    @Test
    @DisplayName("PARKING: queries amenity=parking; does not include restaurant/hotel")
    void testParking() {
        String q = queryFor("PARKING");
        assertThat(q).contains("parking");
        assertThat(q).doesNotContain("restaurant");
        assertThat(q).doesNotContain("hotel");
    }

    // ── 5. Food & Hospitality ───────────────────────────────────────────────

    @Test
    @DisplayName("RESTAURANT: queries amenity=restaurant|fast_food; does not include hospital/school")
    void testRestaurant() {
        String q = queryFor("RESTAURANT");
        assertThat(q).contains("restaurant");
        assertThat(q).doesNotContain("hospital");
        assertThat(q).doesNotContain("school");
    }

    @Test
    @DisplayName("CAFE: queries amenity=cafe; does not include hospital/school")
    void testCafe() {
        String q = queryFor("CAFE");
        assertThat(q).contains("cafe");
        assertThat(q).doesNotContain("hospital");
        assertThat(q).doesNotContain("school");
    }

    @Test
    @DisplayName("HOTEL: queries tourism=hotel|hostel|guest_house and amenity=hotel; does not include hospital")
    void testHotel() {
        String q = queryFor("HOTEL");
        assertThat(q).contains("hotel");
        assertThat(q).contains("tourism");
        assertThat(q).doesNotContain("hospital");
        assertThat(q).doesNotContain("school");
    }

    // ── 6. Shopping ─────────────────────────────────────────────────────────

    @Test
    @DisplayName("SHOPPING_MALL: queries shop=mall|department_store; does not include restaurant/hospital")
    void testShoppingMall() {
        String q = queryFor("SHOPPING_MALL");
        assertThat(q).contains("mall");
        assertThat(q).doesNotContain("hospital");
        assertThat(q).doesNotContain("restaurant");
    }

    @Test
    @DisplayName("SUPERMARKET: queries shop=supermarket; does not include hospital/hotel")
    void testSupermarket() {
        String q = queryFor("SUPERMARKET");
        assertThat(q).contains("supermarket");
        assertThat(q).doesNotContain("hospital");
        assertThat(q).doesNotContain("hotel");
    }

    @Test
    @DisplayName("MARKET: queries amenity=marketplace|shop=market; does not include hospital/hotel")
    void testMarket() {
        String q = queryFor("MARKET");
        assertThat(q).containsAnyOf("marketplace", "market");
        assertThat(q).doesNotContain("hospital");
        assertThat(q).doesNotContain("hotel");
    }

    // ── 7. Banking ──────────────────────────────────────────────────────────

    @Test
    @DisplayName("BANK: queries amenity=bank; does not include restaurant/school")
    void testBank() {
        String q = queryFor("BANK");
        assertThat(q).contains("bank");
        assertThat(q).doesNotContain("restaurant");
        assertThat(q).doesNotContain("school");
    }

    @Test
    @DisplayName("ATM: queries amenity=atm; does not include restaurant/hotel")
    void testAtm() {
        String q = queryFor("ATM");
        assertThat(q).contains("atm");
        assertThat(q).doesNotContain("restaurant");
        assertThat(q).doesNotContain("hotel");
    }

    // ── Injection safety ────────────────────────────────────────────────────

    @Test
    @DisplayName("Query builder sanitizes special characters in category to prevent QL injection")
    void testInjectionSafetyViaCategory() {
        // If a malicious category is passed, it must not appear literally in the query
        String maliciousCategory = "HOSPITAL\"];rel[\"admin_level\"~\"2\"](1,2,3,4);node[\"foo";
        String q = provider.buildOverpassQuery(S, W, N, E, List.of(maliciousCategory));
        // The malicious input is not a known category so the query returns the boilerplate
        assertThat(q).startsWith("[out:json]");
        assertThat(q).doesNotContain("admin_level");
        assertThat(q).doesNotContain("rel[");
    }

    // ── All-categories ("ALL") query ────────────────────────────────────────

    @Test
    @DisplayName("Query with empty category list includes all major tag types")
    void testQueryAllIncldesAllMajorTagTypes() {
        String q = provider.buildOverpassQuery(S, W, N, E, List.of());
        assertThat(q).contains("hospital");
        assertThat(q).contains("school");
        assertThat(q).contains("railway");
        assertThat(q).contains("tourism");
        assertThat(q).contains("leisure");
        assertThat(q).contains("bank");
    }

    // ── Bbox injection safety ────────────────────────────────────────────────

    @Test
    @DisplayName("Bounding box coordinates appear literally in the query")
    void testBboxAppearsInQuery() {
        String q = provider.buildOverpassQuery(10.1, 20.2, 30.3, 40.4, List.of("HOSPITAL"));
        assertThat(q).contains("10.1,20.2,30.3,40.4");
    }

    // ── resolveCategory unit tests ─────────────────────────────────────────

    @Test
    @DisplayName("resolveCategory: amenity=hospital → HOSPITAL")
    void resolveCategoryHospital() throws Exception {
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        var tags = mapper.readTree("{\"amenity\":\"hospital\",\"name\":\"Test\"}");
        assertThat(provider.resolveCategory(tags)).isEqualTo("HOSPITAL");
    }

    @Test
    @DisplayName("resolveCategory: railway=station + subway=yes → METRO_STATION (not RAILWAY_STATION)")
    void resolveCategoryMetroStation() throws Exception {
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        var tags = mapper.readTree("{\"railway\":\"station\",\"subway\":\"yes\",\"name\":\"Test\"}");
        assertThat(provider.resolveCategory(tags)).isEqualTo("METRO_STATION");
    }

    @Test
    @DisplayName("resolveCategory: railway=station (no subway=yes) → RAILWAY_STATION")
    void resolveCategoryRailwayStation() throws Exception {
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        var tags = mapper.readTree("{\"railway\":\"station\",\"name\":\"Test\"}");
        assertThat(provider.resolveCategory(tags)).isEqualTo("RAILWAY_STATION");
    }

    @Test
    @DisplayName("resolveCategory: tourism=museum → MUSEUM")
    void resolveCategoryMuseum() throws Exception {
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        var tags = mapper.readTree("{\"tourism\":\"museum\",\"name\":\"Test\"}");
        assertThat(provider.resolveCategory(tags)).isEqualTo("MUSEUM");
    }

    @Test
    @DisplayName("resolveCategory: shop=supermarket → SUPERMARKET")
    void resolveCategorySupermarket() throws Exception {
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        var tags = mapper.readTree("{\"shop\":\"supermarket\",\"name\":\"Test\"}");
        assertThat(provider.resolveCategory(tags)).isEqualTo("SUPERMARKET");
    }

    @Test
    @DisplayName("resolveCategory: shop=mall → SHOPPING_MALL")
    void resolveCategoryShoppingMall() throws Exception {
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        var tags = mapper.readTree("{\"shop\":\"mall\",\"name\":\"Test\"}");
        assertThat(provider.resolveCategory(tags)).isEqualTo("SHOPPING_MALL");
    }

    @Test
    @DisplayName("resolveCategory: leisure=park → PARK")
    void resolveCategoryPark() throws Exception {
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        var tags = mapper.readTree("{\"leisure\":\"park\",\"name\":\"Test\"}");
        assertThat(provider.resolveCategory(tags)).isEqualTo("PARK");
    }

    @Test
    @DisplayName("resolveCategory: aeroway=terminal → AIRPORT")
    void resolveCategoryAirport() throws Exception {
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        var tags = mapper.readTree("{\"aeroway\":\"terminal\",\"name\":\"Test\"}");
        assertThat(provider.resolveCategory(tags)).isEqualTo("AIRPORT");
    }

    @Test
    @DisplayName("resolveCategory: office=government → PUBLIC_OFFICE")
    void resolveCategoryGovernmentOffice() throws Exception {
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        var tags = mapper.readTree("{\"office\":\"government\",\"name\":\"Test\"}");
        assertThat(provider.resolveCategory(tags)).isEqualTo("PUBLIC_OFFICE");
    }

    @Test
    @DisplayName("resolveCategory: healthcare=hospital → HOSPITAL (via healthcare map)")
    void resolveCategoryHealthcareHospital() throws Exception {
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        var tags = mapper.readTree("{\"healthcare\":\"hospital\",\"name\":\"Test\"}");
        assertThat(provider.resolveCategory(tags)).isEqualTo("HOSPITAL");
    }

    @Test
    @DisplayName("resolveCategory: unknown tags → null (not fabricated)")
    void resolveCategoryUnknown() throws Exception {
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        var tags = mapper.readTree("{\"building\":\"yes\",\"name\":\"Unknown Building\"}");
        assertThat(provider.resolveCategory(tags)).isNull();
    }
}
