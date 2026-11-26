package com.accessmap.provider;

import com.accessmap.entity.FeatureStatus;
import com.accessmap.entity.FeatureType;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Dedicated unit tests for OpenStreetMap Batch 5 categories:
 * <ol>
 *   <li>Shopping Malls ({@code SHOPPING_MALL})</li>
 *   <li>Supermarkets ({@code SUPERMARKET})</li>
 *   <li>Markets ({@code MARKET})</li>
 *   <li>Banks ({@code BANK})</li>
 *   <li>ATMs ({@code ATM})</li>
 *   <li>Cafes ({@code CAFE})</li>
 * </ol>
 *
 * <p>All tests run in-memory using mocked JSON payloads. No live network requests are made.
 */
class OpenStreetMapBatch5CategoryTest {

    private OpenStreetMapOverpassProvider provider;
    private ObjectMapper mapper;

    private static final double S = 28.5;
    private static final double W = 77.1;
    private static final double N = 28.7;
    private static final double E = 77.3;

    @BeforeEach
    void setUp() {
        provider = new OpenStreetMapOverpassProvider();
        mapper = new ObjectMapper();
    }

    // =========================================================================
    // 1. QUERY GENERATION: BATCH 5 CATEGORIES
    // =========================================================================

    @Test
    @DisplayName("Query: SHOPPING_MALL queries shop=mall|department_store and building=mall; excludes restaurant, hospital")
    void testShoppingMallQueryGeneration() {
        String q = provider.buildOverpassQuery(S, W, N, E, List.of("SHOPPING_MALL"));
        assertThat(q).contains("shop");
        assertThat(q).contains("mall");
        assertThat(q).contains("department_store");
        assertThat(q).contains("building");
        assertThat(q).doesNotContain("restaurant");
        assertThat(q).doesNotContain("hospital");
        assertThat(q).doesNotContain("school");
    }

    @Test
    @DisplayName("Query: SUPERMARKET queries shop=supermarket and amenity=supermarket; excludes hospital, hotel")
    void testSupermarketQueryGeneration() {
        String q = provider.buildOverpassQuery(S, W, N, E, List.of("SUPERMARKET"));
        assertThat(q).contains("supermarket");
        assertThat(q).doesNotContain("hospital");
        assertThat(q).doesNotContain("hotel");
        assertThat(q).doesNotContain("school");
    }

    @Test
    @DisplayName("Query: MARKET queries amenity=marketplace and shop=market; excludes hospital, hotel")
    void testMarketQueryGeneration() {
        String q = provider.buildOverpassQuery(S, W, N, E, List.of("MARKET"));
        assertThat(q).containsAnyOf("marketplace", "market");
        assertThat(q).doesNotContain("hospital");
        assertThat(q).doesNotContain("hotel");
        assertThat(q).doesNotContain("school");
    }

    @Test
    @DisplayName("Query: BANK queries amenity=bank; excludes restaurant, school, atm query clause")
    void testBankQueryGeneration() {
        String q = provider.buildOverpassQuery(S, W, N, E, List.of("BANK"));
        assertThat(q).contains("amenity");
        assertThat(q).contains("bank");
        assertThat(q).doesNotContain("restaurant");
        assertThat(q).doesNotContain("school");
        assertThat(q).doesNotContain("amenity\"=\"atm");
    }

    @Test
    @DisplayName("Query: ATM queries amenity=atm independently; excludes restaurant, hotel, bank query clause")
    void testAtmQueryGeneration() {
        String q = provider.buildOverpassQuery(S, W, N, E, List.of("ATM"));
        assertThat(q).contains("amenity");
        assertThat(q).contains("atm");
        assertThat(q).doesNotContain("restaurant");
        assertThat(q).doesNotContain("hotel");
        assertThat(q).doesNotContain("amenity\"=\"bank");
    }

    @Test
    @DisplayName("Query: CAFE queries amenity=cafe; excludes restaurant, fast_food, food_court")
    void testCafeQueryGeneration() {
        String q = provider.buildOverpassQuery(S, W, N, E, List.of("CAFE"));
        assertThat(q).contains("amenity");
        assertThat(q).contains("cafe");
        assertThat(q).doesNotContain("restaurant");
        assertThat(q).doesNotContain("fast_food");
        assertThat(q).doesNotContain("food_court");
        assertThat(q).doesNotContain("hospital");
    }

