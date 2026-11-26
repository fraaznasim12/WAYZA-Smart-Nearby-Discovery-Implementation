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
 * Dedicated unit tests for OpenStreetMap Batch 1 categories:
 * <ol>
 *   <li>Hospitals ({@code HOSPITAL})</li>
 *   <li>Clinics ({@code CLINIC})</li>
 *   <li>Pharmacies ({@code PHARMACY})</li>
 *   <li>Restaurants ({@code RESTAURANT})</li>
 *   <li>Hotels ({@code HOTEL})</li>
 * </ol>
 *
 * <p>All tests run in-memory with mocked JSON payloads — no network requests are made.
 */
class OpenStreetMapBatch1CategoryTest {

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
    // 1. QUERY GENERATION: BATCH 1 CATEGORIES
    // =========================================================================

    @Test
    @DisplayName("Query: HOSPITAL queries amenity=hospital/clinic/doctors, healthcare=hospital, node/way/relation")
    void testHospitalQueryGeneration() {
        String query = provider.buildOverpassQuery(S, W, N, E, List.of("HOSPITAL"));
        assertThat(query).contains("amenity").contains("hospital");
        assertThat(query).contains("node[").contains("way[").contains("relation[");
        assertThat(query).doesNotContain("restaurant");
        assertThat(query).doesNotContain("tourism");
    }

    @Test
    @DisplayName("Query: CLINIC queries amenity=clinic, healthcare=clinic; does not query restaurant/hotel")
    void testClinicQueryGeneration() {
        String query = provider.buildOverpassQuery(S, W, N, E, List.of("CLINIC"));
        assertThat(query).contains("clinic");
        assertThat(query).contains("node[").contains("way[").contains("relation[");
        assertThat(query).doesNotContain("restaurant");
        assertThat(query).doesNotContain("hotel");
    }

    @Test
    @DisplayName("Query: PHARMACY queries amenity=pharmacy, shop=chemist, healthcare=pharmacy; no restaurant/hotel")
    void testPharmacyQueryGeneration() {
        String query = provider.buildOverpassQuery(S, W, N, E, List.of("PHARMACY"));
        assertThat(query).contains("pharmacy");
        assertThat(query).contains("chemist");
        assertThat(query).contains("node[").contains("way[").contains("relation[");
        assertThat(query).doesNotContain("restaurant");
        assertThat(query).doesNotContain("hotel");
    }

    @Test
    @DisplayName("Query: RESTAURANT queries amenity=restaurant|fast_food|food_court; no hospital/hotel")
    void testRestaurantQueryGeneration() {
        String query = provider.buildOverpassQuery(S, W, N, E, List.of("RESTAURANT"));
        assertThat(query).contains("restaurant");
        assertThat(query).contains("fast_food");
        assertThat(query).contains("node[").contains("way[").contains("relation[");
        assertThat(query).doesNotContain("hospital");
        assertThat(query).doesNotContain("hotel");
    }

    @Test
    @DisplayName("Query: HOTEL queries tourism=hotel|hostel|guest_house|motel, amenity=hotel; no restaurant/hospital")
    void testHotelQueryGeneration() {
        String query = provider.buildOverpassQuery(S, W, N, E, List.of("HOTEL"));
        assertThat(query).contains("hotel");
        assertThat(query).contains("tourism");
        assertThat(query).contains("node[").contains("way[").contains("relation[");
        assertThat(query).doesNotContain("restaurant");
        assertThat(query).doesNotContain("hospital");
    }

    // =========================================================================
    // 2. ELEMENT PARSING ACROSS NODE, WAY, RELATION
    // =========================================================================

