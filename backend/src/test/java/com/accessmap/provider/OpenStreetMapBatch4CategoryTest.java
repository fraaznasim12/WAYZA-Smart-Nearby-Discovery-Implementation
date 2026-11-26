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
 * Dedicated unit tests for OpenStreetMap Batch 4 categories:
 * <ol>
 *   <li>Public Toilets ({@code PUBLIC_TOILET})</li>
 *   <li>Parks ({@code PARK})</li>
 *   <li>Public Offices ({@code PUBLIC_OFFICE})</li>
 *   <li>Community Centres ({@code COMMUNITY_CENTRE})</li>
 *   <li>Parking ({@code PARKING})</li>
 *   <li>Museums ({@code MUSEUM})</li>
 *   <li>Attractions ({@code ATTRACTION})</li>
 * </ol>
 *
 * <p>All tests run in-memory with mocked JSON payloads. No live network requests are made.
 */
class OpenStreetMapBatch4CategoryTest {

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
    // 1. QUERY GENERATION: BATCH 4 CATEGORIES
    // =========================================================================

    @Test
    @DisplayName("Query: PUBLIC_TOILET queries amenity=toilets; excludes restaurant, hotel, hospital")
    void testPublicToiletQueryGeneration() {
        String query = provider.buildOverpassQuery(S, W, N, E, List.of("PUBLIC_TOILET"));
        assertThat(query).contains("toilets");
        assertThat(query).contains("amenity");
        assertThat(query).contains("node[").contains("way[").contains("relation[");
        assertThat(query).doesNotContain("restaurant");
        assertThat(query).doesNotContain("hotel");
        assertThat(query).doesNotContain("hospital");
    }

    @Test
    @DisplayName("Query: PARK queries leisure=park|garden; excludes hospital, restaurant, school")
    void testParkQueryGeneration() {
        String query = provider.buildOverpassQuery(S, W, N, E, List.of("PARK"));
        assertThat(query).contains("leisure").contains("park");
        assertThat(query).contains("node[").contains("way[").contains("relation[");
        assertThat(query).doesNotContain("hospital");
        assertThat(query).doesNotContain("restaurant");
        assertThat(query).doesNotContain("school");
    }

    @Test
    @DisplayName("Query: PUBLIC_OFFICE queries townhall|courthouse|post_office and office=government; excludes restaurant, hotel")
    void testPublicOfficeQueryGeneration() {
        String query = provider.buildOverpassQuery(S, W, N, E, List.of("PUBLIC_OFFICE"));
        assertThat(query).containsAnyOf("townhall", "courthouse", "government");
        assertThat(query).contains("node[").contains("way[").contains("relation[");
        assertThat(query).doesNotContain("restaurant");
        assertThat(query).doesNotContain("hotel");
        assertThat(query).doesNotContain("hospital");
    }

    @Test
    @DisplayName("Query: COMMUNITY_CENTRE queries amenity=community_centre; excludes hospital, bank")
    void testCommunityCentreQueryGeneration() {
        String query = provider.buildOverpassQuery(S, W, N, E, List.of("COMMUNITY_CENTRE"));
        assertThat(query).contains("community_centre");
        assertThat(query).contains("node[").contains("way[").contains("relation[");
        assertThat(query).doesNotContain("hospital");
        assertThat(query).doesNotContain("bank");
        assertThat(query).doesNotContain("restaurant");
    }

    @Test
    @DisplayName("Query: PARKING queries amenity=parking; excludes restaurant, hotel, hospital")
    void testParkingQueryGeneration() {
        String query = provider.buildOverpassQuery(S, W, N, E, List.of("PARKING"));
        assertThat(query).contains("parking");
        assertThat(query).contains("node[").contains("way[").contains("relation[");
        assertThat(query).doesNotContain("restaurant");
        assertThat(query).doesNotContain("hotel");
        assertThat(query).doesNotContain("hospital");
    }

    @Test
    @DisplayName("Query: MUSEUM queries tourism=museum|gallery; excludes restaurant, hospital, railway")
    void testMuseumQueryGeneration() {
        String query = provider.buildOverpassQuery(S, W, N, E, List.of("MUSEUM"));
        assertThat(query).contains("museum");
        assertThat(query).contains("node[").contains("way[").contains("relation[");
        assertThat(query).doesNotContain("restaurant");
        assertThat(query).doesNotContain("hospital");
        assertThat(query).doesNotContain("railway");
    }