    @Test
    @DisplayName("Mutual isolation: Bank and ATM produce distinct and isolated queries")
    void testBankVsAtmQueryIsolation() {
        String bankQuery = provider.buildOverpassQuery(S, W, N, E, List.of("BANK"));
        String atmQuery = provider.buildOverpassQuery(S, W, N, E, List.of("ATM"));
        assertThat(bankQuery).isNotEqualTo(atmQuery);
        assertThat(bankQuery).contains("bank").doesNotContain("amenity\"=\"atm");
        assertThat(atmQuery).contains("atm").doesNotContain("amenity\"=\"bank");
    }

    @Test
    @DisplayName("Mutual isolation: Cafe and Restaurant produce distinct queries")
    void testCafeVsRestaurantQueryIsolation() {
        String cafeQuery = provider.buildOverpassQuery(S, W, N, E, List.of("CAFE"));
        String restQuery = provider.buildOverpassQuery(S, W, N, E, List.of("RESTAURANT"));
        assertThat(cafeQuery).isNotEqualTo(restQuery);
        assertThat(cafeQuery).contains("cafe").doesNotContain("restaurant");
        assertThat(restQuery).contains("restaurant").doesNotContain("cafe");
    }

    @Test
    @DisplayName("Mutual isolation: Shopping Mall and Market produce distinct queries")
    void testMallVsMarketQueryIsolation() {
        String mallQuery = provider.buildOverpassQuery(S, W, N, E, List.of("SHOPPING_MALL"));
        String marketQuery = provider.buildOverpassQuery(S, W, N, E, List.of("MARKET"));
        assertThat(mallQuery).isNotEqualTo(marketQuery);
        assertThat(mallQuery).contains("mall").doesNotContain("marketplace");
        assertThat(marketQuery).contains("marketplace").doesNotContain("department_store");
    }

    // =========================================================================
    // 2. PARSING: SHOPPING_MALL (Node, Way, Relation, Fallback)
    // =========================================================================

    @Test
    @DisplayName("Parse: Shopping Mall node with shop=mall resolves correctly")
    void testParseShoppingMallNode() {
        String json = """
        {
          "elements": [
            {
              "type": "node",
              "id": 5001,
              "lat": 28.5355,
              "lon": 77.2185,
              "tags": {
                "name": "Select CITYWALK",
                "shop": "mall",
                "addr:street": "Saket District Centre",
                "addr:city": "New Delhi",
                "wheelchair": "yes"
              }
            }
          ]
        }
        """;
        List<OsmPlace> places = provider.parseOverpassResponse(json);
        assertThat(places).hasSize(1);
        OsmPlace p = places.get(0);
        assertThat(p.externalId()).isEqualTo("osm:node:5001");
        assertThat(p.name()).isEqualTo("Select CITYWALK");
        assertThat(p.category()).isEqualTo("SHOPPING_MALL");
        assertThat(p.latitude()).isEqualTo(28.5355);
        assertThat(p.longitude()).isEqualTo(77.2185);
        assertThat(p.address()).isEqualTo("Saket District Centre");
        assertThat(p.city()).isEqualTo("New Delhi");
        assertThat(p.accessibilityAssertions()).isNotEmpty();
        assertThat(p.accessibilityAssertions().get(0).featureType())
                .isEqualTo(FeatureType.WHEELCHAIR_ACCESSIBLE_ENTRANCE);
        assertThat(p.accessibilityAssertions().get(0).status())
                .isEqualTo(FeatureStatus.AVAILABLE);
    }

    @Test
    @DisplayName("Parse: Shopping Mall way with building=mall fallback resolves correctly")
    void testParseShoppingMallBuildingFallback() {
        String json = """
        {
          "elements": [
            {
              "type": "way",
              "id": 5002,
              "center": { "lat": 28.5020, "lon": 77.0850 },
              "tags": {
                "name": "Ambience Mall",
                "building": "mall",
                "addr:city": "Gurugram"
              }
            }
          ]
        }
        """;
        List<OsmPlace> places = provider.parseOverpassResponse(json);
        assertThat(places).hasSize(1);
        OsmPlace p = places.get(0);
        assertThat(p.name()).isEqualTo("Ambience Mall");
        assertThat(p.category()).isEqualTo("SHOPPING_MALL");
        assertThat(p.latitude()).isEqualTo(28.5020);
        assertThat(p.longitude()).isEqualTo(77.0850);
        assertThat(p.city()).isEqualTo("Gurugram");
    }

