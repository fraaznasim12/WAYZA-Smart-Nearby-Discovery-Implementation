package com.accessmap.service;

import com.accessmap.dto.AccessibilityFeatureDto;
import com.accessmap.dto.PlaceDto;
import com.accessmap.dto.ai.AiPlaceRecommendation;
import com.accessmap.dto.ai.AiSearchFiltersDto;
import com.accessmap.entity.FeatureStatus;
import com.accessmap.service.ai.ClueInterpretationService;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Stage 1B.2 + Stage 1D: Evidence-Based Recommendation & Clue-Based Matching Engine.
 *
 * <p>Converts raw {@link PlaceDto} database results into ranked, evidence-annotated
 * {@link AiPlaceRecommendation} objects. Evaluates natural language descriptive clues
 * (peaceful, family outing, child-friendly, senior-suitable, step-free) and builds
 * grounded similar-place recommendations based on real database attributes.
 *
 * <h3>Design Principles</h3>
 * <ul>
 *   <li>UNKNOWN is never treated as NOT_AVAILABLE.</li>
 *   <li>Community reports are labelled as such and never presented as audits.</li>
 *   <li>Ranking is transparent and uses only meaningful, documented signals.</li>
 *   <li>Missing data is surfaced explicitly, not hidden.</li>
 *   <li>Never assume a place fits a clue unless database evidence exists.</li>
 * </ul>
 */
@Component
public class RecommendationBuilderService {

    private static final int STALENESS_DAYS = 180;
    private final ClueInterpretationService clueInterpretationService;

    public RecommendationBuilderService() {
        this.clueInterpretationService = new ClueInterpretationService();
    }

    public RecommendationBuilderService(ClueInterpretationService clueInterpretationService) {
        this.clueInterpretationService = clueInterpretationService != null
                ? clueInterpretationService
                : new ClueInterpretationService();
    }

    /**
     * Builds and ranks evidence-annotated recommendations from retrieved database places.
     *
     * @param places         raw places from {@link PlaceService}
     * @param filters        the extracted search criteria (for relevance matching)
     * @param requestedQuery the original user query text (for keyword matching)
     * @return ranked list of {@link AiPlaceRecommendation}, best match first
     */
    public List<AiPlaceRecommendation> buildRankedRecommendations(
            List<PlaceDto> places,
            AiSearchFiltersDto filters,
            String requestedQuery
    ) {
        String queryLower = requestedQuery != null ? requestedQuery.toLowerCase() : "";
        List<String> requestedFeatureCodes = filters != null && filters.requiredFeatures() != null
                ? filters.requiredFeatures()
                : List.of();

        List<ScoredRecommendation> scored = new ArrayList<>();

        for (PlaceDto place : places) {
            AiPlaceRecommendation rec = buildSingleRecommendation(place, filters, requestedFeatureCodes, queryLower);
            int rankScore = computeRankScore(place, rec, filters, requestedFeatureCodes, queryLower);
            scored.add(new ScoredRecommendation(rec, rankScore));
        }

        // Sort: higher rank score first; stable sort preserves DB order for ties
        scored.sort(Comparator.comparingInt(ScoredRecommendation::score).reversed());

        return scored.stream().map(ScoredRecommendation::recommendation).toList();
    }

    // -------------------------------------------------------------------------
    // Single-place recommendation builder
    // -------------------------------------------------------------------------