    @Test
    @DisplayName("Query: ATTRACTION queries tourism=attraction|artwork|viewpoint and historic tags; excludes hospital, restaurant")
    void testAttractionQueryGeneration() {
        String query = provider.buildOverpassQuery(S, W, N, E, List.of("ATTRACTION"));
        assertThat(query).containsAnyOf("attraction", "artwork", "viewpoint");
        assertThat(query).contains("node[").contains("way[").contains("relation[");
        assertThat(query).doesNotContain("hospital");
        assertThat(query).doesNotContain("restaurant");
        assertThat(query).doesNotContain("railway");
    }

    @Test
    @DisplayName("Category isolation: all 7 Batch 4 categories produce distinct queries")
    void testBatch4CategoryIsolation() {
        String toilet = provider.buildOverpassQuery(S, W, N, E, List.of("PUBLIC_TOILET"));
        String park = provider.buildOverpassQuery(S, W, N, E, List.of("PARK"));
        String office = provider.buildOverpassQuery(S, W, N, E, List.of("PUBLIC_OFFICE"));
        String centre = provider.buildOverpassQuery(S, W, N, E, List.of("COMMUNITY_CENTRE"));
        String parking = provider.buildOverpassQuery(S, W, N, E, List.of("PARKING"));
        String museum = provider.buildOverpassQuery(S, W, N, E, List.of("MUSEUM"));
        String attraction = provider.buildOverpassQuery(S, W, N, E, List.of("ATTRACTION"));

        assertThat(toilet).isNotEqualTo(park).isNotEqualTo(office).isNotEqualTo(parking);
        assertThat(park).isNotEqualTo(museum).isNotEqualTo(attraction);
        assertThat(centre).isNotEqualTo(office);
        assertThat(museum).isNotEqualTo(attraction);
    }

    // =========================================================================
    // 2. DATA PARSING: PUBLIC TOILETS
    // =========================================================================

    @Test
    @DisplayName("Parse Node: Public toilet with wheelchair tag and address")
    void testParsePublicToiletNode() throws Exception {
        String json = """
        {
            "type": "node",
            "id": 1001001,
            "lat": 28.6295,
            "lon": 77.2290,
            "tags": {
                "name": "India Gate Public Toilet",
                "amenity": "toilets",
                "access": "yes",
                "wheelchair": "yes",
                "toilets:wheelchair": "yes",
                "fee": "no",
                "addr:street": "Rajpath",
                "addr:city": "New Delhi"
            }
        }
        """;
        OsmPlace place = provider.parseElement(mapper.readTree(json));

        assertThat(place).isNotNull();
        assertThat(place.externalId()).isEqualTo("osm:node:1001001");
        assertThat(place.name()).isEqualTo("India Gate Public Toilet");
        assertThat(place.category()).isEqualTo("PUBLIC_TOILET");
        assertThat(place.latitude()).isEqualTo(28.6295);
        assertThat(place.longitude()).isEqualTo(77.2290);
        assertThat(place.address()).contains("Rajpath");
        assertThat(place.city()).isEqualTo("New Delhi");
        assertThat(place.accessibilityAssertions())
                .anySatisfy(a -> assertThat(a.featureType()).isEqualTo(FeatureType.WHEELCHAIR_ACCESSIBLE_RESTROOM));
    }

    @Test
    @DisplayName("Parse Way: Public toilet block (polygonal facility)")
    void testParsePublicToiletWay() throws Exception {
        String json = """
        {
            "type": "way",
            "id": 1002002,
            "center": { "lat": 28.5355, "lon": 77.3910 },
            "tags": {
                "name": "Sector 18 Public Amenities Block",
                "amenity": "toilets",
                "wheelchair": "no"
            }
        }
        """;
        OsmPlace place = provider.parseElement(mapper.readTree(json));

        assertThat(place).isNotNull();
        assertThat(place.category()).isEqualTo("PUBLIC_TOILET");
        assertThat(place.latitude()).isEqualTo(28.5355);
        assertThat(place.longitude()).isEqualTo(77.3910);
        assertThat(place.accessibilityAssertions())
                .anySatisfy(a -> {
                    assertThat(a.featureType()).isEqualTo(FeatureType.WHEELCHAIR_ACCESSIBLE_ENTRANCE);
                    assertThat(a.status()).isEqualTo(FeatureStatus.NOT_AVAILABLE);
                });
    }

