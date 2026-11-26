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
 * Dedicated unit tests for OpenStreetMap Batch 3 categories:
 * <ol>
 *   <li>Metro Stations ({@code METRO_STATION})</li>
 *   <li>Bus Stations ({@code BUS_STATION})</li>
 *   <li>Airports ({@code AIRPORT})</li>
 * </ol>
 *
 * <p>All tests run in-memory with mocked JSON payloads — no network requests are made.
 */
class OpenStreetMapBatch3CategoryTest {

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
    // 1. QUERY GENERATION: BATCH 3 TRANSIT CATEGORIES
    // =========================================================================

    @Test
    @DisplayName("Query: METRO_STATION queries subway/metro stations; excludes subway entrances and heavy rail")
    void testMetroStationQueryGeneration() {
        String query = provider.buildOverpassQuery(S, W, N, E, List.of("METRO_STATION"));
        assertThat(query).contains("subway").contains("station");
        assertThat(query).contains("node[").contains("way[").contains("relation[");
        // Must distinguish from ordinary roadside bus stops, schools, hospitals
        assertThat(query).doesNotContain("bus_stop");
        assertThat(query).doesNotContain("hospital");
        assertThat(query).doesNotContain("school");
        assertThat(query).doesNotContain("restaurant");
        // Does not query subway entrances as standalone stations
        assertThat(query).doesNotContain("railway\"=\"subway_entrance\"");
    }

    @Test
    @DisplayName("Query: BUS_STATION queries amenity=bus_station; strictly excludes roadside bus_stop")
    void testBusStationQueryGeneration() {
        String query = provider.buildOverpassQuery(S, W, N, E, List.of("BUS_STATION"));
        assertThat(query).contains("amenity").contains("bus_station");
        assertThat(query).contains("node[").contains("way[").contains("relation[");
        // Must NOT query ordinary roadside bus stops
        assertThat(query).doesNotContain("bus_stop");
        assertThat(query).doesNotContain("railway=station");
        assertThat(query).doesNotContain("hospital");
        assertThat(query).doesNotContain("hotel");
    }

    @Test
    @DisplayName("Query: AIRPORT queries aeroway=terminal|aerodrome; excludes railway, hotels, restaurants")
    void testAirportQueryGeneration() {
        String query = provider.buildOverpassQuery(S, W, N, E, List.of("AIRPORT"));
        assertThat(query).contains("aeroway");
        assertThat(query).contains("terminal");
        assertThat(query).contains("aerodrome");
        assertThat(query).contains("node[").contains("way[").contains("relation[");
        assertThat(query).doesNotContain("railway");
        assertThat(query).doesNotContain("hotel");
        assertThat(query).doesNotContain("restaurant");
    }

    @Test
    @DisplayName("Category isolation: Transit queries (METRO, BUS, AIRPORT, RAILWAY) are mutually distinct")
    void testCategoryIsolation() {
        String metro = provider.buildOverpassQuery(S, W, N, E, List.of("METRO_STATION"));
        String bus = provider.buildOverpassQuery(S, W, N, E, List.of("BUS_STATION"));
        String airport = provider.buildOverpassQuery(S, W, N, E, List.of("AIRPORT"));
        String railway = provider.buildOverpassQuery(S, W, N, E, List.of("RAILWAY_STATION"));

        assertThat(metro).isNotEqualTo(bus);
        assertThat(metro).isNotEqualTo(airport);
        assertThat(metro).isNotEqualTo(railway);
        assertThat(bus).isNotEqualTo(airport);
        assertThat(bus).isNotEqualTo(railway);
        assertThat(airport).isNotEqualTo(railway);
    }

    // =========================================================================
    // 2. DATA PARSING: METRO STATIONS
    // =========================================================================

    @Test
    @DisplayName("Parse Node: Metro station with railway=station and station=subway")
    void testParseMetroStationNode_SubwayTag() throws Exception {
        String json = """
        {
            "type": "node",
            "id": 1010101,
            "lat": 28.6328,
            "lon": 77.2195,
            "tags": {
                "name": "Rajiv Chowk Metro Station",
                "railway": "station",
                "station": "subway",
                "network": "Delhi Metro",
                "operator": "DMRC",
                "wheelchair": "yes",
                "toilets:wheelchair": "yes",
                "elevator": "yes",
                "tactile_paving": "yes",
                "addr:street": "Connaught Place",
                "addr:city": "New Delhi"
            }
        }
        """;
        OsmPlace place = provider.parseElement(mapper.readTree(json));

        assertThat(place).isNotNull();
        assertThat(place.externalId()).isEqualTo("osm:node:1010101");
        assertThat(place.name()).isEqualTo("Rajiv Chowk Metro Station");
        assertThat(place.category()).isEqualTo("METRO_STATION");
        assertThat(place.latitude()).isEqualTo(28.6328);
        assertThat(place.longitude()).isEqualTo(77.2195);
        assertThat(place.city()).isEqualTo("New Delhi");
        assertThat(place.address()).contains("Connaught Place");

        assertThat(place.accessibilityAssertions()).hasSize(4);
        assertThat(place.accessibilityAssertions()).anySatisfy(a -> {
            assertThat(a.featureType()).isEqualTo(FeatureType.WHEELCHAIR_ACCESSIBLE_ENTRANCE);
            assertThat(a.status()).isEqualTo(FeatureStatus.AVAILABLE);
        });
        assertThat(place.accessibilityAssertions()).anySatisfy(a -> {
            assertThat(a.featureType()).isEqualTo(FeatureType.ELEVATOR_AVAILABILITY);
            assertThat(a.status()).isEqualTo(FeatureStatus.AVAILABLE);
        });
    }