    private AiPlaceRecommendation buildSingleRecommendation(
            PlaceDto place,
            AiSearchFiltersDto filters,
            List<String> requestedFeatureCodes,
            String queryLower
    ) {
        List<String> confirmedFeatures = new ArrayList<>();
        List<String> unknownFeatures = new ArrayList<>();
        List<String> confirmedBarriers = new ArrayList<>();
        List<String> staleFeatures = new ArrayList<>();

        List<AccessibilityFeatureDto> allFeatures = place.features() != null ? place.features() : List.of();

        // Classify each database feature by its four-state status
        for (AccessibilityFeatureDto feat : allFeatures) {
            if (feat.featureType() == null) continue;
            String displayName = feat.featureType().name().replace('_', ' ');
            FeatureStatus status = feat.status();

            if (status == FeatureStatus.AVAILABLE) {
                boolean isStale = feat.lastVerifiedAt() != null
                        && feat.lastVerifiedAt().isBefore(OffsetDateTime.now().minusDays(STALENESS_DAYS));
                if (isStale) {
                    staleFeatures.add(displayName + " (last verified " + feat.lastVerifiedAt().toLocalDate() + ")");
                } else {
                    confirmedFeatures.add(displayName);
                }
            } else if (status == FeatureStatus.NOT_AVAILABLE) {
                // Only expose barriers when user explicitly asked for a related feature
                boolean userRequested = requestedFeatureCodes.stream()
                        .anyMatch(code -> code.equalsIgnoreCase(feat.featureType().name()));
                if (userRequested) {
                    confirmedBarriers.add(displayName);
                }
            } else if (status == FeatureStatus.NOT_VERIFIED) {
                staleFeatures.add(displayName + " (pending re-verification)");
            } else {
                // FeatureStatus.UNKNOWN — never imply inaccessible
                // Only surface as "unknown" when user specifically asked for it
                boolean userRequested = requestedFeatureCodes.stream()
                        .anyMatch(code -> code.equalsIgnoreCase(feat.featureType().name()));
                if (userRequested && !unknownFeatures.contains(displayName)) {
                    unknownFeatures.add(displayName);
                }
            }
        }

        // If user requested features but the place has no matching feature records at all
        for (String reqCode : requestedFeatureCodes) {
            boolean recordExists = allFeatures.stream()
                    .anyMatch(f -> f.featureType() != null && f.featureType().name().equalsIgnoreCase(reqCode));
            if (!recordExists) {
                String displayName = reqCode.replace('_', ' ');
                if (!unknownFeatures.contains(displayName)) {
                    unknownFeatures.add(displayName);
                }
            }
        }

        // Determine data source tier from place.sourceName()
        String dataSource = classifyDataSource(place);

        // Stage 1D: Interpret and evaluate descriptive clues
        List<ClueInterpretationService.InterpretedClue> clues = clueInterpretationService != null
                ? clueInterpretationService.interpretClues(queryLower)
                : List.of();
        ClueInterpretationService.ClueEvaluationResult clueEval = clueInterpretationService != null
                ? clueInterpretationService.evaluatePlaceAgainstClues(place, clues)
                : new ClueInterpretationService.ClueEvaluationResult(List.of(), List.of(), 0);

        List<String> supportedClues = clueEval.supportedClues();
        List<String> unsupportedClues = clueEval.unsupportedClues();

        // Determine evidence level
        String evidenceLevel = computeEvidenceLevel(confirmedFeatures, staleFeatures, unknownFeatures, dataSource, requestedFeatureCodes);

        // Build a transparent, honest match reason
        String matchReason = buildMatchReason(place, filters, confirmedFeatures, unknownFeatures,
                confirmedBarriers, staleFeatures, requestedFeatureCodes, queryLower, supportedClues, unsupportedClues);

        return new AiPlaceRecommendation(
                place.id(),
                place.name(),
                place.category(),
                place.address(),
                place.city(),
                matchReason,
                confirmedFeatures,
                unknownFeatures,
                confirmedBarriers,
                staleFeatures,
                dataSource,
                evidenceLevel,
                place,
                supportedClues,
                unsupportedClues,
                null
        );
    }

    // -------------------------------------------------------------------------
    // Match reason builder
    // -------------------------------------------------------------------------