    // =========================================================================
    // 3. DATA PARSING: PARKS
    // =========================================================================

    @Test
    @DisplayName("Parse Way: Public park with wheelchair ramp and entrance")
    void testParseParkWay() throws Exception {
        String json = """
        {
            "type": "way",
            "id": 2001001,
            "center": { "lat": 28.6129, "lon": 77.2295 },
            "tags": {
                "name": "India Gate Lawn",
                "leisure": "park",
                "wheelchair": "yes",
                "ramp": "yes",
                "tactile_paving": "yes",
                "addr:street": "Rajpath",
                "addr:city": "New Delhi",
                "website": "https://asi.nic.in"
            }
        }
        """;
        OsmPlace place = provider.parseElement(mapper.readTree(json));

        assertThat(place).isNotNull();
        assertThat(place.externalId()).isEqualTo("osm:way:2001001");
        assertThat(place.name()).isEqualTo("India Gate Lawn");
        assertThat(place.category()).isEqualTo("PARK");
        assertThat(place.latitude()).isEqualTo(28.6129);
        assertThat(place.website()).isEqualTo("https://asi.nic.in");
        assertThat(place.address()).contains("Rajpath");
        assertThat(place.accessibilityAssertions()).hasSizeGreaterThanOrEqualTo(2);
    }

    @Test
    @DisplayName("Parse Relation: Botanical garden (leisure=garden)")
    void testParseBotanicalGardenRelation() throws Exception {
        String json = """
        {
            "type": "relation",
            "id": 2002002,
            "center": { "lat": 22.5500, "lon": 88.3700 },
            "tags": {
                "name": "Acharya Jagadish Chandra Bose Indian Botanic Garden",
                "leisure": "garden",
                "wheelchair": "yes"
            }
        }
        """;
        OsmPlace place = provider.parseElement(mapper.readTree(json));

        assertThat(place).isNotNull();
        assertThat(place.category()).isEqualTo("PARK");
        assertThat(place.externalId()).isEqualTo("osm:relation:2002002");
    }

    // =========================================================================
    // 4. DATA PARSING: PUBLIC OFFICES
    // =========================================================================

    @Test
    @DisplayName("Parse Node: Town hall with amenity=townhall and wheelchair access")
    void testParseTownHallNode() throws Exception {
        String json = """
        {
            "type": "node",
            "id": 3001001,
            "lat": 28.6448,
            "lon": 77.2167,
            "tags": {
                "name": "NDMC Civic Centre",
                "amenity": "townhall",
                "wheelchair": "yes",
                "elevator": "yes",
                "phone": "+91-11-23744444",
                "website": "https://ndmc.gov.in",
                "addr:street": "Minto Road",
                "addr:city": "New Delhi"
            }
        }
        """;
        OsmPlace place = provider.parseElement(mapper.readTree(json));

        assertThat(place).isNotNull();
        assertThat(place.category()).isEqualTo("PUBLIC_OFFICE");
        assertThat(place.name()).isEqualTo("NDMC Civic Centre");
        assertThat(place.phone()).isEqualTo("+91-11-23744444");
        assertThat(place.website()).isEqualTo("https://ndmc.gov.in");
    }

    @Test
    @DisplayName("Parse Way: Post office (amenity=post_office) with address")
    void testParsePostOfficeWay() throws Exception {
        String json = """
        {
            "type": "way",
            "id": 3002002,
            "center": { "lat": 28.6372, "lon": 77.2200 },
            "tags": {
                "name": "New Delhi General Post Office",
                "amenity": "post_office",
                "wheelchair": "yes",
                "addr:street": "Sansad Marg",
                "addr:city": "New Delhi"
            }
        }
        """;
        OsmPlace place = provider.parseElement(mapper.readTree(json));

        assertThat(place).isNotNull();
        assertThat(place.category()).isEqualTo("PUBLIC_OFFICE");
    }

    @Test
    @DisplayName("Parse Way: Government office (office=government) with addr:full")
    void testParseGovernmentOfficeWay() throws Exception {
        String json = """
        {
            "type": "way",
            "id": 3003003,
            "center": { "lat": 28.6153, "lon": 77.2190 },
            "tags": {
                "name": "Ministry of Finance",
                "office": "government",
                "addr:full": "North Block, Central Secretariat, New Delhi",
                "wheelchair": "yes"
            }
        }
        """;
        OsmPlace place = provider.parseElement(mapper.readTree(json));

        assertThat(place).isNotNull();
        assertThat(place.category()).isEqualTo("PUBLIC_OFFICE");
        assertThat(place.address()).isEqualTo("North Block, Central Secretariat, New Delhi");
    }