    @Test
    @DisplayName("Parse Node: Hospital node with standard GPS coordinates")
    void testParseHospitalNode() throws Exception {
        String json = """
        {
            "type": "node",
            "id": 1001,
            "lat": 28.5672,
            "lon": 77.2100,
            "tags": {
                "name": "AIIMS New Delhi",
                "amenity": "hospital",
                "wheelchair": "yes",
                "phone": "+91 11 26588500",
                "website": "https://www.aiims.edu",
                "addr:street": "Sri Aurobindo Marg",
                "addr:city": "New Delhi"
            }
        }
        """;

        OsmPlace place = provider.parseElement(mapper.readTree(json));
        assertThat(place).isNotNull();
        assertThat(place.externalId()).isEqualTo("osm:node:1001");
        assertThat(place.name()).isEqualTo("AIIMS New Delhi");
        assertThat(place.category()).isEqualTo("HOSPITAL");
        assertThat(place.latitude()).isEqualTo(28.5672);
        assertThat(place.longitude()).isEqualTo(77.2100);
        assertThat(place.phone()).isEqualTo("+91 11 26588500");
        assertThat(place.website()).isEqualTo("https://www.aiims.edu");
        assertThat(place.address()).contains("Sri Aurobindo Marg");
        assertThat(place.city()).isEqualTo("New Delhi");
    }

    @Test
    @DisplayName("Parse Way: Clinic way with center coordinates")
    void testParseClinicWay() throws Exception {
        String json = """
        {
            "type": "way",
            "id": 2002,
            "center": {
                "lat": 28.6200,
                "lon": 77.2200
            },
            "tags": {
                "name": "City Care Polyclinic",
                "amenity": "clinic",
                "addr:housenumber": "45-A",
                "addr:street": "Barakhamba Road",
                "addr:neighbourhood": "Connaught Place",
                "addr:city": "New Delhi",
                "contact:phone": "+91 11 23310000"
            }
        }
        """;

        OsmPlace place = provider.parseElement(mapper.readTree(json));
        assertThat(place).isNotNull();
        assertThat(place.externalId()).isEqualTo("osm:way:2002");
        assertThat(place.name()).isEqualTo("City Care Polyclinic");
        assertThat(place.category()).isEqualTo("CLINIC");
        assertThat(place.latitude()).isEqualTo(28.6200);
        assertThat(place.longitude()).isEqualTo(77.2200);
        assertThat(place.address()).contains("45-A");
        assertThat(place.address()).contains("Barakhamba Road");
        assertThat(place.address()).contains("Connaught Place");
        assertThat(place.phone()).isEqualTo("+91 11 23310000");
    }

    @Test
    @DisplayName("Parse Relation: Hotel campus multipolygon relation with center coordinates")
    void testParseHotelRelation() throws Exception {
        String json = """
        {
            "type": "relation",
            "id": 3003,
            "center": {
                "lat": 28.5900,
                "lon": 77.1900
            },
            "tags": {
                "name": "The Taj Mahal Hotel",
                "tourism": "hotel",
                "addr:full": "1 Mansingh Road, South End, New Delhi, 110011",
                "addr:city": "New Delhi",
                "addr:state": "Delhi",
                "addr:postcode": "110011",
                "contact:website": "https://www.tajhotels.com",
                "mobile": "+91 9811000000",
                "wheelchair": "yes"
            }
        }
        """;

        OsmPlace place = provider.parseElement(mapper.readTree(json));
        assertThat(place).isNotNull();
        assertThat(place.externalId()).isEqualTo("osm:relation:3003");
        assertThat(place.name()).isEqualTo("The Taj Mahal Hotel");
        assertThat(place.category()).isEqualTo("HOTEL");
        assertThat(place.latitude()).isEqualTo(28.5900);
        assertThat(place.longitude()).isEqualTo(77.1900);
        assertThat(place.address()).isEqualTo("1 Mansingh Road, South End, New Delhi, 110011");
        assertThat(place.city()).isEqualTo("New Delhi");
        assertThat(place.state()).isEqualTo("Delhi");
        assertThat(place.postalCode()).isEqualTo("110011");
        assertThat(place.website()).isEqualTo("https://www.tajhotels.com");
        assertThat(place.phone()).isEqualTo("+91 9811000000");
    }

    @Test
    @DisplayName("Parse Pharmacy: shop=chemist mapped to PHARMACY")
    void testParseChemistShopToPharmacy() throws Exception {
        String json = """
        {
            "type": "node",
            "id": 4004,
            "lat": 28.6300,
            "lon": 77.2150,
            "tags": {
                "name": "Apollo Pharmacy",
                "shop": "chemist",
                "opening_hours": "24/7"
            }
        }
        """;

        OsmPlace place = provider.parseElement(mapper.readTree(json));
        assertThat(place).isNotNull();
        assertThat(place.category()).isEqualTo("PHARMACY");
        assertThat(place.name()).isEqualTo("Apollo Pharmacy");
    }

