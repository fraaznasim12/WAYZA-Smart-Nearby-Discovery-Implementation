package com.accessmap.provider;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Dedicated unit tests for OpenStreetMap Batch 2 categories:
 * <ol>
 *   <li>Schools ({@code SCHOOL})</li>
 *   <li>Colleges ({@code COLLEGE})</li>
 *   <li>Universities ({@code UNIVERSITY})</li>
 *   <li>Libraries ({@code LIBRARY})</li>
 *   <li>Railway Stations ({@code RAILWAY_STATION})</li>
 * </ol>
 *
 * <p>All tests run in-memory with mocked JSON payloads — no network requests are made.
 */
class OpenStreetMapBatch2CategoryTest {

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
    // 1. QUERY GENERATION: BATCH 2 CATEGORIES
    // =========================================================================

    @Test
    @DisplayName("Query: SCHOOL queries amenity=school; excludes college, university, restaurant")
    void testSchoolQueryGeneration() {
        String query = provider.buildOverpassQuery(S, W, N, E, List.of("SCHOOL"));
        assertThat(query).contains("amenity").contains("school");
        assertThat(query).contains("node[").contains("way[").contains("relation[");
        assertThat(query).doesNotContain("college");
        assertThat(query).doesNotContain("university");
        assertThat(query).doesNotContain("restaurant");
        assertThat(query).doesNotContain("railway");
    }

    @Test
    @DisplayName("Query: COLLEGE queries amenity=college; excludes school, university, hospital")
    void testCollegeQueryGeneration() {
        String query = provider.buildOverpassQuery(S, W, N, E, List.of("COLLEGE"));
        assertThat(query).contains("amenity").contains("college");
        assertThat(query).contains("node[").contains("way[").contains("relation[");
        assertThat(query).doesNotContain("school");
        assertThat(query).doesNotContain("university");
        assertThat(query).doesNotContain("hospital");
    }

    @Test
    @DisplayName("Query: UNIVERSITY queries amenity=university; excludes school, college, hotel")
    void testUniversityQueryGeneration() {
        String query = provider.buildOverpassQuery(S, W, N, E, List.of("UNIVERSITY"));
        assertThat(query).contains("amenity").contains("university");
        assertThat(query).contains("node[").contains("way[").contains("relation[");
        assertThat(query).doesNotContain("school");
        assertThat(query).doesNotContain("college");
        assertThat(query).doesNotContain("hotel");
    }

    @Test
    @DisplayName("Query: LIBRARY queries amenity=library; excludes school, university, restaurant")
    void testLibraryQueryGeneration() {
        String query = provider.buildOverpassQuery(S, W, N, E, List.of("LIBRARY"));
        assertThat(query).contains("amenity").contains("library");
        assertThat(query).contains("node[").contains("way[").contains("relation[");
        assertThat(query).doesNotContain("school");
        assertThat(query).doesNotContain("university");
        assertThat(query).doesNotContain("restaurant");
    }

    @Test
    @DisplayName("Query: RAILWAY_STATION queries railway=station/halt; excludes subways, airports, hotels")
    void testRailwayStationQueryGeneration() {
        String query = provider.buildOverpassQuery(S, W, N, E, List.of("RAILWAY_STATION"));
        assertThat(query).contains("railway").contains("station");
        assertThat(query).contains("halt");
        assertThat(query).contains("subway\"!=\"yes\"");
        assertThat(query).contains("station\"!=\"subway\"");
        assertThat(query).contains("node[").contains("way[").contains("relation[");
        assertThat(query).doesNotContain("aeroway");
        assertThat(query).doesNotContain("hotel");
        assertThat(query).doesNotContain("restaurant");
    }

    // =========================================================================
    // 2. ELEMENT PARSING ACROSS NODE, WAY, RELATION
    // =========================================================================

