package com.accessmap.dto.ai;

import java.util.List;
import java.util.UUID;

/**
 * Validated structured search parameters parsed from natural language queries.
 * Stage 1D adds support for interpreted clues and similar place search targets.
 */
public record AiSearchFiltersDto(
    String category,
    String city,
    String state,
    List<String> requiredFeatures,
    String extractedKeyword,
    List<String> interpretedClues,
    UUID similarToPlaceId,
    String similarToPlaceName
) {
    /** Backward-compatible 5-argument constructor. */
    public AiSearchFiltersDto(String category, String city, String state, List<String> requiredFeatures, String extractedKeyword) {
        this(category, city, state, requiredFeatures, extractedKeyword, List.of(), null, null);
    }
}