    @Test
    @DisplayName("Parse Restaurant: fast_food amenity mapped to RESTAURANT")
    void testParseFastFoodToRestaurant() throws Exception {
        String json = """
        {
            "type": "node",
            "id": 5005,
            "lat": 28.6350,
            "lon": 77.2180,
            "tags": {
                "name": "Haldiram's Express",
                "amenity": "fast_food",
                "cuisine": "indian"
            }
        }
        """;

        OsmPlace place = provider.parseElement(mapper.readTree(json));
        assertThat(place).isNotNull();
        assertThat(place.category()).isEqualTo("RESTAURANT");
        assertThat(place.name()).isEqualTo("Haldiram's Express");
    }

    // =========================================================================
    // 3. ADDRESS PARSING INTEGRITY
    // =========================================================================

    @Test
    @DisplayName("Address: addr:full takes precedence over partial fragments")
    void testAddrFullPrecedence() throws Exception {
        String json = """
        {
            "type": "node",
            "id": 6001,
            "lat": 28.6100,
            "lon": 77.2000,
            "tags": {
                "name": "Full Address Pharmacy",
                "amenity": "pharmacy",
                "addr:full": "Shop 4, Ground Floor, Central Plaza, Delhi",
                "addr:street": "Plaza Street"
            }
        }
        """;

        OsmPlace place = provider.parseElement(mapper.readTree(json));
        assertThat(place).isNotNull();
        assertThat(place.address()).isEqualTo("Shop 4, Ground Floor, Central Plaza, Delhi");
    }

    @Test
    @DisplayName("Address: compound components combined cleanly when addr:full absent")
    void testCompoundAddressAssembly() throws Exception {
        String json = """
        {
            "type": "node",
            "id": 6002,
            "lat": 28.6100,
            "lon": 77.2000,
            "tags": {
                "name": "Dhaba Express",
                "amenity": "restaurant",
                "addr:housenumber": "12",
                "addr:street": "Main Market Road",
                "addr:suburb": "Lajpat Nagar"
            }
        }
        """;

        OsmPlace place = provider.parseElement(mapper.readTree(json));
        assertThat(place).isNotNull();
        assertThat(place.address()).isEqualTo("12, Main Market Road, Lajpat Nagar");
    }

    @Test
    @DisplayName("Address: completely missing address tags returns null address (not fabricated)")
    void testMissingAddressReturnsNull() throws Exception {
        String json = """
        {
            "type": "node",
            "id": 6003,
            "lat": 28.6100,
            "lon": 77.2000,
            "tags": {
                "name": "Corner Cafe",
                "amenity": "cafe"
            }
        }
        """;

        OsmPlace place = provider.parseElement(mapper.readTree(json));
        assertThat(place).isNotNull();
        assertThat(place.address()).isNull();
    }

    // =========================================================================
    // 4. CONTACT PARSING INTEGRITY
    // =========================================================================

    @Test
    @DisplayName("Contact: falls back across phone, contact:phone, mobile, and contact:mobile")
    void testPhoneFallbackChain() throws Exception {
        String jsonMobileOnly = """
        {
            "type": "node",
            "id": 7001,
            "lat": 28.6100,
            "lon": 77.2000,
            "tags": {
                "name": "Mobile Clinic",
                "amenity": "clinic",
                "contact:mobile": "+91 9999988888"
            }
        }
        """;

        OsmPlace place = provider.parseElement(mapper.readTree(jsonMobileOnly));
        assertThat(place).isNotNull();
        assertThat(place.phone()).isEqualTo("+91 9999988888");
    }