    private String buildMatchReason(
            PlaceDto place,
            AiSearchFiltersDto filters,
            List<String> confirmedFeatures,
            List<String> unknownFeatures,
            List<String> confirmedBarriers,
            List<String> staleFeatures,
            List<String> requestedFeatureCodes,
            String queryLower,
            List<String> supportedClues,
            List<String> unsupportedClues
    ) {
        StringBuilder sb = new StringBuilder();

        // Category match reason
        if (filters != null && filters.category() != null) {
            String cat = filters.category();
            if (cat.contains(",")) {
                sb.append("Matches your leisure/hangout category search. ");
            } else if (place.category() != null && place.category().equalsIgnoreCase(cat)) {
                sb.append("Category match: ").append(place.category().replace('_', ' ')).append(". ");
            }
        }

        // Keyword/descriptive match
        if (filters != null && filters.extractedKeyword() != null) {
            String kw = filters.extractedKeyword();
            boolean nameMatch = place.name() != null && place.name().toLowerCase().contains(kw.toLowerCase());
            boolean descMatch = place.description() != null && place.description().toLowerCase().contains(kw.toLowerCase());
            if (nameMatch || descMatch) {
                sb.append("Description matches your preference for '").append(kw).append("'. ");
            }
        }

        // Stage 1D: Supported descriptive preference matches
        if (supportedClues != null && !supportedClues.isEmpty()) {
            sb.append("Supported preferences: ").append(String.join("; ", supportedClues)).append(". ");
        }

        // Requested accessibility features
        if (!requestedFeatureCodes.isEmpty()) {
            if (!confirmedFeatures.isEmpty()) {
                sb.append("Verified available: ").append(String.join(", ", confirmedFeatures)).append(". ");
            }
            if (!staleFeatures.isEmpty()) {
                sb.append("Previously recorded (re-verification needed): ")
                  .append(String.join(", ", staleFeatures)).append(". ");
            }
            if (!confirmedBarriers.isEmpty()) {
                sb.append("⚠ Confirmed not available: ").append(String.join(", ", confirmedBarriers)).append(". ");
            }
            if (!unknownFeatures.isEmpty()) {
                sb.append("No audit data yet for: ").append(String.join(", ", unknownFeatures))
                  .append(" — this is unknown, not necessarily inaccessible. ");
            }
        } else {
            // No specific feature requested — summarise what is known
            if (!confirmedFeatures.isEmpty()) {
                sb.append("Accessibility data on record: ").append(String.join(", ", confirmedFeatures)).append(". ");
            } else if (!staleFeatures.isEmpty()) {
                sb.append("Previously recorded features (may need re-verification). ");
            } else {
                sb.append("Registered venue with incomplete data — no accessibility audits have been recorded yet. ");
            }
        }

        // Stage 1D: Explicit unrecorded clue disclosure (never assumed as negative barrier)
        if (unsupportedClues != null && !unsupportedClues.isEmpty()) {
            sb.append("Note: ").append(String.join("; ", unsupportedClues)).append(". ");
        }

        String result = sb.toString().trim();
        return result.isEmpty() ? "Registered venue in AccessMap database." : result;
    }

    private String buildMatchReason(
            PlaceDto place,
            AiSearchFiltersDto filters,
            List<String> confirmedFeatures,
            List<String> unknownFeatures,
            List<String> confirmedBarriers,
            List<String> staleFeatures,
            List<String> requestedFeatureCodes,
            String queryLower
    ) {
        return buildMatchReason(place, filters, confirmedFeatures, unknownFeatures, confirmedBarriers,
                staleFeatures, requestedFeatureCodes, queryLower, List.of(), List.of());
    }

    private String buildMatchReason(
            PlaceDto place,
            AiSearchFiltersDto filters,
            List<String> confirmedFeatures,
            List<String> unknownFeatures,
            List<String> confirmedBarriers,
            List<String> staleFeatures,
            List<String> requestedFeatureCodes,
            String queryLower,
            @SuppressWarnings("unused") String _unused
    ) {
        return buildMatchReason(place, filters, confirmedFeatures, unknownFeatures, confirmedBarriers,
                staleFeatures, requestedFeatureCodes, queryLower);
    }