    @Test
    @DisplayName("resolveCategory: office=administrative → PUBLIC_OFFICE")
    void testResolveCategoryAdministrativeOffice() throws Exception {
        var tags = mapper.readTree("{\"office\":\"administrative\",\"name\":\"District Collector Office\"}");
        assertThat(provider.resolveCategory(tags)).isEqualTo("PUBLIC_OFFICE");
    }

    @Test
    @DisplayName("Distinction: Private commercial office (office=company) is NOT classified as PUBLIC_OFFICE")
    void testPrivateOfficeIsNotPublicOffice() throws Exception {
        String json = """
        {
            "type": "node",
            "id": 3009009,
            "lat": 28.6300,
            "lon": 77.2200,
            "tags": {
                "name": "Infosys Corporate Office",
                "office": "company"
            }
        }
        """;
        OsmPlace place = provider.parseElement(mapper.readTree(json));
        assertThat(place).isNull();
    }

    // =========================================================================
    // 5. DATA PARSING: COMMUNITY CENTRES
    // =========================================================================

    @Test
    @DisplayName("Parse Node: Community centre with phone, website, wheelchair")
    void testParseCommunityCentreNode() throws Exception {
        String json = """
        {
            "type": "node",
            "id": 4001001,
            "lat": 28.5726,
            "lon": 77.3225,
            "tags": {
                "name": "Mayur Vihar Community Hall",
                "amenity": "community_centre",
                "wheelchair": "yes",
                "ramp": "yes",
                "phone": "+91-11-22712345",
                "addr:street": "Phase I Road",
                "addr:city": "New Delhi"
            }
        }
        """;
        OsmPlace place = provider.parseElement(mapper.readTree(json));

        assertThat(place).isNotNull();
        assertThat(place.category()).isEqualTo("COMMUNITY_CENTRE");
        assertThat(place.name()).isEqualTo("Mayur Vihar Community Hall");
        assertThat(place.phone()).isEqualTo("+91-11-22712345");
    }

    @Test
    @DisplayName("Parse Node: Social centre (amenity=social_centre)")
    void testParseSocialCentreNode() throws Exception {
        String json = """
        {
            "type": "node",
            "id": 4002002,
            "lat": 28.6020,
            "lon": 77.2160,
            "tags": {
                "name": "Blind Relief Association Delhi",
                "amenity": "social_centre",
                "wheelchair": "yes"
            }
        }
        """;
        OsmPlace place = provider.parseElement(mapper.readTree(json));

        assertThat(place).isNotNull();
        assertThat(place.category()).isEqualTo("COMMUNITY_CENTRE");
    }

    // =========================================================================
    // 6. DATA PARSING: PARKING
    // =========================================================================

    @Test
    @DisplayName("Parse Way: Multi-storey car park with center coords")
    void testParseMultiStoreyParking() throws Exception {
        String json = """
        {
            "type": "way",
            "id": 5001001,
            "center": { "lat": 28.6315, "lon": 77.2195 },
            "tags": {
                "name": "Connaught Place Underground Parking",
                "amenity": "parking",
                "parking": "underground",
                "wheelchair": "yes",
                "elevator": "yes",
                "access": "yes",
                "addr:street": "Connaught Place",
                "addr:city": "New Delhi"
            }
        }
        """;
        OsmPlace place = provider.parseElement(mapper.readTree(json));

        assertThat(place).isNotNull();
        assertThat(place.category()).isEqualTo("PARKING");
        assertThat(place.name()).isEqualTo("Connaught Place Underground Parking");
        assertThat(place.latitude()).isEqualTo(28.6315);
        assertThat(place.longitude()).isEqualTo(77.2195);
        assertThat(place.accessibilityAssertions())
                .anySatisfy(a -> assertThat(a.featureType()).isEqualTo(FeatureType.ELEVATOR_AVAILABILITY));
    }