    @Test
    @DisplayName("Parse Node: School node with address and contact details")
    void testParseSchoolNode() throws Exception {
        String json = """
        {
            "type": "node",
            "id": 11001,
            "lat": 28.6400,
            "lon": 77.2300,
            "tags": {
                "name": "Delhi Public School, Mathura Road",
                "amenity": "school",
                "addr:street": "Mathura Road",
                "addr:city": "New Delhi",
                "addr:postcode": "110003",
                "phone": "+91 11 43399200",
                "website": "https://dpsmathuraroad.org",
                "wheelchair": "yes"
            }
        }
        """;

        OsmPlace place = provider.parseElement(mapper.readTree(json));
        assertThat(place).isNotNull();
        assertThat(place.externalId()).isEqualTo("osm:node:11001");
        assertThat(place.name()).isEqualTo("Delhi Public School, Mathura Road");
        assertThat(place.category()).isEqualTo("SCHOOL");
        assertThat(place.latitude()).isEqualTo(28.6400);
        assertThat(place.longitude()).isEqualTo(77.2300);
        assertThat(place.address()).contains("Mathura Road");
        assertThat(place.city()).isEqualTo("New Delhi");
        assertThat(place.postalCode()).isEqualTo("110003");
        assertThat(place.phone()).isEqualTo("+91 11 43399200");
        assertThat(place.website()).isEqualTo("https://dpsmathuraroad.org");
    }

    @Test
    @DisplayName("Parse Way: College way with center coordinates")
    void testParseCollegeWay() throws Exception {
        String json = """
        {
            "type": "way",
            "id": 12002,
            "center": {
                "lat": 28.6900,
                "lon": 77.2100
            },
            "tags": {
                "name": "St. Stephen's College",
                "amenity": "college",
                "addr:street": "University Enclave",
                "addr:city": "Delhi",
                "contact:phone": "+91 11 27667271",
                "wheelchair": "limited"
            }
        }
        """;

        OsmPlace place = provider.parseElement(mapper.readTree(json));
        assertThat(place).isNotNull();
        assertThat(place.externalId()).isEqualTo("osm:way:12002");
        assertThat(place.name()).isEqualTo("St. Stephen's College");
        assertThat(place.category()).isEqualTo("COLLEGE");
        assertThat(place.latitude()).isEqualTo(28.6900);
        assertThat(place.longitude()).isEqualTo(77.2100);
        assertThat(place.address()).contains("University Enclave");
        assertThat(place.phone()).isEqualTo("+91 11 27667271");
    }

    @Test
    @DisplayName("Parse Relation: University campus relation with center coordinates")
    void testParseUniversityRelation() throws Exception {
        String json = """
        {
            "type": "relation",
            "id": 13003,
            "center": {
                "lat": 28.5400,
                "lon": 77.1900
            },
            "tags": {
                "name": "Indian Institute of Technology Delhi",
                "amenity": "university",
                "addr:full": "Hauz Khas, New Delhi, Delhi 110016",
                "addr:city": "New Delhi",
                "addr:state": "Delhi",
                "addr:postcode": "110016",
                "website": "https://home.iitd.ac.in",
                "phone": "+91 11 26597135",
                "wheelchair": "yes"
            }
        }
        """;

        OsmPlace place = provider.parseElement(mapper.readTree(json));
        assertThat(place).isNotNull();
        assertThat(place.externalId()).isEqualTo("osm:relation:13003");
        assertThat(place.name()).isEqualTo("Indian Institute of Technology Delhi");
        assertThat(place.category()).isEqualTo("UNIVERSITY");
        assertThat(place.latitude()).isEqualTo(28.5400);
        assertThat(place.longitude()).isEqualTo(77.1900);
        assertThat(place.address()).isEqualTo("Hauz Khas, New Delhi, Delhi 110016");
        assertThat(place.city()).isEqualTo("New Delhi");
        assertThat(place.state()).isEqualTo("Delhi");
        assertThat(place.postalCode()).isEqualTo("110016");
        assertThat(place.website()).isEqualTo("https://home.iitd.ac.in");
        assertThat(place.phone()).isEqualTo("+91 11 26597135");
    }