    @Test
    @DisplayName("Parse: Department store with shop=department_store resolves to SHOPPING_MALL")
    void testParseDepartmentStore() {
        String json = """
        {
          "elements": [
            {
              "type": "node",
              "id": 5003,
              "lat": 28.6328,
              "lon": 77.2197,
              "tags": {
                "name": "Shoppers Stop",
                "shop": "department_store",
                "phone": "+91-11-23456789"
              }
            }
          ]
        }
        """;
        List<OsmPlace> places = provider.parseOverpassResponse(json);
        assertThat(places).hasSize(1);
        assertThat(places.get(0).category()).isEqualTo("SHOPPING_MALL");
        assertThat(places.get(0).phone()).isEqualTo("+91-11-23456789");
    }

    // =========================================================================
    // 3. PARSING: SUPERMARKET (Node, Way, building fallback)
    // =========================================================================

    @Test
    @DisplayName("Parse: Supermarket node with shop=supermarket resolves correctly")
    void testParseSupermarketNode() {
        String json = """
        {
          "elements": [
            {
              "type": "node",
              "id": 5010,
              "lat": 28.5700,
              "lon": 77.2400,
              "tags": {
                "name": "Big Bazaar",
                "shop": "supermarket",
                "addr:street": "Lajpat Nagar",
                "addr:city": "New Delhi",
                "website": "https://www.bigbazaar.com"
              }
            }
          ]
        }
        """;
        List<OsmPlace> places = provider.parseOverpassResponse(json);
        assertThat(places).hasSize(1);
        OsmPlace p = places.get(0);
        assertThat(p.name()).isEqualTo("Big Bazaar");
        assertThat(p.category()).isEqualTo("SUPERMARKET");
        assertThat(p.website()).isEqualTo("https://www.bigbazaar.com");
    }

    @Test
    @DisplayName("Parse: Supermarket way with building=supermarket fallback resolves correctly")
    void testParseSupermarketBuildingFallback() {
        String json = """
        {
          "elements": [
            {
              "type": "way",
              "id": 5011,
              "center": { "lat": 28.5800, "lon": 77.2500 },
              "tags": {
                "name": "Spencer's Retail",
                "building": "supermarket",
                "addr:city": "New Delhi"
              }
            }
          ]
        }
        """;
        List<OsmPlace> places = provider.parseOverpassResponse(json);
        assertThat(places).hasSize(1);
        assertThat(places.get(0).name()).isEqualTo("Spencer's Retail");
        assertThat(places.get(0).category()).isEqualTo("SUPERMARKET");
    }

    @Test
    @DisplayName("Parse: Convenience store with shop=convenience resolves to SUPERMARKET")
    void testParseConvenienceStore() {
        String json = """
        {
          "elements": [
            {
              "type": "node",
              "id": 5012,
              "lat": 28.5900,
              "lon": 77.2600,
              "tags": {
                "name": "24 Seven",
                "shop": "convenience"
              }
            }
          ]
        }
        """;
        List<OsmPlace> places = provider.parseOverpassResponse(json);
        assertThat(places).hasSize(1);
        assertThat(places.get(0).category()).isEqualTo("SUPERMARKET");
    }

    // =========================================================================
    // 4. PARSING: MARKET (Node, Way, Relation)
    // =========================================================================

    @Test
    @DisplayName("Parse: Market node with amenity=marketplace resolves correctly")
    void testParseMarketplaceNode() {
        String json = """
        {
          "elements": [
            {
              "type": "node",
              "id": 5020,
              "lat": 28.6506,
              "lon": 77.2303,
              "tags": {
                "name": "Chandni Chowk Market",
                "amenity": "marketplace",
                "addr:city": "Old Delhi"
              }
            }
          ]
        }
        """;
        List<OsmPlace> places = provider.parseOverpassResponse(json);
        assertThat(places).hasSize(1);
        OsmPlace p = places.get(0);
        assertThat(p.name()).isEqualTo("Chandni Chowk Market");
        assertThat(p.category()).isEqualTo("MARKET");
    }

