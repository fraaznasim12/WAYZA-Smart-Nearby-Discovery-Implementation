package com.accessmap.dto.ai;

import com.accessmap.dto.PlaceDto;

import java.util.List;
import java.util.UUID;

/**
 * Stage 1B.2: Evidence-Based AI Recommendation.
 *
 * <p>Wraps a retrieved {@link PlaceDto} with an explicit, database-grounded recommendation
 * explanation so the UI can display exactly why each place was surfaced and what the
 * evidence quality is — without fabricating any missing information.
 *
 * <h3>Evidence Tiers (evidenceLevel):</h3>
 * <ul>
 *   <li>{@code HIGH_EVIDENCE} — At least one requested feature is independently verified
 *       (FeatureStatus.AVAILABLE, lastVerifiedAt within 180 days).</li>
 *   <li>{@code COMMUNITY_REPORTED} — The only supporting evidence comes from PENDING or
 *       APPROVED community accessibility reports, not independent field audits.</li>
 *   <li>{@code PLATFORM_SEED} — Venue is in the database as a registered place but has
 *       no audit data for the user-requested features (all UNKNOWN).</li>
 *   <li>{@code INSUFFICIENT_DATA} — No matching features found and no community evidence.</li>
 * </ul>
 *
 * <h3>Ranking Signal (rankScore):</h3>
 * A transparent integer used for ordering only:
 * <ul>
 *   <li>+40 — Has at least one requested feature as AVAILABLE (freshly verified)</li>
 *   <li>+20 — Has at least one requested feature as NOT_VERIFIED (stale)</li>
 *   <li>+15 — Category is an exact match</li>
 *   <li>+10 — Descriptive keyword found in name or description</li>
 *   <li>+5  — Has any AVAILABLE feature (even if not specifically requested)</li>
 *   <li>-10 — All requested features are UNKNOWN (no data at all)</li>
 * </ul>
 * No computed distance or subjective confidence score is exposed.
 */
public record AiPlaceRecommendation(
        UUID placeId,
        String placeName,
        String category,
        String address,
        String city,

        /**
         * Transparent explanation of why this place was recommended.
         * Based solely on database fields — never fabricated.
         */
        String matchReason,

        /**
         * List of feature names confirmed AVAILABLE in the database (verified within 180 days).
         * Empty list means none confirmed available.
         */
        List<String> confirmedFeatures,

        /**
         * List of requested feature names whose status is UNKNOWN (no audit data at all).
         * NEVER implied as inaccessible — just unrecorded.
         */
        List<String> unknownFeatures,

        /**
         * List of feature names confirmed NOT_AVAILABLE.
         * Only listed when the user asks about specific features.
         */
        List<String> confirmedBarriers,

        /**
         * List of feature names whose audit is stale (NOT_VERIFIED, > 180 days old).
         */
        List<String> staleFeatures,

        /**
         * Data provenance: how the place and its features entered AccessMap.
         * One of: 'INDEPENDENT_AUDIT', 'COMMUNITY_REPORT', 'PLATFORM_SEED', 'IMPORTED'.
         */
        String dataSource,

        /**
         * Overall evidence quality for this recommendation.
         * One of: 'HIGH_EVIDENCE', 'COMMUNITY_REPORTED', 'PLATFORM_SEED', 'INSUFFICIENT_DATA'.
         */
        String evidenceLevel,

        /**
         * Full place DTO for map rendering and navigation.
         */
        PlaceDto place,

        /**
         * Stage 1D: List of user clues/preferences confirmed by database evidence.
         */
        List<String> supportedClues,

        /**
         * Stage 1D: List of user clues/preferences that are unrecorded (unknown in database).
         */
        List<String> unsupportedClues,

        /**
         * Stage 1D: Transparent explanation of why this place is similar to the target place.
         * Null for general searches.
         */
        String similarityReason
) {
    /** Backward-compatible 13-argument constructor. */
    public AiPlaceRecommendation(UUID placeId, String placeName, String category, String address, String city,
                                 String matchReason, List<String> confirmedFeatures, List<String> unknownFeatures,
                                 List<String> confirmedBarriers, List<String> staleFeatures,
                                 String dataSource, String evidenceLevel, PlaceDto place) {
        this(placeId, placeName, category, address, city, matchReason, confirmedFeatures, unknownFeatures,
             confirmedBarriers, staleFeatures, dataSource, evidenceLevel, place, List.of(), List.of(), null);
    }
}