    @Test
    @DisplayName("Parse Node: Public library with opening hours and contact")
    void testParseLibraryNode() throws Exception {
        String json = """
        {
            "type": "node",
            "id": 14004,
            "lat": 28.6500,
            "lon": 77.2250,
            "tags": {
                "name": "Delhi Public Library",
                "amenity": "library",
                "addr:street": "S.P. Mukherjee Marg",
                "addr:suburb": "Old Delhi",
                "addr:city": "Delhi",
                "wheelchair": "yes",
                "phone": "+91 11 23971082"
            }
        }
        """;

        OsmPlace place = provider.parseElement(mapper.readTree(json));
        assertThat(place).isNotNull();
        assertThat(place.externalId()).isEqualTo("osm:node:14004");
        assertThat(place.name()).isEqualTo("Delhi Public Library");
        assertThat(place.category()).isEqualTo("LIBRARY");
        assertThat(place.latitude()).isEqualTo(28.6500);
        assertThat(place.longitude()).isEqualTo(77.2250);
        assertThat(place.address()).contains("S.P. Mukherjee Marg");
        assertThat(place.address()).contains("Old Delhi");
        assertThat(place.phone()).isEqualTo("+91 11 23971082");
    }

    @Test
    @DisplayName("Parse Way: Major Railway Station with railway=station and station code ref")
    void testParseRailwayStationWay() throws Exception {
        String json = """
        {
            "type": "way",
            "id": 15005,
            "center": {
                "lat": 28.6430,
                "lon": 77.2190
            },
            "tags": {
                "name": "New Delhi Railway Station",
                "railway": "station",
                "ref": "NDLS",
                "operator": "Northern Railway",
                "addr:street": "Bhavbhuti Marg",
                "addr:suburb": "Paharganj",
                "addr:city": "New Delhi",
                "wheelchair": "yes",
                "elevator": "yes",
                "tactile_paving": "yes"
            }
        }
        """;

        OsmPlace place = provider.parseElement(mapper.readTree(json));
        assertThat(place).isNotNull();
        assertThat(place.externalId()).isEqualTo("osm:way:15005");
        assertThat(place.name()).isEqualTo("New Delhi Railway Station");
        assertThat(place.category()).isEqualTo("RAILWAY_STATION");
        assertThat(place.latitude()).isEqualTo(28.6430);
        assertThat(place.longitude()).isEqualTo(77.2190);
        assertThat(place.address()).contains("Bhavbhuti Marg");
        assertThat(place.address()).contains("Paharganj");
        assertThat(place.rawTags().get("ref")).isEqualTo("NDLS");
        assertThat(place.rawTags().get("operator")).isEqualTo("Northern Railway");
    }

    @Test
    @DisplayName("Parse Station: railway=halt mapped to RAILWAY_STATION")
    void testParseRailwayHalt() throws Exception {
        String json = """
        {
            "type": "node",
            "id": 15006,
            "lat": 28.6800,
            "lon": 77.2500,
            "tags": {
                "name": "Sewa Nagar Halt",
                "railway": "halt"
            }
        }
        """;

        OsmPlace place = provider.parseElement(mapper.readTree(json));
        assertThat(place).isNotNull();
        assertThat(place.category()).isEqualTo("RAILWAY_STATION");
        assertThat(place.name()).isEqualTo("Sewa Nagar Halt");
    }

    @Test
    @DisplayName("Parse Building Tag Fallback: building=school mapped to SCHOOL when amenity missing")
    void testBuildingSchoolFallback() throws Exception {
        String json = """
        {
            "type": "way",
            "id": 16001,
            "center": { "lat": 28.60, "lon": 77.20 },
            "tags": {
                "name": "St. Joseph's Academy Building",
                "building": "school"
            }
        }
        """;

        OsmPlace place = provider.parseElement(mapper.readTree(json));
        assertThat(place).isNotNull();
        assertThat(place.category()).isEqualTo("SCHOOL");
    }