    @Test
    @DisplayName("Parse: Market node with shop=market resolves correctly")
    void testParseShopMarketNode() {
        String json = """
        {
          "elements": [
            {
              "type": "node",
              "id": 5021,
              "lat": 28.6289,
              "lon": 77.2065,
              "tags": {
                "name": "Gole Market",
                "shop": "market"
              }
            }
          ]
        }
        """;
        List<OsmPlace> places = provider.parseOverpassResponse(json);
        assertThat(places).hasSize(1);
        assertThat(places.get(0).name()).isEqualTo("Gole Market");
        assertThat(places.get(0).category()).isEqualTo("MARKET");
    }

    @Test
    @DisplayName("Parse: Market relation with center coordinates resolves correctly")
    void testParseMarketRelation() {
        String json = """
        {
          "elements": [
            {
              "type": "relation",
              "id": 5022,
              "center": { "lat": 28.5830, "lon": 77.2340 },
              "tags": {
                "name": "INA Market",
                "amenity": "marketplace",
                "wheelchair": "limited"
              }
            }
          ]
        }
        """;
        List<OsmPlace> places = provider.parseOverpassResponse(json);
        assertThat(places).hasSize(1);
        OsmPlace p = places.get(0);
        assertThat(p.externalId()).isEqualTo("osm:relation:5022");
        assertThat(p.name()).isEqualTo("INA Market");
        assertThat(p.category()).isEqualTo("MARKET");
        assertThat(p.latitude()).isEqualTo(28.5830);
        assertThat(p.longitude()).isEqualTo(77.2340);
        assertThat(p.accessibilityAssertions()).isNotEmpty();
        assertThat(p.accessibilityAssertions().get(0).status())
                .isEqualTo(FeatureStatus.NOT_VERIFIED);
    }

    // =========================================================================
    // 5. PARSING: BANK (Node, Way, building fallback, distinction from ATM)
    // =========================================================================

    @Test
    @DisplayName("Parse: Bank node with amenity=bank and atm=yes resolves to BANK, not ATM")
    void testParseBankWithAtmTag() {
        String json = """
        {
          "elements": [
            {
              "type": "node",
              "id": 5030,
              "lat": 28.6315,
              "lon": 77.2167,
              "tags": {
                "name": "State Bank of India",
                "amenity": "bank",
                "atm": "yes",
                "addr:street": "Parliament Street",
                "addr:city": "New Delhi",
                "phone": "+91-11-23374000"
              }
            }
          ]
        }
        """;
        List<OsmPlace> places = provider.parseOverpassResponse(json);
        assertThat(places).hasSize(1);
        OsmPlace p = places.get(0);
        assertThat(p.name()).isEqualTo("State Bank of India");
        assertThat(p.category()).isEqualTo("BANK");
        assertThat(p.phone()).isEqualTo("+91-11-23374000");
    }

    @Test
    @DisplayName("Parse: Bank way with building=bank fallback resolves to BANK")
    void testParseBankBuildingFallback() {
        String json = """
        {
          "elements": [
            {
              "type": "way",
              "id": 5031,
              "center": { "lat": 28.6300, "lon": 77.2200 },
              "tags": {
                "name": "Reserve Bank of India Regional Office",
                "building": "bank",
                "addr:city": "New Delhi"
              }
            }
          ]
        }
        """;
        List<OsmPlace> places = provider.parseOverpassResponse(json);
        assertThat(places).hasSize(1);
        assertThat(places.get(0).name()).isEqualTo("Reserve Bank of India Regional Office");
        assertThat(places.get(0).category()).isEqualTo("BANK");
    }

    // =========================================================================
    // 6. PARSING: ATM (Independent Node, Way)
    // =========================================================================