    // -------------------------------------------------------------------------
    // Evidence level determination
    // -------------------------------------------------------------------------

    private String computeEvidenceLevel(
            List<String> confirmedFeatures,
            List<String> staleFeatures,
            List<String> unknownFeatures,
            String dataSource,
            List<String> requestedFeatureCodes
    ) {
        // Data provenance (dataSource) and accessibility evidence level are separate concepts.
        // evidenceLevel reflects what is known about physical accessibility, not where the record came from.
        if (!confirmedFeatures.isEmpty()) {
            return "HIGH_EVIDENCE";
        }
        if (!staleFeatures.isEmpty()) {
            return "COMMUNITY_REPORTED"; // previously verified, now stale
        }
        if ("COMMUNITY_REPORT".equals(dataSource)) {
            return "COMMUNITY_REPORTED";
        }
        // Any venue with no confirmed accessibility evidence — regardless of data provenance —
        // is INSUFFICIENT_DATA. PLATFORM_SEED must never be returned as an evidence level.
        return "INSUFFICIENT_DATA";
    }

    // -------------------------------------------------------------------------
    // Data source classification
    // -------------------------------------------------------------------------

    private String classifyDataSource(PlaceDto place) {
        if (place == null) return "PLATFORM_SEED";
        String src = place.sourceName();
        if (src == null || src.isBlank() || "PLATFORM_SEED".equalsIgnoreCase(src)) {
            return "PLATFORM_SEED";
        }
        // Recognize all OpenStreetMap variants: "OPEN_STREET_MAP", "open_street_map",
        // "OSM", "OpenStreetMap", "openstreetmap", etc.
        String srcLower = src.toLowerCase();
        if (srcLower.equals("open_street_map")
                || srcLower.equals("openstreetmap")
                || srcLower.equals("osm")
                || srcLower.startsWith("osm:")
                || srcLower.contains("open_street_map")
                || srcLower.contains("openstreetmap")) {
            return "OPEN_STREET_MAP";
        }
        if (srcLower.contains("audit")) {
            return "INDEPENDENT_AUDIT";
        }
        if (srcLower.contains("import")) {
            return "IMPORTED";
        }
        if (srcLower.contains("community") || srcLower.contains("user")) {
            return "COMMUNITY_REPORT";
        }
        return "PLATFORM_SEED";
    }

    // -------------------------------------------------------------------------
    // Rank score computation
    // -------------------------------------------------------------------------

    /**
     * Computes a transparent ranking signal. Higher = better match.
     * Documents every signal applied.
     */
    private int computeRankScore(
            PlaceDto place,
            AiPlaceRecommendation rec,
            AiSearchFiltersDto filters,
            List<String> requestedFeatureCodes,
            String queryLower
    ) {
        int score = 0;

        // +40: Has at least one freshly verified requested feature
        if (!rec.confirmedFeatures().isEmpty() && !requestedFeatureCodes.isEmpty()) {
            score += 40;
        }

        // +20: Has at least one stale (NOT_VERIFIED) but previously confirmed feature
        if (!rec.staleFeatures().isEmpty() && !requestedFeatureCodes.isEmpty()) {
            score += 20;
        }

        // +15: Exact category match
        if (filters != null && filters.category() != null && place.category() != null) {
            String cat = filters.category();
            if (!cat.contains(",") && place.category().equalsIgnoreCase(cat)) {
                score += 15;
            } else if (cat.contains(",")) {
                // Multi-category: any match counts
                for (String c : cat.split(",")) {
                    if (place.category().equalsIgnoreCase(c.trim())) {
                        score += 15;
                        break;
                    }
                }
            }
        }

        // +10: Keyword match in name or description
        if (filters != null && filters.extractedKeyword() != null) {
            String kw = filters.extractedKeyword().toLowerCase();
            boolean nameHit = place.name() != null && place.name().toLowerCase().contains(kw);
            boolean descHit = place.description() != null && place.description().toLowerCase().contains(kw);
            if (nameHit || descHit) {
                score += 10;
            }
        }

        // +5: Has any AVAILABLE feature (even if not specifically requested)
        if (!rec.confirmedFeatures().isEmpty()) {
            score += 5;
        }

        // Stage 1D: Supported descriptive preference clues (+15 each)
        if (rec.supportedClues() != null && !rec.supportedClues().isEmpty()) {
            score += (rec.supportedClues().size() * 15);
        }

        // -10: All requested features have no audit data at all
        if (!requestedFeatureCodes.isEmpty()
                && rec.confirmedFeatures().isEmpty()
                && rec.staleFeatures().isEmpty()
                && !rec.unknownFeatures().isEmpty()
        ) {
            score -= 10;
        }

        return score;
    }