    // =========================================================================
    // 3. CATEGORY ISOLATION & SEPARATION
    // =========================================================================

    @Test
    @DisplayName("Category isolation: School, College, University, Library, Railway Station queries are all distinct")
    void testBatch2QueriesAreDistinct() {
        String school = provider.buildOverpassQuery(S, W, N, E, List.of("SCHOOL"));
        String college = provider.buildOverpassQuery(S, W, N, E, List.of("COLLEGE"));
        String university = provider.buildOverpassQuery(S, W, N, E, List.of("UNIVERSITY"));
        String library = provider.buildOverpassQuery(S, W, N, E, List.of("LIBRARY"));
        String railway = provider.buildOverpassQuery(S, W, N, E, List.of("RAILWAY_STATION"));

        assertThat(school).isNotEqualTo(college);
        assertThat(school).isNotEqualTo(university);
        assertThat(college).isNotEqualTo(university);
        assertThat(library).isNotEqualTo(school);
        assertThat(railway).isNotEqualTo(school);
    }

    // =========================================================================
    // 4. COORDINATE VALIDATION & MISSING DATA
    // =========================================================================

    @Test
    @DisplayName("Coordinates: rejects NaN longitude")
    void testRejectNanLongitude() throws Exception {
        String json = """
        {
            "type": "node",
            "id": 17001,
            "lat": 28.6,
            "lon": "NaN",
            "tags": { "name": "Bad School", "amenity": "school" }
        }
        """;

        OsmPlace place = provider.parseElement(mapper.readTree(json));
        assertThat(place).isNull();
    }

    @Test
    @DisplayName("Coordinates: rejects latitude < -90")
    void testRejectUnderMinus90Latitude() throws Exception {
        String json = """
        {
            "type": "node",
            "id": 17002,
            "lat": -95.0,
            "lon": 77.2,
            "tags": { "name": "Under World School", "amenity": "school" }
        }
        """;

        OsmPlace place = provider.parseElement(mapper.readTree(json));
        assertThat(place).isNull();
    }

    @Test
    @DisplayName("Missing data: optional contact fields are null (never fabricated)")
    void testMissingContactFieldsAreNull() throws Exception {
        String json = """
        {
            "type": "node",
            "id": 17003,
            "lat": 28.61,
            "lon": 77.21,
            "tags": {
                "name": "Village School",
                "amenity": "school"
            }
        }
        """;

        OsmPlace place = provider.parseElement(mapper.readTree(json));
        assertThat(place).isNotNull();
        assertThat(place.phone()).isNull();
        assertThat(place.website()).isNull();
        assertThat(place.description()).isNull();
        assertThat(place.address()).isNull();
    }

    // =========================================================================
    // 5. DEDUPLICATION & MALFORMED RESPONSE
    // =========================================================================

    @Test
    @DisplayName("Deduplication: duplicate railway station relation and way are deduplicated")
    void testDeduplicateStationRelationAndWay() {
        String json = """
        {
            "elements": [
                {
                    "type": "relation",
                    "id": 18001,
                    "center": { "lat": 28.643, "lon": 77.219 },
                    "tags": { "name": "Central Railway Station", "railway": "station" }
                },
                {
                    "type": "way",
                    "id": 18002,
                    "center": { "lat": 28.643, "lon": 77.219 },
                    "tags": { "name": "Central Railway Station", "railway": "station" }
                }
            ]
        }
        """;

        List<OsmPlace> places = provider.parseOverpassResponse(json);
        // Deduplicated by name and spatial coordinates (~100m)
        assertThat(places).hasSize(1);
    }

    @Test
    @DisplayName("Malformed response: corrupted JSON returns empty list without unchecked exceptions")
    void testCorruptedResponseReturnsEmpty() {
        List<OsmPlace> places = provider.parseOverpassResponse("<html><head><title>504 Gateway Time-out</title></head></html>");
        assertThat(places).isEmpty();
    }
}
