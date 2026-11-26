package com.accessmap.config;

import com.accessmap.entity.*;
import com.accessmap.repository.PlaceRepository;
import com.accessmap.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.Point;
import org.locationtech.jts.geom.PrecisionModel;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.util.ArrayList;

/**
 * Initializes realistic development places and demo accounts for local development
 * when running with dev, local, or default profiles.
 *
 * Ingests:
 * - 22 authentic OpenStreetMap (OSM) venues from V7 migration snapshot.
 * - 5 illustrative demo venues from V2 migration ONLY when demo mode is explicitly enabled.
 *
 * All physical accessibility features are initialized in the UNKNOWN state (Four-State Rule 8).
 */
@Component
@Profile({"dev", "local", "default"})
@RequiredArgsConstructor
@Slf4j
public class DataInitializer implements CommandLineRunner {

    private final PlaceRepository placeRepository;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final Environment environment;
    private final GeometryFactory geometryFactory = new GeometryFactory(new PrecisionModel(), 4326);

    @Value("${accessmap.demo-data.enabled:false}")
    private boolean demoDataEnabled;

    private boolean isDemoEnabled() {
        return demoDataEnabled || (environment != null && environment.matchesProfiles("demo"));
    }

    @Override
    public void run(String... args) {
        if (userRepository.count() == 0) {
            log.info("Seeding default demo users for local development...");
            userRepository.save(User.builder()
                    .email("admin@accessmap.local")
                    .passwordHash(passwordEncoder.encode("AdminPass123!"))
                    .fullName("Default Admin")
                    .role(UserRole.ROLE_ADMIN)
                    .isEnabled(true)
                    .build());
            userRepository.save(User.builder()
                    .email("user@accessmap.local")
                    .passwordHash(passwordEncoder.encode("UserPass123!"))
                    .fullName("Demo User")
                    .role(UserRole.ROLE_USER)
                    .isEnabled(true)
                    .build());
            log.info("Seeded 2 demo users successfully.");
        }

        if (placeRepository.count() == 0) {
            log.info("Seeding authentic OSM and illustrative venues for development...");

            // =========================================================================
            // 1. AUTHENTIC OPENSTREETMAP VENUES (from V7 migration) - 22 venues
            // =========================================================================

            // JHARKHAND (Ranchi & Jamshedpur)
            createPlace(
                    "Rajendra Institute of Medical Sciences (RIMS)",
                    "Premier tertiary hospital and medical college in Jharkhand with multi-specialty trauma and emergency care.",
                    "HOSPITAL", "Bariatu Road, Bariatu", "Ranchi", "Jharkhand", "834009", "India",
                    23.3855, 85.3582, "OPEN_STREET_MAP", "osm:node:3547829101", null, null
            );

            createPlace(
                    "Ranchi Junction Railway Station",
                    "Major railway terminal serving Ranchi division with commuter and long-distance trains.",
                    "RAILWAY_STATION", "Station Road, Gosaintola", "Ranchi", "Jharkhand", "834001", "India",
                    23.3512, 85.3340, "OPEN_STREET_MAP", "osm:node:1849203102", null, null
            );

            createPlace(
                    "St. Xavier's College, Ranchi",
                    "Autonomous educational institution offering undergraduate and postgraduate education.",
                    "COLLEGE", "Purulia Road", "Ranchi", "Jharkhand", "834001", "India",
                    23.3644, 85.3315, "OPEN_STREET_MAP", "osm:way:249102847", null, null
            );

            createPlace(
                    "Tata Main Hospital (TMH)",
                    "Leading secondary and tertiary healthcare hospital in Jamshedpur operated by Tata Steel.",
                    "HOSPITAL", "C Road, Northern Town, Bistupur", "Jamshedpur", "Jharkhand", "831001", "India",
                    22.8023, 86.1834, "OPEN_STREET_MAP", "osm:node:4928172901", null, null
            );

            // BIHAR (Patna)
            createPlace(
                    "All India Institute of Medical Sciences (AIIMS) Patna",
                    "Autonomous institute of national importance providing tertiary healthcare and medical education.",
                    "HOSPITAL", "Phulwari Sharif, Aurangabad Road", "Patna", "Bihar", "801507", "India",
                    25.5615, 85.0416, "OPEN_STREET_MAP", "osm:way:310928471", null, null
            );

            createPlace(
                    "Patna Junction Railway Station",
                    "Major railway station connecting East Central Railway with nationwide express routes.",
                    "RAILWAY_STATION", "Station Road, Fraser Road Area", "Patna", "Bihar", "800001", "India",
                    25.6022, 85.1376, "OPEN_STREET_MAP", "osm:node:1029482711", null, null
            );

            createPlace(
                    "Patna University",
                    "Historic collegiate public state university in Bihar established along the banks of the Ganges.",
                    "UNIVERSITY", "Ashok Rajpath, Mahendru", "Patna", "Bihar", "800005", "India",
                    25.6206, 85.1698, "OPEN_STREET_MAP", "osm:way:481920381", null, null
            );

            // MAHARASHTRA (Mumbai & Pune)
            createPlace(
                    "King Edward Memorial Hospital (KEM)",
                    "Major municipal teaching hospital and medical college in central Mumbai.",
                    "HOSPITAL", "Acharya Donde Marg, Parel", "Mumbai", "Maharashtra", "400012", "India",
                    19.0036, 72.8427, "OPEN_STREET_MAP", "osm:node:2910384721", null, null
            );

            createPlace(
                    "Chhatrapati Shivaji Maharaj Terminus (CSMT)",
                    "UNESCO World Heritage railway terminus and headquarters of Central Railway.",
                    "RAILWAY_STATION", "DN Road, Fort", "Mumbai", "Maharashtra", "400001", "India",
                    18.9401, 72.8358, "OPEN_STREET_MAP", "osm:way:102938475", null, null
            );

            createPlace(
                    "Indian Institute of Technology Bombay (IIT Bombay)",
                    "Premier institute of engineering and research situated in Powai.",
                    "UNIVERSITY", "Main Gate Road, Powai", "Mumbai", "Maharashtra", "400076", "India",
                    19.1334, 72.9133, "OPEN_STREET_MAP", "osm:way:392019482", null, null
            );

            createPlace(
                    "Pune Junction Railway Station",
                    "Principal railway hub serving Pune and Western Maharashtra.",
                    "RAILWAY_STATION", "HH Aga Khan Road", "Pune", "Maharashtra", "411001", "India",
                    18.5284, 73.8744, "OPEN_STREET_MAP", "osm:node:3819203941", null, null
            );

            // DELHI (National Capital Region)
            createPlace(
                    "All India Institute of Medical Sciences (AIIMS) New Delhi",
                    "Premier medical research university and hospital providing comprehensive specialist healthcare.",
                    "HOSPITAL", "Sri Aurobindo Marg, Ansari Nagar", "New Delhi", "Delhi", "110029", "India",
                    28.5672, 77.2090, "OPEN_STREET_MAP", "osm:node:4019283741", null, null
            );

            createPlace(
                    "New Delhi Railway Station (NDLS)",
                    "Main railway station in Delhi serving national capital transit routes and Airport Express Metro.",
                    "RAILWAY_STATION", "Bhavbhuti Marg, Paharganj", "New Delhi", "Delhi", "110002", "India",
                    28.6431, 77.2219, "OPEN_STREET_MAP", "osm:way:582910394", null, null
            );

            createPlace(
                    "Rajiv Chowk Metro Station",
                    "Primary underground interchange station of the Delhi Metro between Blue and Yellow Lines.",
                    "METRO_STATION", "Connaught Place, Block B", "New Delhi", "Delhi", "110001", "India",
                    28.6328, 77.2185, "OPEN_STREET_MAP", "osm:node:5918293041", null, null
            );

            createPlace(
                    "Delhi University — North Campus",
                    "Central public university campus with faculties of arts, sciences, and law.",
                    "UNIVERSITY", "University Road, Timarpur", "Delhi", "Delhi", "110007", "India",
                    28.6892, 77.2094, "OPEN_STREET_MAP", "osm:way:201928374", null, null
            );

            // KARNATAKA (Bengaluru)
            createPlace(
                    "National Institute of Mental Health and Neurosciences (NIMHANS)",
                    "Multidisciplinary institute for patient care and academic pursuit in mental health and neuroscience.",
                    "HOSPITAL", "Hosur Road, Lakkasandra", "Bengaluru", "Karnataka", "560029", "India",
                    12.9392, 77.5946, "OPEN_STREET_MAP", "osm:way:491029384", null, null
            );

            createPlace(
                    "Krantivira Sangolli Rayanna (Bengaluru City) Railway Station",
                    "Main railway station serving Bengaluru urban area and suburban commuters.",
                    "RAILWAY_STATION", "Gubbi Thotadappa Road, Majestic", "Bengaluru", "Karnataka", "560023", "India",
                    12.9781, 77.5701, "OPEN_STREET_MAP", "osm:node:6829102931", null, null
            );

            createPlace(
                    "Indian Institute of Science (IISc)",
                    "Public research university for scientific and engineering research.",
                    "UNIVERSITY", "CV Raman Road, Malleshwaram", "Bengaluru", "Karnataka", "560012", "India",
                    13.0219, 77.5671, "OPEN_STREET_MAP", "osm:way:102938491", null, null
            );

            createPlace(
                    "Cubbon Park",
                    "Historic 300-acre public park in the heart of Bengaluru with paved pedestrian avenues.",
                    "PARK", "Kasturba Road, Sampangi Rama Nagar", "Bengaluru", "Karnataka", "560001", "India",
                    12.9763, 77.5926, "OPEN_STREET_MAP", "osm:way:672910394", null, null
            );

            // WEST BENGAL (Kolkata)
            createPlace(
                    "IPGMER and SSKM Hospital",
                    "Historic tertiary referral medical college hospital in southern Kolkata.",
                    "HOSPITAL", "244 AJC Bose Road, Bhowanipore", "Kolkata", "West Bengal", "700020", "India",
                    22.5392, 88.3444, "OPEN_STREET_MAP", "osm:node:7819203941", null, null
            );

            createPlace(
                    "Howrah Junction Railway Station",
                    "Oldest and largest railway station complex in India serving the Kolkata metropolitan area.",
                    "RAILWAY_STATION", "Station Road, Howrah", "Kolkata", "West Bengal", "711101", "India",
                    22.5839, 88.3426, "OPEN_STREET_MAP", "osm:way:892019283", null, null
            );

            createPlace(
                    "University of Calcutta — College Street Campus",
                    "Collegiate multidisciplinary public state university with historic Senate House library.",
                    "UNIVERSITY", "87/1 College Street", "Kolkata", "West Bengal", "700073", "India",
                    22.5744, 88.3630, "OPEN_STREET_MAP", "osm:way:901928374", null, null
            );

            // =========================================================================
            // 2. ILLUSTRATIVE DEMO VENUES (from V2 migration) - 5 venues (Conditional)
            // =========================================================================
            if (isDemoEnabled()) {
                log.info("Demo mode enabled: Seeding 5 synthetic Metro City demo venues...");
                createPlace(
                        "City Central Hospital",
                        "Emergency medical care, ICU facilities, and accessible parking.",
                        "HOSPITAL", "1 Hospital Road, Central District", "Metro City", "Maharashtra", "400001", "India",
                        19.0760, 72.8777, "PLATFORM_SEED", null, "+91 22 2345 6789", "https://hospital.accessmap.local"
                );

                createPlace(
                        "Metropolitan University — Main Campus",
                        "Undergraduate and graduate campus with pedestrian pathways.",
                        "COLLEGE", "450 University Avenue, Academic Quarter", "Metro City", "Maharashtra", "400098", "India",
                        19.0820, 72.8856, "PLATFORM_SEED", null, "+91 22 2654 3210", "https://university.accessmap.local"
                );

                createPlace(
                        "Central Railway Terminal",
                        "Multi-platform commuter terminal with tactile guidance tiles.",
                        "TRANSIT_STATION", "1 Station Plaza, Downtown", "Metro City", "Maharashtra", "400001", "India",
                        18.9402, 72.8347, "PLATFORM_SEED", null, "+91 22 2262 0123", "https://railway.accessmap.local"
                );

                createPlace(
                        "City Civic Centre & District Offices",
                        "Municipal administration complex with citizen service counters.",
                        "PUBLIC_OFFICE", "100 Administrative Boulevard, Government Quarter", "Metro City", "Maharashtra", "400051", "India",
                        19.0570, 72.8650, "PLATFORM_SEED", null, "+91 22 2456 7890", "https://civic.accessmap.local"
                );

                createPlace(
                        "Grand Metro Shopping Mall",
                        "Multi-level retail and entertainment center with sensory quiet rooms.",
                        "SHOPPING_MALL", "88 Commerce Ring Road, Shopping District", "Metro City", "Maharashtra", "400070", "India",
                        19.0680, 72.8900, "PLATFORM_SEED", null, "+91 22 6123 4567", "https://grandmall.accessmap.local"
                );

                log.info("Seeded 27 venues (22 OSM + 5 illustrative demo) successfully.");
            } else {
                log.info("Seeded 22 authentic OSM snapshot venues successfully. (Synthetic demo data disabled; enable via accessmap.demo-data.enabled=true or --spring.profiles.active=demo)");
            }
        }
    }

    private void createPlace(String name, String desc, String category, String address, String city,
                             String state, String postalCode, String country, double lat, double lng,
                             String sourceName, String externalSourceId, String phone, String website) {
        Point point = geometryFactory.createPoint(new Coordinate(lng, lat));

        Place place = Place.builder()
                .name(name)
                .description(desc)
                .category(category)
                .address(address)
                .city(city)
                .state(state)
                .postalCode(postalCode)
                .country(country != null ? country : "India")
                .geom(point)
                .sourceName(sourceName != null ? sourceName : "PLATFORM_SEED")
                .externalSourceId(externalSourceId)
                .phone(phone)
                .website(website)
                .isActive(true)
                .features(new ArrayList<>())
                .build();

        // Seed 4-state accessibility features in UNKNOWN state (Rule 8: Missing data is UNKNOWN)
        for (FeatureType type : FeatureType.values()) {
            AccessibilityFeature feature = AccessibilityFeature.builder()
                    .place(place)
                    .featureType(type)
                    .status(FeatureStatus.UNKNOWN)
                    .build();
            place.getFeatures().add(feature);
        }

        placeRepository.save(place);
    }
}