    @Test
    @DisplayName("Parse Way: Metro station polygon with center coords and subway=yes")
    void testParseMetroStationWay_SubwayYes() throws Exception {
        String json = """
        {
            "type": "way",
            "id": 2020202,
            "center": { "lat": 28.5432, "lon": 77.2066 },
            "tags": {
                "name": "Hauz Khas Metro Station",
                "railway": "station",
                "subway": "yes",
                "wheelchair": "yes"
            }
        }
        """;
        OsmPlace place = provider.parseElement(mapper.readTree(json));

        assertThat(place).isNotNull();
        assertThat(place.externalId()).isEqualTo("osm:way:2020202");
        assertThat(place.name()).isEqualTo("Hauz Khas Metro Station");
        assertThat(place.category()).isEqualTo("METRO_STATION");
        assertThat(place.latitude()).isEqualTo(28.5432);
        assertThat(place.longitude()).isEqualTo(77.2066);
    }

    @Test
    @DisplayName("Parse Relation: Metro station with public_transport=station and subway=yes")
    void testParseMetroStationRelation_PublicTransport() throws Exception {
        String json = """
        {
            "type": "relation",
            "id": 3030303,
            "center": { "lat": 28.6675, "lon": 77.2285 },
            "tags": {
                "name": "Kashmere Gate Metro Interchange",
                "public_transport": "station",
                "subway": "yes",
                "wheelchair": "yes"
            }
        }
        """;
        OsmPlace place = provider.parseElement(mapper.readTree(json));

        assertThat(place).isNotNull();
        assertThat(place.category()).isEqualTo("METRO_STATION");
        assertThat(place.name()).isEqualTo("Kashmere Gate Metro Interchange");
    }

    @Test
    @DisplayName("Distinction: Subway entrance (railway=subway_entrance) is NOT classified as METRO_STATION")
    void testSubwayEntranceIsNotMetroStation() throws Exception {
        String json = """
        {
            "type": "node",
            "id": 4040404,
            "lat": 28.6320,
            "lon": 77.2190,
            "tags": {
                "name": "Gate 2 (Rajiv Chowk)",
                "railway": "subway_entrance"
            }
        }
        """;
        OsmPlace place = provider.parseElement(mapper.readTree(json));
        assertThat(place).isNull();
    }

    // =========================================================================
    // 3. DATA PARSING: BUS STATIONS
    // =========================================================================

    @Test
    @DisplayName("Parse Node: Bus station with amenity=bus_station, address, phone and wheelchair")
    void testParseBusStationNode_Amenity() throws Exception {
        String json = """
        {
            "type": "node",
            "id": 5050505,
            "lat": 28.5896,
            "lon": 77.2577,
            "tags": {
                "name": "Sarai Kale Khan ISBT",
                "amenity": "bus_station",
                "operator": "DTC",
                "phone": "+91-11-24358325",
                "website": "https://dtc.delhi.gov.in",
                "wheelchair": "yes",
                "ramp": "yes",
                "addr:street": "Ring Road",
                "addr:city": "New Delhi"
            }
        }
        """;
        OsmPlace place = provider.parseElement(mapper.readTree(json));

        assertThat(place).isNotNull();
        assertThat(place.externalId()).isEqualTo("osm:node:5050505");
        assertThat(place.name()).isEqualTo("Sarai Kale Khan ISBT");
        assertThat(place.category()).isEqualTo("BUS_STATION");
        assertThat(place.phone()).isEqualTo("+91-11-24358325");
        assertThat(place.website()).isEqualTo("https://dtc.delhi.gov.in");
        assertThat(place.address()).contains("Ring Road");
        assertThat(place.city()).isEqualTo("New Delhi");
        assertThat(place.accessibilityAssertions()).hasSize(2);
    }