    @Test
    @DisplayName("Contact: falls back across website, contact:website, and url")
    void testWebsiteFallbackChain() throws Exception {
        String jsonUrlOnly = """
        {
            "type": "node",
            "id": 7002,
            "lat": 28.6100,
            "lon": 77.2000,
            "tags": {
                "name": "URL Hotel",
                "tourism": "hotel",
                "url": "https://example-hotel.in"
            }
        }
        """;

        OsmPlace place = provider.parseElement(mapper.readTree(jsonUrlOnly));
        assertThat(place).isNotNull();
        assertThat(place.website()).isEqualTo("https://example-hotel.in");
    }

    // =========================================================================
    // 5. COORDINATE VALIDATION & ANOMALY REJECTION
    // =========================================================================

    @Test
    @DisplayName("Coordinates: rejects NaN latitude")
    void testRejectNanLatitude() throws Exception {
        String json = """
        {
            "type": "node",
            "id": 8001,
            "lat": "NaN",
            "lon": 77.2000,
            "tags": { "name": "Broken Hospital", "amenity": "hospital" }
        }
        """;

        OsmPlace place = provider.parseElement(mapper.readTree(json));
        assertThat(place).isNull();
    }

    @Test
    @DisplayName("Coordinates: rejects out-of-range latitude (> 90)")
    void testRejectOutOfrangeLatitude() throws Exception {
        String json = """
        {
            "type": "node",
            "id": 8002,
            "lat": 95.5,
            "lon": 77.2000,
            "tags": { "name": "Polar Hospital", "amenity": "hospital" }
        }
        """;

        OsmPlace place = provider.parseElement(mapper.readTree(json));
        assertThat(place).isNull();
    }

    @Test
    @DisplayName("Coordinates: rejects out-of-range longitude (> 180)")
    void testRejectOutOfrangeLongitude() throws Exception {
        String json = """
        {
            "type": "node",
            "id": 8003,
            "lat": 28.6,
            "lon": 195.0,
            "tags": { "name": "Far East Clinic", "amenity": "clinic" }
        }
        """;

        OsmPlace place = provider.parseElement(mapper.readTree(json));
        assertThat(place).isNull();
    }

    @Test
    @DisplayName("Coordinates: rejects 0.0, 0.0 null island coordinate")
    void testRejectNullIslandCoordinates() throws Exception {
        String json = """
        {
            "type": "node",
            "id": 8004,
            "lat": 0.0,
            "lon": 0.0,
            "tags": { "name": "Null Island Restaurant", "amenity": "restaurant" }
        }
        """;

        OsmPlace place = provider.parseElement(mapper.readTree(json));
        assertThat(place).isNull();
    }

    // =========================================================================
    // 6. DEDUPLICATION & MALFORMED RESPONSE HANDLING
    // =========================================================================

    @Test
    @DisplayName("Response parsing: deduplicates identical OSM element ID in same payload")
    void testDeduplicateIdenticalOsmId() {
        String json = """
        {
            "elements": [
                {
                    "type": "node",
                    "id": 9001,
                    "lat": 28.61,
                    "lon": 77.20,
                    "tags": { "name": "Hotel Sunshine", "tourism": "hotel" }
                },
                {
                    "type": "node",
                    "id": 9001,
                    "lat": 28.61,
                    "lon": 77.20,
                    "tags": { "name": "Hotel Sunshine", "tourism": "hotel" }
                }
            ]
        }
        """;

        List<OsmPlace> places = provider.parseOverpassResponse(json);
        assertThat(places).hasSize(1);
    }

    @Test
    @DisplayName("Response parsing: empty or null string safely returns empty list")
    void testEmptyAndNullResponse() {
        assertThat(provider.parseOverpassResponse(null)).isEmpty();
        assertThat(provider.parseOverpassResponse("")).isEmpty();
        assertThat(provider.parseOverpassResponse("   ")).isEmpty();
    }

    @Test
    @DisplayName("Response parsing: invalid JSON syntax safely returns empty list without throwing")
    void testMalformedJsonHandledGracefully() {
        assertThat(provider.parseOverpassResponse("{not valid json string")).isEmpty();
    }

    @Test
    @DisplayName("Response parsing: JSON without 'elements' array returns empty list")
    void testMissingElementsArrayReturnsEmpty() {
        assertThat(provider.parseOverpassResponse("{\"version\": 0.6, \"generator\": \"Overpass\"}")).isEmpty();
    }
}