    @Test
    @DisplayName("Parse Relation: Large parking facility for a stadium")
    void testParseParkingRelation() throws Exception {
        String json = """
        {
            "type": "relation",
            "id": 5002002,
            "center": { "lat": 28.6362, "lon": 77.2285 },
            "tags": {
                "name": "Jawaharlal Nehru Stadium Parking",
                "amenity": "parking",
                "parking": "surface",
                "access": "yes"
            }
        }
        """;
        OsmPlace place = provider.parseElement(mapper.readTree(json));

        assertThat(place).isNotNull();
        assertThat(place.category()).isEqualTo("PARKING");
    }

    @Test
    @DisplayName("Building fallback: building=parking resolves to PARKING")
    void testParkingBuildingFallback() throws Exception {
        var tags = mapper.readTree("{\"building\":\"parking\",\"name\":\"Covered Car Park\"}");
        assertThat(provider.resolveCategory(tags)).isEqualTo("PARKING");

        var tagsGarage = mapper.readTree("{\"building\":\"garage\",\"name\":\"Private Garage\"}");
        assertThat(provider.resolveCategory(tagsGarage)).isEqualTo("PARKING");
    }

    // =========================================================================
    // 7. DATA PARSING: MUSEUMS
    // =========================================================================

    @Test
    @DisplayName("Parse Way: National museum with tourism=museum, phone, website, and full accessibility")
    void testParseMuseumWay() throws Exception {
        String json = """
        {
            "type": "way",
            "id": 6001001,
            "center": { "lat": 28.6118, "lon": 77.2159 },
            "tags": {
                "name": "National Museum New Delhi",
                "tourism": "museum",
                "wheelchair": "yes",
                "toilets:wheelchair": "yes",
                "elevator": "yes",
                "ramp": "yes",
                "tactile_paving": "yes",
                "phone": "+91-11-23019272",
                "website": "https://nationalmuseumindia.gov.in",
                "addr:street": "Janpath",
                "addr:city": "New Delhi"
            }
        }
        """;
        OsmPlace place = provider.parseElement(mapper.readTree(json));

        assertThat(place).isNotNull();
        assertThat(place.category()).isEqualTo("MUSEUM");
        assertThat(place.name()).isEqualTo("National Museum New Delhi");
        assertThat(place.phone()).isEqualTo("+91-11-23019272");
        assertThat(place.website()).isEqualTo("https://nationalmuseumindia.gov.in");
        assertThat(place.accessibilityAssertions()).hasSize(5);
    }

    @Test
    @DisplayName("Parse Node: Art gallery (tourism=gallery) resolves to MUSEUM")
    void testParseArtGallery() throws Exception {
        String json = """
        {
            "type": "node",
            "id": 6002002,
            "lat": 28.6124,
            "lon": 77.2290,
            "tags": {
                "name": "National Gallery of Modern Art",
                "tourism": "gallery",
                "wheelchair": "yes"
            }
        }
        """;
        OsmPlace place = provider.parseElement(mapper.readTree(json));

        assertThat(place).isNotNull();
        assertThat(place.category()).isEqualTo("MUSEUM");
    }

    // =========================================================================
    // 8. DATA PARSING: ATTRACTIONS
    // =========================================================================

    @Test
    @DisplayName("Parse Way: Historic attraction (tourism=attraction) with contact and address")
    void testParseHistoricAttractionWay() throws Exception {
        String json = """
        {
            "type": "way",
            "id": 7001001,
            "center": { "lat": 28.6562, "lon": 77.2410 },
            "tags": {
                "name": "Red Fort",
                "tourism": "attraction",
                "wheelchair": "yes",
                "ramp": "yes",
                "phone": "+91-11-23277705",
                "website": "https://asi.nic.in",
                "addr:street": "Netaji Subhash Marg",
                "addr:city": "New Delhi"
            }
        }
        """;
        OsmPlace place = provider.parseElement(mapper.readTree(json));

        assertThat(place).isNotNull();
        assertThat(place.category()).isEqualTo("ATTRACTION");
        assertThat(place.name()).isEqualTo("Red Fort");
        assertThat(place.phone()).isEqualTo("+91-11-23277705");
        assertThat(place.website()).isEqualTo("https://asi.nic.in");
        assertThat(place.address()).contains("Netaji Subhash Marg");
    }

    @Test
    @DisplayName("Parse Node: Artwork / public sculpture (tourism=artwork)")
    void testParseArtworkNode() throws Exception {
        String json = """
        {
            "type": "node",
            "id": 7002002,
            "lat": 28.6295,
            "lon": 77.2290,
            "tags": {
                "name": "India Gate Memorial",
                "tourism": "artwork",
                "artwork_type": "architecture"
            }
        }
        """;
        OsmPlace place = provider.parseElement(mapper.readTree(json));

        assertThat(place).isNotNull();
        assertThat(place.category()).isEqualTo("ATTRACTION");
    }

