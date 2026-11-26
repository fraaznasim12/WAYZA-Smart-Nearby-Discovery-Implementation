package com.accessmap.provider;

import java.util.List;
import java.util.Map;

/**
 * Lightweight data-transfer object representing a place returned by an external
 * geospatial data provider such as the OpenStreetMap Overpass API.
 *
 * <p>All string fields may be {@code null} when the upstream source does not
 * supply them. Callers must handle {@code null} gracefully.
 */
public record OsmPlace(
        /** Provider-specific unique identifier, e.g. {@code "osm:node:3547829101"}. */
        String externalId,

        /** Human-readable name from the upstream source. */
        String name,

        /** AccessMap category code derived from OSM tags (e.g. {@code "HOSPITAL"}). */
        String category,

        /** WGS84 latitude. */
        double latitude,

        /** WGS84 longitude. */
        double longitude,

        /** Full street address if available, otherwise partial or {@code null}. */
        String address,

        /** City / locality name if available. */
        String city,

        /** State / administrative region if available. */
        String state,

        /** Postal / PIN code if available. */
        String postalCode,

        /** Country name; defaults to "India" when absent. */
        String country,

        /** Phone number if available. */
        String phone,

        /** Website URL if available. */
        String website,

        /** Short description derived from OSM tags if available. */
        String description,

        /** Raw upstream tags from the data provider. */
        Map<String, String> rawTags,

        /** Unverified source assertions regarding accessibility. */
        List<OsmAccessibilityAssertion> accessibilityAssertions
) {
    /**
     * Compact constructor providing null-safety for collections.
     */
    public OsmPlace {
        rawTags = (rawTags == null) ? Map.of() : Map.copyOf(rawTags);
        accessibilityAssertions = (accessibilityAssertions == null) ? List.of() : List.copyOf(accessibilityAssertions);
    }

    /** Backward compatibility constructor for 13-argument invocations. */
    public OsmPlace(
            String externalId, String name, String category, double latitude, double longitude,
            String address, String city, String state, String postalCode, String country,
            String phone, String website, String description
    ) {
        this(externalId, name, category, latitude, longitude, address, city, state, postalCode, country,
                phone, website, description, Map.of(), List.of());
    }

    /** Backward compatibility constructor for 14-argument invocations. */
    public OsmPlace(
            String externalId, String name, String category, double latitude, double longitude,
            String address, String city, String state, String postalCode, String country,
            String phone, String website, String description, Map<String, String> rawTags
    ) {
        this(externalId, name, category, latitude, longitude, address, city, state, postalCode, country,
                phone, website, description, rawTags, List.of());
    }

    /** JavaBean style getter for accessibility assertions. */
    public List<OsmAccessibilityAssertion> getAccessibilityAssertions() {
        return accessibilityAssertions();
    }

    /** JavaBean style getter for raw tags. */
    public Map<String, String> getRawTags() {
        return rawTags();
    }
}