    @Test
    @DisplayName("Parse: Standalone ATM node with amenity=atm resolves to ATM")
    void testParseStandaloneAtm() {
        String json = """
        {
          "elements": [
            {
              "type": "node",
              "id": 5040,
              "lat": 28.6320,
              "lon": 77.2170,
              "tags": {
                "name": "HDFC Bank ATM",
                "amenity": "atm",
                "operator": "HDFC Bank",
                "wheelchair": "yes"
              }
            }
          ]
        }
        """;
        List<OsmPlace> places = provider.parseOverpassResponse(json);
        assertThat(places).hasSize(1);
        OsmPlace p = places.get(0);
        assertThat(p.externalId()).isEqualTo("osm:node:5040");
        assertThat(p.name()).isEqualTo("HDFC Bank ATM");
        assertThat(p.category()).isEqualTo("ATM");
        assertThat(p.accessibilityAssertions()).isNotEmpty();
        assertThat(p.accessibilityAssertions().get(0).status())
                .isEqualTo(FeatureStatus.AVAILABLE);
    }

    @Test
    @DisplayName("Parse: ATM way with center coordinates resolves to ATM")
    void testParseAtmWay() {
        String json = """
        {
          "elements": [
            {
              "type": "way",
              "id": 5041,
              "center": { "lat": 28.5500, "lon": 77.2000 },
              "tags": {
                "name": "ICICI Bank ATM Kiosk",
                "amenity": "atm"
              }
            }
          ]
        }
        """;
        List<OsmPlace> places = provider.parseOverpassResponse(json);
        assertThat(places).hasSize(1);
        assertThat(places.get(0).name()).isEqualTo("ICICI Bank ATM Kiosk");
        assertThat(places.get(0).category()).isEqualTo("ATM");
    }

    // =========================================================================
    // 7. PARSING: CAFE (Node, Way, Distinction from Restaurant)
    // =========================================================================

    @Test
    @DisplayName("Parse: Cafe node with amenity=cafe resolves to CAFE")
    void testParseCafeNode() {
        String json = """
        {
          "elements": [
            {
              "type": "node",
              "id": 5050,
              "lat": 28.6340,
              "lon": 77.2180,
              "tags": {
                "name": "Cafe Coffee Day",
                "amenity": "cafe",
                "addr:street": "Connaught Place",
                "addr:city": "New Delhi",
                "phone": "+91-11-23321234",
                "website": "https://www.cafecoffeeday.com"
              }
            }
          ]
        }
        """;
        List<OsmPlace> places = provider.parseOverpassResponse(json);
        assertThat(places).hasSize(1);
        OsmPlace p = places.get(0);
        assertThat(p.name()).isEqualTo("Cafe Coffee Day");
        assertThat(p.category()).isEqualTo("CAFE");
        assertThat(p.phone()).isEqualTo("+91-11-23321234");
        assertThat(p.website()).isEqualTo("https://www.cafecoffeeday.com");
    }

    @Test
    @DisplayName("Parse: Cafe way with center coordinates resolves to CAFE")
    void testParseCafeWay() {
        String json = """
        {
          "elements": [
            {
              "type": "way",
              "id": 5051,
              "center": { "lat": 28.5540, "lon": 77.1930 },
              "tags": {
                "name": "Blue Tokai Coffee Roasters",
                "amenity": "cafe",
                "addr:city": "Hauz Khas"
              }
            }
          ]
        }
        """;
        List<OsmPlace> places = provider.parseOverpassResponse(json);
        assertThat(places).hasSize(1);
        assertThat(places.get(0).name()).isEqualTo("Blue Tokai Coffee Roasters");
        assertThat(places.get(0).category()).isEqualTo("CAFE");
    }

    // =========================================================================
    // 8. EXCLUSIONS & DISTINCTION TESTS
    // =========================================================================

    @Test
    @DisplayName("Exclusion: Individual clothing shop (shop=clothes) is not confused with shopping mall or supermarket")
    void testIndividualShopNotShoppingMall() {
        String json = """
        {
          "elements": [
            {
              "type": "node",
              "id": 5060,
              "lat": 28.5300,
              "lon": 77.2200,
              "tags": {
                "name": "Zara Boutique",
                "shop": "clothes"
              }
            }
          ]
        }
        """;
        List<OsmPlace> places = provider.parseOverpassResponse(json);
        assertThat(places).isEmpty();
    }