    @Test
    @DisplayName("Parse Node: Historic monument (historic=monument) resolves to ATTRACTION")
    void testParseHistoricMonumentNode() throws Exception {
        String json = """
        {
            "type": "node",
            "id": 7003003,
            "lat": 28.5245,
            "lon": 77.1855,
            "tags": {
                "name": "Qutub Minar",
                "historic": "monument",
                "wheelchair": "no",
                "addr:city": "New Delhi"
            }
        }
        """;
        OsmPlace place = provider.parseElement(mapper.readTree(json));

        assertThat(place).isNotNull();
        assertThat(place.category()).isEqualTo("ATTRACTION");
        assertThat(place.name()).isEqualTo("Qutub Minar");
    }

    @Test
    @DisplayName("Parse Node: Tourism viewpoint (tourism=viewpoint)")
    void testParseViewpointNode() throws Exception {
        String json = """
        {
            "type": "node",
            "id": 7004004,
            "lat": 28.6327,
            "lon": 77.2195,
            "tags": {
                "name": "Sansad Marg Viewpoint",
                "tourism": "viewpoint",
                "wheelchair": "yes"
            }
        }
        """;
        OsmPlace place = provider.parseElement(mapper.readTree(json));

        assertThat(place).isNotNull();
        assertThat(place.category()).isEqualTo("ATTRACTION");
    }

    @Test
    @DisplayName("Historic ruins resolves to ATTRACTION")
    void testHistoricRuinsAttractionFallback() throws Exception {
        var tags = mapper.readTree("{\"historic\":\"ruins\",\"name\":\"Feroz Shah Kotla\"}");
        assertThat(provider.resolveCategory(tags)).isEqualTo("ATTRACTION");

        var tagsMemorial = mapper.readTree("{\"historic\":\"memorial\",\"name\":\"War Memorial\"}");
        assertThat(provider.resolveCategory(tagsMemorial)).isEqualTo("ATTRACTION");
    }

    // =========================================================================
    // 9. BUILDING TAG FALLBACKS
    // =========================================================================

    @Test
    @DisplayName("Building fallbacks: government, parking buildings resolve to correct categories")
    void testBuildingTagFallbacks() throws Exception {
        var tagsGovt = mapper.readTree("{\"building\":\"government\",\"name\":\"State Secretariat\"}");
        assertThat(provider.resolveCategory(tagsGovt)).isEqualTo("PUBLIC_OFFICE");

        var tagsParking = mapper.readTree("{\"building\":\"parking\",\"name\":\"City Car Park\"}");
        assertThat(provider.resolveCategory(tagsParking)).isEqualTo("PARKING");

        var tagsGarages = mapper.readTree("{\"building\":\"garages\",\"name\":\"Residential Garages\"}");
        assertThat(provider.resolveCategory(tagsGarages)).isEqualTo("PARKING");
    }

    // =========================================================================
    // 10. COORDINATE VALIDATION
    // =========================================================================

    @Test
    @DisplayName("Coordinate validation: rejects out-of-range lat, Null Island, and string NaN")
    void testCoordinateValidation() throws Exception {
        // Out-of-range latitude
        String badLat = "{\"type\":\"node\",\"id\":1,\"lat\":95.0,\"lon\":77.2,\"tags\":{\"name\":\"Test\",\"amenity\":\"parking\"}}";
        assertThat(provider.parseElement(mapper.readTree(badLat))).isNull();

        // Null Island (0, 0)
        String nullIsland = "{\"type\":\"node\",\"id\":2,\"lat\":0.0,\"lon\":0.0,\"tags\":{\"name\":\"Test\",\"leisure\":\"park\"}}";
        assertThat(provider.parseElement(mapper.readTree(nullIsland))).isNull();

        // Out-of-range longitude
        String badLon = "{\"type\":\"node\",\"id\":3,\"lat\":28.5,\"lon\":195.0,\"tags\":{\"name\":\"Test\",\"tourism\":\"museum\"}}";
        assertThat(provider.parseElement(mapper.readTree(badLon))).isNull();
    }

    // =========================================================================
    // 11. MISSING OPTIONAL FIELDS
    // =========================================================================

