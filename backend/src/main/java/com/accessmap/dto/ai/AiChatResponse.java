package com.accessmap.dto.ai;

import com.accessmap.dto.PlaceDto;
import java.util.List;
import java.util.UUID;

/**
 * Structured, verifiable output from the AI Accessibility Assistant.
 *
 * <p>Stage 1B.2 adds {@code recommendations} — a richer evidence-annotated list that
 * explains WHY each place was recommended and what the evidence quality is.
 * {@code matchedPlaces} is preserved for backward-compatibility with the map rendering layer.
 *
 * <p>Reliability ratings:
 * <ul>
 *   <li>{@code HIGH_EVIDENCE} — Verified feature data supports the recommendation.</li>
 *   <li>{@code COMMUNITY_REPORTED} — Only community reports available; no field audit.</li>
 *   <li>{@code INSUFFICIENT_DATA} — No matching DB records found.</li>
 *   <li>{@code STALE_DATA} — Existing audit is older than 180 days.</li>
 *   <li>{@code GENERAL_ASSISTANCE} — Non-discovery conversational reply.</li>
 * </ul>
 */
public record AiChatResponse(
    String reply,
    UUID placeId,
    String placeName,
    AiSearchFiltersDto structuredFilters,
    // Stage 1B.2: Evidence-annotated ranked recommendations (primary)
    List<AiPlaceRecommendation> recommendations,
    // Retained for backward compatibility with map marker rendering
    List<PlaceDto> matchedPlaces,
    List<AiEvidenceSourceDto> sources,
    String reliabilityRating,
    List<String> suggestedQuestions,
    String modelUsed,
    String providerUsed,
    // Stage 1C: Target language mode detected or explicitly applied (e.g. "hi", "bn", "ta", "en", "hinglish")
    String detectedLanguage
) {
    /** 11-argument constructor defaulting detectedLanguage to "en". */
    public AiChatResponse(String reply, UUID placeId, String placeName, AiSearchFiltersDto structuredFilters,
                          List<AiPlaceRecommendation> recommendations, List<PlaceDto> matchedPlaces,
                          List<AiEvidenceSourceDto> sources, String reliabilityRating,
                          List<String> suggestedQuestions, String modelUsed, String providerUsed) {
        this(reply, placeId, placeName, structuredFilters, recommendations, matchedPlaces,
             sources, reliabilityRating, suggestedQuestions, modelUsed, providerUsed, "en");
    }

    /** Backward-compatible constructor — no recommendations field. */
    public AiChatResponse(String reply, UUID placeId, String placeName, AiSearchFiltersDto structuredFilters,
                          List<PlaceDto> matchedPlaces, List<String> suggestedQuestions,
                          String modelUsed, String providerUsed) {
        this(reply, placeId, placeName, structuredFilters, List.of(), matchedPlaces,
             List.of(), "GENERAL_ASSISTANCE", suggestedQuestions, modelUsed, providerUsed, "en");
    }

    /** Full constructor without recommendations (for non-discovery responses). */
    public AiChatResponse(String reply, UUID placeId, String placeName, AiSearchFiltersDto structuredFilters,
                          List<PlaceDto> matchedPlaces, List<AiEvidenceSourceDto> sources,
                          String reliabilityRating, List<String> suggestedQuestions,
                          String modelUsed, String providerUsed) {
        this(reply, placeId, placeName, structuredFilters, List.of(), matchedPlaces,
             sources, reliabilityRating, suggestedQuestions, modelUsed, providerUsed, "en");
    }

    /** Stage 1C: Non-discovery constructor with explicit detectedLanguage (no recommendations field). */
    public AiChatResponse(String reply, UUID placeId, String placeName, AiSearchFiltersDto structuredFilters,
                          List<PlaceDto> matchedPlaces, List<AiEvidenceSourceDto> sources,
                          String reliabilityRating, List<String> suggestedQuestions,
                          String modelUsed, String providerUsed, String detectedLanguage) {
        this(reply, placeId, placeName, structuredFilters, List.of(), matchedPlaces,
             sources, reliabilityRating, suggestedQuestions, modelUsed, providerUsed, detectedLanguage);
    }
}