    // -------------------------------------------------------------------------
    // Stage 1D: Similar Place Recommendation Builder
    // -------------------------------------------------------------------------

    /**
     * Builds and ranks recommendations that are similar to a specific target place.
     * Compares actual available attributes: category, geographic location/city,
     * confirmed accessibility features, and descriptive characteristics.
     *
     * @param targetPlace     the reference place to find similar venues for
     * @param candidatePlaces retrieved database places
     * @param requestedQuery  the original query text
     * @return ranked list of similar {@link AiPlaceRecommendation}s, best match first
     */
    public List<AiPlaceRecommendation> buildSimilarPlaceRecommendations(
            PlaceDto targetPlace,
            List<PlaceDto> candidatePlaces,
            String requestedQuery
    ) {
        if (targetPlace == null || candidatePlaces == null || candidatePlaces.isEmpty()) {
            return List.of();
        }

        String queryLower = requestedQuery != null ? requestedQuery.toLowerCase() : "";
        List<ScoredRecommendation> scored = new ArrayList<>();

        // Features confirmed AVAILABLE in target place
        List<String> targetConfirmed = targetPlace.features() != null
                ? targetPlace.features().stream()
                .filter(f -> f.status() == FeatureStatus.AVAILABLE && f.featureType() != null)
                .map(f -> f.featureType().name())
                .toList()
                : List.of();

        for (PlaceDto cand : candidatePlaces) {
            // Strict rule: never recommend the target place itself as a similar place
            if (cand.id() != null && cand.id().equals(targetPlace.id())) {
                continue;
            }

            int simScore = 0;
            List<String> sharedAttributes = new ArrayList<>();

            // 1. Category comparison
            boolean exactCategory = cand.category() != null && cand.category().equalsIgnoreCase(targetPlace.category());
            if (exactCategory) {
                sharedAttributes.add("Category match (" + cand.category().replace('_', ' ') + ")");
                simScore += 30;
            } else if (isRelatedCategory(cand.category(), targetPlace.category())) {
                sharedAttributes.add("Related category (" + cand.category().replace('_', ' ') + ")");
                simScore += 15;
            }

            // 2. Location comparison
            boolean sameCity = cand.city() != null && targetPlace.city() != null
                    && cand.city().equalsIgnoreCase(targetPlace.city());
            if (sameCity) {
                sharedAttributes.add("Same city (" + cand.city() + ")");
                simScore += 25;
            } else if (cand.state() != null && targetPlace.state() != null
                    && cand.state().equalsIgnoreCase(targetPlace.state())) {
                sharedAttributes.add("Same state (" + cand.state() + ")");
                simScore += 10;
            }

            // 3. Shared verified accessibility features
            List<String> candConfirmed = cand.features() != null
                    ? cand.features().stream()
                    .filter(f -> f.status() == FeatureStatus.AVAILABLE && f.featureType() != null)
                    .map(f -> f.featureType().name())
                    .toList()
                    : List.of();

            List<String> sharedFeatures = targetConfirmed.stream()
                    .filter(candConfirmed::contains)
                    .map(name -> name.replace('_', ' '))
                    .toList();

            if (!sharedFeatures.isEmpty()) {
                sharedAttributes.add("Shared verified accessibility: " + String.join(", ", sharedFeatures));
                simScore += (sharedFeatures.size() * 20);
            }

            // 4. Missing/unrecorded feature transparency
            List<String> missingInCandidate = targetConfirmed.stream()
                    .filter(tf -> !candConfirmed.contains(tf))
                    .map(name -> name.replace('_', ' '))
                    .toList();

            StringBuilder simReason = new StringBuilder();
            simReason.append("Similar to ").append(targetPlace.name()).append(": ")
                    .append(String.join(". ", sharedAttributes)).append(".");

            if (!missingInCandidate.isEmpty()) {
                simReason.append(" Note: ").append(String.join(", ", missingInCandidate))
                        .append(" is unrecorded for this venue.");
            }

            AiPlaceRecommendation rec = buildSingleRecommendation(cand, null, targetConfirmed, queryLower);
            // Enrich with similarity reason
            AiPlaceRecommendation simRec = new AiPlaceRecommendation(
                    rec.placeId(),
                    rec.placeName(),
                    rec.category(),
                    rec.address(),
                    rec.city(),
                    simReason.toString(),
                    rec.confirmedFeatures(),
                    rec.unknownFeatures(),
                    rec.confirmedBarriers(),
                    rec.staleFeatures(),
                    rec.dataSource(),
                    rec.evidenceLevel(),
                    rec.place(),
                    rec.supportedClues(),
                    rec.unsupportedClues(),
                    simReason.toString()
            );

            scored.add(new ScoredRecommendation(simRec, simScore));
        }

        scored.sort(Comparator.comparingInt(ScoredRecommendation::score).reversed());
        return scored.stream().map(ScoredRecommendation::recommendation).toList();
    }