    @Test
    @DisplayName("Exclusion: Bakery shop (shop=bakery) is not mapped to supermarket or cafe")
    void testBakeryNotSupermarketOrCafe() {
        String json = """
        {
          "elements": [
            {
              "type": "node",
              "id": 5061,
              "lat": 28.5310,
              "lon": 77.2210,
              "tags": {
                "name": "Wenger's Bakery",
                "shop": "bakery"
              }
            }
          ]
        }
        """;
        List<OsmPlace> places = provider.parseOverpassResponse(json);
        assertThat(places).isEmpty();
    }

    // =========================================================================
    // 9. COORDINATE VALIDATION & ERROR RESILIENCE
    // =========================================================================

    @Test
    @DisplayName("Coordinate validation: Reject NaN coordinates")
    void testRejectNaNCoordinates() {
        String json = """
        {
          "elements": [
            {
              "type": "node",
              "id": 5070,
              "lat": "NaN",
              "lon": 77.2200,
              "tags": {
                "name": "Invalid Lat Bank",
                "amenity": "bank"
              }
            }
          ]
        }
        """;
        List<OsmPlace> places = provider.parseOverpassResponse(json);
        assertThat(places).isEmpty();
    }

    @Test
    @DisplayName("Coordinate validation: Reject Null Island (0.0, 0.0)")
    void testRejectNullIslandCoordinates() {
        String json = """
        {
          "elements": [
            {
              "type": "node",
              "id": 5071,
              "lat": 0.0,
              "lon": 0.0,
              "tags": {
                "name": "Null Island Cafe",
                "amenity": "cafe"
              }
            }
          ]
        }
        """;
        List<OsmPlace> places = provider.parseOverpassResponse(json);
        assertThat(places).isEmpty();
    }

    @Test
    @DisplayName("Coordinate validation: Reject out-of-range latitude (> 90)")
    void testRejectOutOfRangeCoordinates() {
        String json = """
        {
          "elements": [
            {
              "type": "node",
              "id": 5072,
              "lat": 95.0,
              "lon": 77.2200,
              "tags": {
                "name": "North Pole Mall",
                "shop": "mall"
              }
            }
          ]
        }
        """;
        List<OsmPlace> places = provider.parseOverpassResponse(json);
        assertThat(places).isEmpty();
    }

    @Test
    @DisplayName("Parsing: Missing optional fields remain null without placeholder fabrication")
    void testMissingFieldsRemainNull() {
        String json = """
        {
          "elements": [
            {
              "type": "node",
              "id": 5073,
              "lat": 28.6000,
              "lon": 77.2000,
              "tags": {
                "name": "Bare ATM",
                "amenity": "atm"
              }
            }
          ]
        }
        """;
        List<OsmPlace> places = provider.parseOverpassResponse(json);
        assertThat(places).hasSize(1);
        OsmPlace p = places.get(0);
        assertThat(p.address()).isNull();
        assertThat(p.city()).isNull();
        assertThat(p.state()).isNull();
        assertThat(p.postalCode()).isNull();
        assertThat(p.phone()).isNull();
        assertThat(p.website()).isNull();
        assertThat(p.description()).isNull();
    }

    @Test
    @DisplayName("Parsing: Elements with blank names are skipped")
    void testBlankNameIsSkipped() {
        String json = """
        {
          "elements": [
            {
              "type": "node",
              "id": 5074,
              "lat": 28.6000,
              "lon": 77.2000,
              "tags": {
                "name": "   ",
                "amenity": "bank"
              }
            }
          ]
        }
        """;
        List<OsmPlace> places = provider.parseOverpassResponse(json);
        assertThat(places).isEmpty();
    }

    @Test
    @DisplayName("Deduplication: Duplicate OSM ID and type are deduplicated")
    void testDeduplication() {
        String json = """
        {
          "elements": [
            {
              "type": "node",
              "id": 5080,
              "lat": 28.6000,
              "lon": 77.2000,
              "tags": {
                "name": "Canara Bank",
                "amenity": "bank"
              }
            },
            {
              "type": "node",
              "id": 5080,
              "lat": 28.6000,
              "lon": 77.2000,
              "tags": {
                "name": "Canara Bank Duplicate",
                "amenity": "bank"
              }
            }
          ]
        }
        """;
        List<OsmPlace> places = provider.parseOverpassResponse(json);
        assertThat(places).hasSize(1);
        assertThat(places.get(0).externalId()).isEqualTo("osm:node:5080");
    }

