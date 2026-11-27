package com.accessmap.dto.ai;

import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

/**
 * Incoming request for the AI Accessibility Assistant.
 * Stage 1C supports optional preferredLanguage for explicit multilingual mode selection.
 * Stage 1D supports optional similarToPlaceId for similar place recommendations.
 */
public record AiChatRequest(
    String message,
    List<AiChatMessage> history,
    UUID placeId,
    Double latitude,
    Double longitude,
    String preferredLanguage,
    UUID similarToPlaceId
) {
    /** Backward-compatible 5-argument constructor. */
    public AiChatRequest(String message, List<AiChatMessage> history, UUID placeId, Double latitude, Double longitude) {
        this(message, history, placeId, latitude, longitude, null, null);
    }

    /** Backward-compatible 6-argument constructor. */
    public AiChatRequest(String message, List<AiChatMessage> history, UUID placeId, Double latitude, Double longitude, String preferredLanguage) {
        this(message, history, placeId, latitude, longitude, preferredLanguage, null);
    }
}