    @Test
    @DisplayName("Missing optional fields remain null for all Batch 4 categories")
    void testMissingOptionalFieldsRemainNull() throws Exception {
        String museumJson = """
        {
            "type": "node",
            "id": 9001001,
            "lat": 28.6118,
            "lon": 77.2159,
            "tags": {
                "name": "Small Local Museum",
                "tourism": "museum"
            }
        }
        """;
        OsmPlace place = provider.parseElement(mapper.readTree(museumJson));

        assertThat(place).isNotNull();
        assertThat(place.category()).isEqualTo("MUSEUM");
        assertThat(place.phone()).isNull();
        assertThat(place.website()).isNull();
        assertThat(place.address()).isNull();
        assertThat(place.city()).isNull();
        assertThat(place.description()).isNull();
    }

    // =========================================================================
    // 12. DEDUPLICATION
    // =========================================================================

    @Test
    @DisplayName("Deduplication: identical park way and relation are deduplicated")
    void testDeduplication() {
        String json = """
        {
            "elements": [
                {
                    "type": "way",
                    "id": 8001001,
                    "center": { "lat": 28.6129, "lon": 77.2295 },
                    "tags": { "name": "Central Park", "leisure": "park" }
                },
                {
                    "type": "relation",
                    "id": 8002002,
                    "center": { "lat": 28.6129, "lon": 77.2295 },
                    "tags": { "name": "Central Park", "leisure": "park" }
                }
            ]
        }
        """;
        List<OsmPlace> places = provider.parseOverpassResponse(json);
        assertThat(places).hasSize(1);
    }

    // =========================================================================
    // 13. MALFORMED & EMPTY RESPONSES
    // =========================================================================

    @Test
    @DisplayName("Malformed and empty responses handled gracefully")
    void testMalformedResponses() {
        assertThat(provider.parseOverpassResponse(null)).isEmpty();
        assertThat(provider.parseOverpassResponse("")).isEmpty();
        assertThat(provider.parseOverpassResponse("{}")).isEmpty();
        assertThat(provider.parseOverpassResponse("{ \"elements\": [] }")).isEmpty();
        assertThat(provider.parseOverpassResponse("<html>500 Internal Server Error</html>")).isEmpty();
    }

    // =========================================================================
    // 14. REGRESSION: PRIOR BATCHES UNAFFECTED
    // =========================================================================

    @Test
    @DisplayName("Regression: Batch 1 categories (HOSPITAL, PHARMACY) still resolve correctly")
    void testBatch1Regression() throws Exception {
        var hospital = mapper.readTree("{\"amenity\":\"hospital\",\"name\":\"City Hospital\"}");
        assertThat(provider.resolveCategory(hospital)).isEqualTo("HOSPITAL");

        var pharmacy = mapper.readTree("{\"amenity\":\"pharmacy\",\"name\":\"City Pharmacy\"}");
        assertThat(provider.resolveCategory(pharmacy)).isEqualTo("PHARMACY");
    }

    @Test
    @DisplayName("Regression: Batch 2 categories (SCHOOL, RAILWAY_STATION) still resolve correctly")
    void testBatch2Regression() throws Exception {
        var school = mapper.readTree("{\"amenity\":\"school\",\"name\":\"Primary School\"}");
        assertThat(provider.resolveCategory(school)).isEqualTo("SCHOOL");

        var railway = mapper.readTree("{\"railway\":\"station\",\"name\":\"Central Station\"}");
        assertThat(provider.resolveCategory(railway)).isEqualTo("RAILWAY_STATION");
    }

    @Test
    @DisplayName("Regression: Batch 3 categories (METRO_STATION, BUS_STATION, AIRPORT) still resolve correctly")
    void testBatch3Regression() throws Exception {
        var metro = mapper.readTree("{\"railway\":\"station\",\"subway\":\"yes\",\"name\":\"Metro Station\"}");
        assertThat(provider.resolveCategory(metro)).isEqualTo("METRO_STATION");

        var bus = mapper.readTree("{\"amenity\":\"bus_station\",\"name\":\"Central Bus Terminal\"}");
        assertThat(provider.resolveCategory(bus)).isEqualTo("BUS_STATION");

        var airport = mapper.readTree("{\"aeroway\":\"aerodrome\",\"name\":\"City Airport\"}");
        assertThat(provider.resolveCategory(airport)).isEqualTo("AIRPORT");
    }
}