    private boolean isRelatedCategory(String cat1, String cat2) {
        if (cat1 == null || cat2 == null) return false;
        String c1 = cat1.toUpperCase();
        String c2 = cat2.toUpperCase();
        if ((c1.equals("CAFE") || c1.equals("RESTAURANT")) && (c2.equals("CAFE") || c2.equals("RESTAURANT"))) return true;
        if ((c1.equals("HOSPITAL") || c1.equals("CLINIC")) && (c2.equals("HOSPITAL") || c2.equals("CLINIC"))) return true;
        if ((c1.equals("COLLEGE") || c1.equals("UNIVERSITY") || c1.equals("SCHOOL")) &&
                (c2.equals("COLLEGE") || c2.equals("UNIVERSITY") || c2.equals("SCHOOL"))) return true;
        if ((c1.equals("PARK") || c1.equals("GARDEN")) && (c2.equals("PARK") || c2.equals("GARDEN"))) return true;
        return false;
    }

    // -------------------------------------------------------------------------
    // Internal record
    // -------------------------------------------------------------------------

    private record ScoredRecommendation(AiPlaceRecommendation recommendation, int score) {}

    // -------------------------------------------------------------------------
    // Public utility: overall reliability from a recommendations list
    // -------------------------------------------------------------------------

    /**
     * Determines the overall reliability rating across all recommendations to populate
     * {@link com.accessmap.dto.ai.AiChatResponse#reliabilityRating()}.
     */
    public String overallReliability(List<AiPlaceRecommendation> recs) {
        if (recs == null || recs.isEmpty()) return "INSUFFICIENT_DATA";
        boolean hasHigh = recs.stream().anyMatch(r -> "HIGH_EVIDENCE".equals(r.evidenceLevel()));
        if (hasHigh) return "HIGH_EVIDENCE";
        boolean hasCommunity = recs.stream().anyMatch(r -> "COMMUNITY_REPORTED".equals(r.evidenceLevel()));
        if (hasCommunity) return "COMMUNITY_REPORTED";
        return "INSUFFICIENT_DATA";
    }
}