    @Test
    @DisplayName("Parse Way: Major Bus Terminal with public_transport=station and bus=yes")
    void testParseBusStationWay_PublicTransportBus() throws Exception {
        String json = """
        {
            "type": "way",
            "id": 6060606,
            "center": { "lat": 28.6502, "lon": 77.3150 },
            "tags": {
                "name": "Anand Vihar ISBT Terminal",
                "public_transport": "station",
                "bus": "yes",
                "wheelchair": "yes"
            }
        }
        """;
        OsmPlace place = provider.parseElement(mapper.readTree(json));

        assertThat(place).isNotNull();
        assertThat(place.category()).isEqualTo("BUS_STATION");
        assertThat(place.name()).isEqualTo("Anand Vihar ISBT Terminal");
        assertThat(place.latitude()).isEqualTo(28.6502);
        assertThat(place.longitude()).isEqualTo(77.3150);
    }

    @Test
    @DisplayName("Distinction: Roadside bus stop (highway=bus_stop) is NOT classified as BUS_STATION")
    void testRoadsideBusStopIsNotBusStation() throws Exception {
        String json = """
        {
            "type": "node",
            "id": 7070707,
            "lat": 28.6100,
            "lon": 77.2300,
            "tags": {
                "name": "Pragati Maidan Bus Stop",
                "highway": "bus_stop"
            }
        }
        """;
        OsmPlace place = provider.parseElement(mapper.readTree(json));
        assertThat(place).isNull();
    }

    // =========================================================================
    // 4. DATA PARSING: AIRPORTS
    // =========================================================================

    @Test
    @DisplayName("Parse Relation: Major International Airport with aeroway=aerodrome, IATA code and phone")
    void testParseAirportRelation_Aerodrome() throws Exception {
        String json = """
        {
            "type": "relation",
            "id": 8080808,
            "center": { "lat": 28.5562, "lon": 77.1000 },
            "tags": {
                "name": "Indira Gandhi International Airport",
                "aeroway": "aerodrome",
                "iata": "DEL",
                "icao": "VIDP",
                "operator": "DIAL",
                "phone": "+91-124-4797300",
                "website": "https://www.newdelhiairport.in",
                "wheelchair": "yes",
                "toilets:wheelchair": "yes",
                "elevator": "yes",
                "ramp": "yes",
                "tactile_paving": "yes",
                "addr:city": "New Delhi"
            }
        }
        """;
        OsmPlace place = provider.parseElement(mapper.readTree(json));

        assertThat(place).isNotNull();
        assertThat(place.externalId()).isEqualTo("osm:relation:8080808");
        assertThat(place.name()).isEqualTo("Indira Gandhi International Airport");
        assertThat(place.category()).isEqualTo("AIRPORT");
        assertThat(place.latitude()).isEqualTo(28.5562);
        assertThat(place.longitude()).isEqualTo(77.1000);
        assertThat(place.phone()).isEqualTo("+91-124-4797300");
        assertThat(place.website()).isEqualTo("https://www.newdelhiairport.in");
        assertThat(place.city()).isEqualTo("New Delhi");
        assertThat(place.accessibilityAssertions()).hasSize(5);
    }

    @Test
    @DisplayName("Parse Way: Airport Passenger Terminal with aeroway=terminal")
    void testParseAirportWay_Terminal() throws Exception {
        String json = """
        {
            "type": "way",
            "id": 9090909,
            "center": { "lat": 28.5540, "lon": 77.0870 },
            "tags": {
                "name": "Terminal 3 (DEL)",
                "aeroway": "terminal",
                "wheelchair": "yes"
            }
        }
        """;
        OsmPlace place = provider.parseElement(mapper.readTree(json));

        assertThat(place).isNotNull();
        assertThat(place.category()).isEqualTo("AIRPORT");
        assertThat(place.name()).isEqualTo("Terminal 3 (DEL)");
    }

    @Test
    @DisplayName("Distinction: Unrelated air facilities (helipad, runway, taxiway) are NOT classified as AIRPORT")
    void testUnrelatedAirFacilitiesAreNotAirport() throws Exception {
        String helipadJson = """
        {
            "type": "node",
            "id": 9191919,
            "lat": 28.5500,
            "lon": 77.0900,
            "tags": {
                "name": "AIIMS Emergency Helipad",
                "aeroway": "helipad"
            }
        }
        """;
        assertThat(provider.parseElement(mapper.readTree(helipadJson))).isNull();

        String runwayJson = """
        {
            "type": "way",
            "id": 9292929,
            "center": { "lat": 28.5510, "lon": 77.0910 },
            "tags": {
                "name": "Runway 11/29",
                "aeroway": "runway"
            }
        }
        """;
        assertThat(provider.parseElement(mapper.readTree(runwayJson))).isNull();
    }