    @Test
    @DisplayName("Resilience: Empty and malformed responses return empty lists gracefully")
    void testEmptyAndMalformedResponses() {
        assertThat(provider.parseOverpassResponse("")).isEmpty();
        assertThat(provider.parseOverpassResponse("   ")).isEmpty();
        assertThat(provider.parseOverpassResponse("<html>Error 504</html>")).isEmpty();
        assertThat(provider.parseOverpassResponse("{\"version\": 0.6}")).isEmpty();
        assertThat(provider.parseOverpassResponse("{\"elements\": []}")).isEmpty();
    }

    // =========================================================================
    // 10. REGRESSION PRESERVATION: BATCHES 1, 2, 3, 4
    // =========================================================================

    @Test
    @DisplayName("Regression: Batch 1 categories (HOSPITAL, CLINIC, PHARMACY, RESTAURANT, HOTEL) remain functional")
    void testBatch1CategoriesUnaffected() {
        assertThat(provider.buildOverpassQuery(S, W, N, E, List.of("HOSPITAL"))).contains("hospital");
        assertThat(provider.buildOverpassQuery(S, W, N, E, List.of("CLINIC"))).contains("clinic");
        assertThat(provider.buildOverpassQuery(S, W, N, E, List.of("PHARMACY"))).contains("pharmacy");
        assertThat(provider.buildOverpassQuery(S, W, N, E, List.of("RESTAURANT"))).contains("restaurant");
        assertThat(provider.buildOverpassQuery(S, W, N, E, List.of("HOTEL"))).contains("hotel");
    }

    @Test
    @DisplayName("Regression: Batch 2 categories (SCHOOL, COLLEGE, UNIVERSITY, LIBRARY, RAILWAY_STATION) remain functional")
    void testBatch2CategoriesUnaffected() {
        assertThat(provider.buildOverpassQuery(S, W, N, E, List.of("SCHOOL"))).contains("school");
        assertThat(provider.buildOverpassQuery(S, W, N, E, List.of("COLLEGE"))).contains("college");
        assertThat(provider.buildOverpassQuery(S, W, N, E, List.of("UNIVERSITY"))).contains("university");
        assertThat(provider.buildOverpassQuery(S, W, N, E, List.of("LIBRARY"))).contains("library");
        assertThat(provider.buildOverpassQuery(S, W, N, E, List.of("RAILWAY_STATION"))).contains("station");
    }

    @Test
    @DisplayName("Regression: Batch 3 categories (METRO_STATION, BUS_STATION, AIRPORT) remain functional")
    void testBatch3CategoriesUnaffected() {
        assertThat(provider.buildOverpassQuery(S, W, N, E, List.of("METRO_STATION"))).contains("subway");
        assertThat(provider.buildOverpassQuery(S, W, N, E, List.of("BUS_STATION"))).contains("bus_station");
        assertThat(provider.buildOverpassQuery(S, W, N, E, List.of("AIRPORT"))).contains("aeroway");
    }

    @Test
    @DisplayName("Regression: Batch 4 categories (PUBLIC_TOILET, PARK, PUBLIC_OFFICE, COMMUNITY_CENTRE, PARKING, MUSEUM, ATTRACTION) remain functional")
    void testBatch4CategoriesUnaffected() {
        assertThat(provider.buildOverpassQuery(S, W, N, E, List.of("PUBLIC_TOILET"))).contains("toilets");
        assertThat(provider.buildOverpassQuery(S, W, N, E, List.of("PARK"))).contains("park");
        assertThat(provider.buildOverpassQuery(S, W, N, E, List.of("PUBLIC_OFFICE"))).contains("townhall");
        assertThat(provider.buildOverpassQuery(S, W, N, E, List.of("COMMUNITY_CENTRE"))).contains("community_centre");
        assertThat(provider.buildOverpassQuery(S, W, N, E, List.of("PARKING"))).contains("parking");
        assertThat(provider.buildOverpassQuery(S, W, N, E, List.of("MUSEUM"))).contains("museum");
        assertThat(provider.buildOverpassQuery(S, W, N, E, List.of("ATTRACTION"))).contains("attraction");
    }
}
