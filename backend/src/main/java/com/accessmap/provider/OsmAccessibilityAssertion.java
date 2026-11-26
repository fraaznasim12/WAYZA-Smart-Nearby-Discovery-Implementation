package com.accessmap.provider;

import com.accessmap.entity.FeatureStatus;
import com.accessmap.entity.FeatureType;

/**
 * Encapsulates an unverified accessibility claim parsed directly from upstream tags (e.g., OpenStreetMap).
 *
 * <p>Preserves original source assertion without elevating it to an official AccessMap verified audit.
 */
public record OsmAccessibilityAssertion(
        FeatureType featureType,
        FeatureStatus status,
        String notes
) {}