    // =========================================================================
    // 5. BUILDING TAG FALLBACKS
    // =========================================================================

    @Test
    @DisplayName("Building tag fallbacks: building=subway_station, building=bus_station, building=airport")
    void testBuildingTagFallbacks() throws Exception {
        var tagsSubway = mapper.readTree("{\"building\":\"subway_station\",\"name\":\"Underground Station\"}");
        assertThat(provider.resolveCategory(tagsSubway)).isEqualTo("METRO_STATION");

        var tagsMetro = mapper.readTree("{\"building\":\"metro_station\",\"name\":\"Elevated Station\"}");
        assertThat(provider.resolveCategory(tagsMetro)).isEqualTo("METRO_STATION");

        var tagsBus = mapper.readTree("{\"building\":\"bus_station\",\"name\":\"City Bus Depot\"}");
        assertThat(provider.resolveCategory(tagsBus)).isEqualTo("BUS_STATION");

        var tagsAirport = mapper.readTree("{\"building\":\"airport\",\"name\":\"Regional Airport Terminal\"}");
        assertThat(provider.resolveCategory(tagsAirport)).isEqualTo("AIRPORT");
    }

    // =========================================================================
    // 6. COORDINATE VALIDATION & ROBUSTNESS
    // =========================================================================

    @Test
    @DisplayName("Coordinate validation: rejects NaN, Infinite, out-of-range, and Null Island (0,0)")
    void testCoordinateValidation() throws Exception {
        String nanJson = "{\"type\":\"node\",\"id\":1,\"lat\":28.5,\"lon\":\"NaN\",\"tags\":{\"name\":\"Test\",\"aeroway\":\"terminal\"}}";
        assertThat(provider.parseElement(mapper.readTree(nanJson))).isNull();

        String nullIslandJson = "{\"type\":\"node\",\"id\":2,\"lat\":0.0,\"lon\":0.0,\"tags\":{\"name\":\"Test\",\"amenity\":\"bus_station\"}}";
        assertThat(provider.parseElement(mapper.readTree(nullIslandJson))).isNull();

        String outOfBoundsJson = "{\"type\":\"node\",\"id\":3,\"lat\":95.0,\"lon\":77.2,\"tags\":{\"name\":\"Test\",\"railway\":\"station\",\"subway\":\"yes\"}}";
        assertThat(provider.parseElement(mapper.readTree(outOfBoundsJson))).isNull();

        String outOfBoundsLngJson = "{\"type\":\"node\",\"id\":4,\"lat\":28.5,\"lon\":195.0,\"tags\":{\"name\":\"Test\",\"railway\":\"station\",\"subway\":\"yes\"}}";
        assertThat(provider.parseElement(mapper.readTree(outOfBoundsLngJson))).isNull();
    }

    @Test
    @DisplayName("Missing optional fields: address, phone, website remain null when omitted")
    void testMissingOptionalFieldsRemainNull() throws Exception {
        String json = """
        {
            "type": "node",
            "id": 9999999,
            "lat": 28.5000,
            "lon": 77.2000,
            "tags": {
                "name": "Minimalist Bus Station",
                "amenity": "bus_station"
            }
        }
        """;
        OsmPlace place = provider.parseElement(mapper.readTree(json));

        assertThat(place).isNotNull();
        assertThat(place.address()).isNull();
        assertThat(place.phone()).isNull();
        assertThat(place.website()).isNull();
        assertThat(place.city()).isNull();
        assertThat(place.description()).isNull();
    }

    @Test
    @DisplayName("Deduplication: duplicate metro station way and relation are deduplicated")
    void testDeduplication() {
        String json = """
        {
            "elements": [
                {
                    "type": "way",
                    "id": 1111111,
                    "center": { "lat": 28.6139, "lon": 77.2090 },
                    "tags": { "name": "Central Metro Station", "railway": "station", "subway": "yes" }
                },
                {
                    "type": "relation",
                    "id": 2222222,
                    "center": { "lat": 28.6139, "lon": 77.2090 },
                    "tags": { "name": "Central Metro Station", "railway": "station", "subway": "yes" }
                }
            ]
        }
        """;
        List<OsmPlace> places = provider.parseOverpassResponse(json);
        assertThat(places).hasSize(1);
    }

    @Test
    @DisplayName("Malformed / empty responses: handled gracefully without throwing exceptions")
    void testMalformedResponses() {
        assertThat(provider.parseOverpassResponse(null)).isEmpty();
        assertThat(provider.parseOverpassResponse("")).isEmpty();
        assertThat(provider.parseOverpassResponse("{ \"not_elements\": [] }")).isEmpty();
        assertThat(provider.parseOverpassResponse("<html><body>504 Gateway Timeout</body></html>")).isEmpty();
    }
}
