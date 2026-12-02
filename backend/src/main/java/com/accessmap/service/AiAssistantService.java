package com.accessmap.service;

import com.accessmap.ai.AiClient;
import com.accessmap.ai.AiRateLimiterService;
import com.accessmap.ai.OpenAiCompatibleAiClient;
import com.accessmap.ai.RuleBasedFallbackAiClient;
import com.accessmap.config.AiConfigProperties;
import com.accessmap.dto.AccessibilityProfileDto;
import com.accessmap.dto.FeatureStatusDto;
import com.accessmap.dto.PlaceDto;
import com.accessmap.dto.ai.*;
import com.accessmap.entity.*;
import com.accessmap.exception.AiServiceUnavailableException;
import com.accessmap.exception.BadRequestException;
import com.accessmap.exception.ResourceNotFoundException;
import com.accessmap.repository.AccessibilityReportRepository;
import com.accessmap.repository.PlaceRepository;
import com.accessmap.service.ai.ClueInterpretationService;
import com.accessmap.service.ai.LanguageDetectionService;
import com.accessmap.service.ai.MultilingualResponseService;
import com.accessmap.service.ai.SupportedLanguage;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Enhanced AI Assistant service with retrieval-grounded Q&A, strict hallucination prevention,
 * provenance evidence citations, and multilingual support.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AiAssistantService {

    private final AiConfigProperties properties;
    private final OpenAiCompatibleAiClient openAiClient;
    private final RuleBasedFallbackAiClient fallbackClient;
    private final AiRateLimiterService rateLimiterService;
    private final PlaceService placeService;
    private final AccessibilityService accessibilityService;
    private final PlaceRepository placeRepository;
    private final AccessibilityReportRepository reportRepository;
    private final IndianLocationService indianLocationService;
    private final RecommendationBuilderService recommendationBuilder;
    private final ObjectMapper objectMapper;
    // Stage 1C: Multilingual support services
    private final LanguageDetectionService languageDetectionService;
    private final MultilingualResponseService multilingualResponseService;
    // Stage 1D: Clue interpretation service
    private final ClueInterpretationService clueInterpretationService;
    // Task 5: Dynamic Place Discovery Engine
    private final PlaceDiscoveryService placeDiscoveryService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private org.springframework.core.env.Environment environment;

    private void ensureAiAvailable() {
        if (!properties.isEnabled()) {
            throw new AiServiceUnavailableException(
                    "AI Assistant is currently disabled until a live AI provider is configured.");
        }
        if (environment != null && environment.matchesProfiles("prod")
                && (openAiClient == null || !openAiClient.isAvailable())) {
            throw new AiServiceUnavailableException(
                    "AI Assistant is unavailable in production without a configured live AI provider and API key.");
        }
    }

    private static final double DEFAULT_NEARBY_RADIUS_METERS = 5000.0;

    private Set<String> getKnownCategoryCodes() {
        LinkedHashSet<String> codes = new LinkedHashSet<>();
        if (placeDiscoveryService != null) {
            for (PlaceDiscoveryService.CategoryMeta meta : placeDiscoveryService.getSupportedCategories()) {
                if (meta.code() != null && !meta.code().isBlank()) {
                    codes.add(meta.code().trim().toUpperCase());
                }
            }
        }
        // Tolerate legacy/historical category codes for backward compatibility with existing records
        codes.add("TRANSIT_STATION");
        codes.add("RETAIL");
        codes.add("THEATER");
        codes.add("ENTERTAINMENT");
        return Set.copyOf(codes);
    }

    private static final Pattern DEVANAGARI_PATTERN = Pattern.compile("\\p{IsDevanagari}");
    private static final Pattern SPANISH_PATTERN = Pattern.compile("\\b(tiene|dónde|donde|accesible|silla|ruedas|baño|rampa|ascensor|hospital|colegio|escuela)\\b", Pattern.CASE_INSENSITIVE);

    /**
     * Executes natural language place search grounded strictly in database records
     * and live dynamic discovery providers (e.g. OpenStreetMap Overpass).
     */
    @Transactional
    public AiSearchResponse naturalLanguageSearch(AiSearchRequest request, String rateLimitKey) {
        ensureAiAvailable();
        validateInput(request.query(), "Search query");
        rateLimiterService.checkRateLimit(rateLimitKey);

        AiSearchFiltersDto filters = extractSearchParameters(request.query());

        // Execute query through real PlaceService
        Page<PlaceDto> pageResults;
        boolean hasCoordinates = request.latitude() != null && request.longitude() != null;
        double effectiveRadius = request.radiusMeters() != null ? request.radiusMeters() : DEFAULT_NEARBY_RADIUS_METERS;
        if (hasCoordinates) {
            pageResults = placeService.getNearbyPlaces(
                    request.latitude(),
                    request.longitude(),
                    effectiveRadius,
                    filters.category(),
                    PageRequest.of(0, 15)
            );
        } else {
            // Stage 1B.2: Retrieve candidates by category, location, and preference keywords without
            // hard-filtering requiredFeatures at the SQL level. Unverified or barrier venues are
            // neither excluded from the domain nor confused with missing data.
            // RecommendationBuilderService scores and ranks verified venues at the top.
            pageResults = placeService.getPlaces(
                    filters.extractedKeyword(),
                    filters.category(),
                    filters.city(),
                    filters.state(),
                    List.of(),
                    PageRequest.of(0, 15)
            );

            // Stage 1D resilient fallback: If keyword filter returned 0 results, retry without keyword filter
            // so candidate venues in the target city/category can still be evaluated against clues
            // and recommendations can honestly explain which clues are supported or unrecorded.
            if (pageResults.isEmpty() && filters.extractedKeyword() != null) {
                Page<PlaceDto> fallbackPage = placeService.getPlaces(
                        null,
                        filters.category(),
                        filters.city(),
                        filters.state(),
                        List.of(),
                        PageRequest.of(0, 15)
                );
                if (!fallbackPage.isEmpty()) {
                    pageResults = fallbackPage;
                }
            }
        }

        // Task 5 Dynamic Discovery: If local database contains no matching records for the query/city,
        // trigger live dynamic discovery through OpenStreetMap Overpass & Indian Location directory
        if (pageResults.isEmpty()) {
            log.info("No local places found for query '{}'. Initiating dynamic external discovery...", request.query());
            List<PlaceDto> discovered = placeDiscoveryService.discoverPlaces(
                    request.query(),
                    filters.city(),
                    filters.category(),
                    request.latitude(),
                    request.longitude(),
                    hasCoordinates ? effectiveRadius : null,
                    false,
                    15
            );
            if (!discovered.isEmpty()) {
                log.info("Dynamic discovery returned {} venues for query '{}'.", discovered.size(), request.query());
                pageResults = new PageImpl<>(discovered, PageRequest.of(0, 15), discovered.size());
            }
        }

        List<PlaceDto> places = new ArrayList<>(pageResults.getContent());
        // Rank candidate places: places with verified features relevant to query first
        if (!filters.requiredFeatures().isEmpty()) {
            places.sort((p1, p2) -> {
                long c1 = p1.features() != null ? p1.features().stream()
                        .filter(f -> f.status() == FeatureStatus.AVAILABLE && filters.requiredFeatures().contains(f.featureType() != null ? f.featureType().name() : ""))
                        .count() : 0;
                long c2 = p2.features() != null ? p2.features().stream()
                        .filter(f -> f.status() == FeatureStatus.AVAILABLE && filters.requiredFeatures().contains(f.featureType() != null ? f.featureType().name() : ""))
                        .count() : 0;
                return Long.compare(c2, c1);
            });
        }

        String explanation = generateSearchExplanation(request.query(), filters, places.size());

        return new AiSearchResponse(
                request.query(),
                filters,
                places,
                explanation,
                (int) pageResults.getTotalElements()
        );
    }

    /**
     * Explains a venue's accessibility profile in simple, empathetic, four-state language.
     * Strictly avoids arbitrary scores or false assumptions about unrecorded facilities.
     */
    @Transactional(readOnly = true)
    public AiProfileExplanationResponse explainPlaceProfile(UUID placeId, String rateLimitKey) {
        ensureAiAvailable();
        rateLimiterService.checkRateLimit(rateLimitKey);

        Place place = placeRepository.findById(placeId)
                .orElseThrow(() -> new ResourceNotFoundException("Place not found with id: " + placeId));

        AccessibilityProfileDto profile = accessibilityService.getPlaceAccessibilityProfile(placeId);

        List<String> confirmedAvailable = new ArrayList<>();
        List<String> confirmedUnavailable = new ArrayList<>();
        List<String> unknownFeatures = new ArrayList<>();
        List<String> unverifiedObservations = new ArrayList<>();

        for (FeatureStatusDto feat : profile.features()) {
            String name = feat.name() != null ? feat.name() : feat.code();
            if (feat.status() == FeatureStatus.AVAILABLE) {
                confirmedAvailable.add(name);
            } else if (feat.status() == FeatureStatus.NOT_AVAILABLE) {
                confirmedUnavailable.add(name);
            } else if (feat.status() == FeatureStatus.NOT_VERIFIED) {
                unverifiedObservations.add(name);
            } else {
                unknownFeatures.add(name);
            }
        }

        StringBuilder narrative = new StringBuilder();
        narrative.append(place.getName()).append(" (").append(place.getCategory()).append(") accessibility assessment:\n\n");

        if (!confirmedAvailable.isEmpty()) {
            narrative.append("• Confirmed Accessible: ").append(String.join(", ", confirmedAvailable)).append(".\n");
        } else {
            narrative.append("• Confirmed Accessible: None officially confirmed in verified records.\n");
        }

        if (!confirmedUnavailable.isEmpty()) {
            narrative.append("• Confirmed Barriers (Not Available): ").append(String.join(", ", confirmedUnavailable)).append(".\n");
        }

        if (!unverifiedObservations.isEmpty()) {
            narrative.append("• Pending Review: Community observations for ").append(String.join(", ", unverifiedObservations))
                    .append(" have been submitted but are not yet verified by moderators.\n");
        }

        if (!unknownFeatures.isEmpty()) {
            narrative.append("• Information Needed: ").append(unknownFeatures.size())
                    .append(" features (such as ").append(unknownFeatures.stream().limit(3).collect(Collectors.joining(", ")))
                    .append(") remain unrecorded. Community audits are encouraged!\n");
        }

        OffsetDateTime verifiedAt = profile.lastVerifiedAt();
        if (verifiedAt != null) {
            narrative.append("\nRecord Freshness: Last verified on ").append(verifiedAt.toLocalDate()).append(".");
        } else {
            narrative.append("\nRecord Freshness: Baseline unverified record.");
        }

        return new AiProfileExplanationResponse(
                place.getId(),
                place.getName(),
                narrative.toString(),
                confirmedAvailable,
                confirmedUnavailable,
                unknownFeatures,
                unverifiedObservations,
                verifiedAt
        );
    }

    /**
     * Assists users in drafting high-quality, actionable community accessibility reports.
     */
    public AiReportAssistanceResponse improveReport(AiReportAssistanceRequest request, String rateLimitKey) {
        ensureAiAvailable();
        validateInput(request.draftDescription(), "Draft description");
        rateLimiterService.checkRateLimit(rateLimitKey);

        String draft = request.draftDescription().trim();

        String suggestedCode = request.featureCode();
        if (suggestedCode == null || suggestedCode.isBlank()) {
            suggestedCode = detectFeatureCodeFromText(draft);
        }

        String featureName = suggestedCode != null ? suggestedCode.replace('_', ' ') : "General Facility";

        List<String> tips = new ArrayList<>();
        String lower = draft.toLowerCase();

        if (!lower.contains("stair") && !lower.contains("step") && !lower.contains("level")) {
            tips.add("Consider noting the presence of steps or whether the threshold is completely step-free.");
        }
        if (!lower.contains("width") && !lower.contains("door") && !lower.contains("entrance")) {
            tips.add("If evaluating an entrance, mention whether the door is wide enough for a standard wheelchair (>= 80cm).");
        }
        if (lower.contains("ramp") && !lower.contains("handrail") && !lower.contains("slope")) {
            tips.add("For ramps, noting if handrails are present and whether the slope is gentle is very helpful.");
        }
        if (lower.contains("elevator") && !lower.contains("braille") && !lower.contains("audio")) {
            tips.add("For elevators, note if there are tactile/braille buttons or audible arrival signals.");
        }
        if (tips.isEmpty()) {
            tips.add("Great detail provided! Adding a clear photograph of the feature will speed up moderator approval.");
        }

        String improved;
        String correctionsSummary;

        if (draft.length() < 15) {
            improved = "Observation: " + draft + ". Entrance is partially obstructed and requires assistance for wheelchair users.";
            correctionsSummary = "Expanded short note into a formal, clear observation.";
        } else {
            String cleaned = draft.substring(0, 1).toUpperCase() + draft.substring(1);
            if (!cleaned.endsWith(".") && !cleaned.endsWith("!") && !cleaned.endsWith("?")) {
                cleaned += ".";
            }
            improved = cleaned;
            correctionsSummary = "Formatted grammar, casing, and sentence structure.";
        }

        return new AiReportAssistanceResponse(
                draft,
                improved,
                suggestedCode,
                featureName,
                tips,
                correctionsSummary
        );
    }

    /**
     * Retrieval-Augmented Conversational Assistant handling accessibility Q&A with grounded facts.
     * Prevents hallucinations by inspecting real database places, profiles, and reports before answering.
     * Stage 1C: Language detection + multilingual response generation.
     */
    @Transactional(readOnly = true)
    public AiChatResponse chat(AiChatRequest request, String rateLimitKey) {
        ensureAiAvailable();
        String query = request.message() != null ? request.message().trim() : "";
        validateInput(query, "Message");
        rateLimiterService.checkRateLimit(rateLimitKey);

        AiClient client = selectClient();

        // Stage 1C: Detect language mode from query + optional explicit preference
        SupportedLanguage lang = languageDetectionService.detectLanguage(query, request.preferredLanguage());
        String langCode = lang.getCode();

        // 0. Stage 1D: Similar Place Search Request
        boolean isSimilarQuery = request.similarToPlaceId() != null || clueInterpretationService.isSimilarPlaceQuery(query);
        if (isSimilarQuery) {
            Optional<Place> targetPlaceOpt = Optional.empty();
            if (request.similarToPlaceId() != null) {
                targetPlaceOpt = placeRepository.findById(request.similarToPlaceId());
            } else if (request.placeId() != null) {
                targetPlaceOpt = placeRepository.findById(request.placeId());
            } else {
                Optional<String> targetNameOpt = clueInterpretationService.extractSimilarTargetPlaceName(query);
                if (targetNameOpt.isPresent()) {
                    targetPlaceOpt = findCandidatePlaceInQuery(targetNameOpt.get());
                    if (targetPlaceOpt.isEmpty()) {
                        targetPlaceOpt = placeRepository.findByNameContainingIgnoreCaseAndIsActiveTrue(targetNameOpt.get()).stream().findFirst();
                    }
                }
                if (targetPlaceOpt.isEmpty()) {
                    targetPlaceOpt = findCandidatePlaceInQuery(query);
                }
            }

            if (targetPlaceOpt.isPresent()) {
                return handleSimilarPlacesChat(targetPlaceOpt.get(), query, client, lang, rateLimitKey);
            }
        }

        // 1. Direct placeId lookup
        if (request.placeId() != null) {
            return handlePlaceSpecificChat(request.placeId(), query, client, lang);
        }

        // 2. Candidate Venue Entity Retrieval from Database
        Optional<Place> candidatePlace = findCandidatePlaceInQuery(query);
        if (candidatePlace.isPresent()) {
            return handlePlaceSpecificChat(candidatePlace.get().getId(), query, client, lang);
        }

        // 3. Stage 1B.3 + 1C: Ambiguous or underspecified queries — localized clarification
        if (isAmbiguousQuery(query, request)) {
            return handleAmbiguousQuery(query, client, lang);
        }

        // 3.5. Question asking about an unknown or unrecorded place (Anti-Hallucination Guard) — localized
        if (isQueryAskingAboutSpecificUnrecordedPlace(query)) {
            String venueMentioned = extractPotentialVenueName(query);
            String reply = multilingualResponseService.getUnrecordedPlaceReply(lang, venueMentioned);
            List<String> suggestions = multilingualResponseService.getSuggestedQuestions(lang, null);

            return new AiChatResponse(
                    reply, null, venueMentioned, null,
                    List.of(), List.of(), "INSUFFICIENT_DATA",
                    suggestions,
                    client.getProviderName(), client.getProviderName(), langCode
            );
        }

        // 4. Natural language place discovery and recommendation request
        String lower = query.toLowerCase();
        boolean isDiscoveryQuery = lower.contains("find") || lower.contains("search") || lower.contains("nearby") ||
                lower.contains("place") || lower.contains("places") || lower.contains("recommend") ||
                lower.contains("suggest") || lower.contains("where") || lower.contains("best") ||
                lower.contains("good") || lower.contains("hangout") || lower.contains("outing") ||
                lower.contains("hospital") || lower.contains("college") || lower.contains("school") ||
                lower.contains("university") || lower.contains("cafe") || lower.contains("restaurant") ||
                lower.contains("park") || lower.contains("mall") || lower.contains("station") ||
                lower.contains("transit") || lower.contains("theater") || lower.contains("library") ||
                lower.contains("wheelchair") || lower.contains("ramp") || lower.contains("elevator") ||
                lower.contains("lift") || lower.contains("restroom") || lower.contains("washroom") ||
                lower.contains("अस्पताल") || lower.contains("खोज") || lower.contains("ढूंढ") ||
                lower.contains("হাসপাতাল") || lower.contains("খুঁজুন") ||
                lower.contains("மருத்துவமனை") || lower.contains("கண்டறியவும்") ||
                lower.contains("ఆసుపత్రి") || lower.contains("కనుగొనండి") ||
                lower.contains("रुग्णालय") || lower.contains("शोधा") ||
                lower.contains("હોસ્પિટલ") || lower.contains("શોધો") ||
                lower.contains("ਹਸਪਤਾਲ") || lower.contains("ਲੱਭੋ") ||
                lower.contains("ହସ୍ପିଟାଲ") || lower.contains("ଖୋଜନ୍ତୁ") ||
                lower.contains("ಆಸ್ಪತ್ರೆ") || lower.contains("ಹುಡುಕಿ") ||
                lower.contains("ആശുപത്രി") || lower.contains("കണ്ടെത്തുക") ||
                lower.contains("ہسپتال") || lower.contains("تلاش") ||
                lower.contains("khojo") || lower.contains("dhoondo") || lower.contains("aspataal") || lower.contains("aspatal") ||
                !clueInterpretationService.interpretClues(query).isEmpty();

        if (isDiscoveryQuery) {
            AiSearchResponse searchRes = naturalLanguageSearch(
                    new AiSearchRequest(query, request.latitude(), request.longitude(), null),
                    rateLimitKey
            );

            // Case 1: Empty search results -> Honest disclosure without hallucination
            if (searchRes.places().isEmpty()) {
                String reply;
                if (searchRes.extractedFilters().city() != null || searchRes.extractedFilters().state() != null) {
                    String loc = (searchRes.extractedFilters().city() != null ? searchRes.extractedFilters().city() : "") +
                            (searchRes.extractedFilters().city() != null && searchRes.extractedFilters().state() != null ? ", " : "") +
                            (searchRes.extractedFilters().state() != null && !searchRes.extractedFilters().state().equalsIgnoreCase(searchRes.extractedFilters().city()) ? searchRes.extractedFilters().state() : "");
                    reply = String.format("I searched the AccessMap database, but there are currently no verified venues recorded in %s. In AccessMap, physical accessibility data and venues are never assumed, guessed, or fabricated. You can explore venues in other locations or submit the first community audit for this area.", loc);
                } else {
                    reply = "No venues matching your request were found in the AccessMap database. AccessMap strictly grounds recommendations in recorded database venues. Try searching with a different category or location.";
                }

                return new AiChatResponse(
                        reply,
                        null,
                        null,
                        searchRes.extractedFilters(),
                        List.of(),
                        List.of(),
                        "INSUFFICIENT_DATA",
                        multilingualResponseService.getSuggestedQuestions(lang, null),
                        client.getProviderName(),
                        client.getProviderName(),
                        langCode
                );
            }

            // Case 2: Matching places found in database -> Stage 1B.2 Evidence-Based Recommendations
            List<AiPlaceRecommendation> recommendations = recommendationBuilder.buildRankedRecommendations(
                    searchRes.places(), searchRes.extractedFilters(), query
            );

            // Build evidence source citations from ranked recommendations
            List<AiEvidenceSourceDto> sources = recommendations.stream()
                    .limit(5)
                    .map(rec -> {
                        String status = rec.confirmedFeatures().isEmpty()
                                ? (rec.staleFeatures().isEmpty() ? "UNKNOWN" : "NOT_VERIFIED")
                                : "AVAILABLE";
                        // sourceCategory preserves data provenance (where the record came from).
                        // It is never mapped to INDEPENDENT_AUDIT based on data origin alone.
                        String srcCat = switch (rec.dataSource()) {
                            case "OPEN_STREET_MAP" -> "OPEN_STREET_MAP";
                            case "IMPORTED" -> "IMPORTED";
                            case "COMMUNITY_REPORT" -> "COMMUNITY_REPORT";
                            case "INDEPENDENT_AUDIT" -> "INDEPENDENT_AUDIT";
                            default -> "PLATFORM_SEED";
                        };
                        // verificationDate must reflect actual accessibility audit timestamps, not
                        // database row creation/update timestamps. For unaudited venues, it is null.
                        java.time.OffsetDateTime verificationDate = null;
                        if ("AVAILABLE".equals(status) || "NOT_VERIFIED".equals(status)) {
                            // Find the most recent real feature verification timestamp
                            if (rec.place() != null && rec.place().features() != null) {
                                verificationDate = rec.place().features().stream()
                                        .filter(f -> f.lastVerifiedAt() != null)
                                        .map(f -> f.lastVerifiedAt())
                                        .max(java.time.OffsetDateTime::compareTo)
                                        .orElse(null);
                            }
                        }
                        return new AiEvidenceSourceDto(
                                rec.placeId(),
                                rec.placeName(),
                                rec.category(),
                                status,
                                verificationDate,
                                srcCat,
                                rec.matchReason(),
                                rec.evidenceLevel()
                        );
                    })
                    .collect(Collectors.toList());

            String overallReliability = recommendationBuilder.overallReliability(recommendations);

            // Build grounded conversational reply citing ranked recommendations
            StringBuilder replyBuilder = new StringBuilder();
            replyBuilder.append(searchRes.explanation()).append("\n\n");
            replyBuilder.append("Matching venues from AccessMap database records:\n");
            for (int i = 0; i < Math.min(recommendations.size(), 3); i++) {
                AiPlaceRecommendation rec = recommendations.get(i);
                replyBuilder.append(String.format("• %s (%s) — %s, %s.%n  → %s%n",
                        rec.placeName(), rec.category(), rec.address(), rec.city(),
                        truncateReason(rec.matchReason(), 120)));
            }

            return new AiChatResponse(
                    replyBuilder.toString().trim(),
                    null,
                    null,
                    searchRes.extractedFilters(),
                    recommendations,
                    searchRes.places(),
                    sources,
                    overallReliability,
                    multilingualResponseService.getSuggestedQuestions(lang, null),
                    client.getProviderName(),
                    client.getProviderName(),
                    langCode
            );
        }

        // 5. General Conversational / Educational Grounding (Four-State Model explanation)
        List<AiChatMessage> messages = new ArrayList<>();
        if (request.history() != null) {
            messages.addAll(request.history());
        }
        messages.add(AiChatMessage.user(query));

        // Stage 1C: Build a multilingual system prompt that instructs the LLM to respond in the detected language
        String langInstruction = buildLanguageInstruction(lang);

        String systemPrompt = """
                You are AccessMap Assistant, an AI expert on verified physical accessibility and spatial mapping.
                Follow these strict safety, honesty, and anti-hallucination rules:
                1. Never invent or assume accessibility features for any real or imaginary venue.
                2. Explicitly distinguish the four states: AVAILABLE (verified < 180 days), NOT_AVAILABLE (confirmed barrier), UNKNOWN (unrecorded, NEVER assume inaccessible), and NOT_VERIFIED (pending review/stale).
                3. If data is missing or unverified, state it plainly and invite community contribution.
                4. Distinguish independently verified facts from community opinions.
                5. Never invent opening hours, admission prices, ratings, distances, or amenities.
                6. If a question is ambiguous or lacks a specific venue or location, ask for clarification instead of guessing.
                """ + langInstruction;

        String completion;
        try {
            completion = client.completeChat(systemPrompt, messages, properties.getMaxOutputTokens(), 0.2);
        } catch (Exception e) {
            log.warn("Primary AI client failed or timed out: {}. Using deterministic fallback client.", e.getMessage());
            completion = null;
        }
        if (completion == null || completion.isBlank()) {
            completion = fallbackClient.completeChat(systemPrompt, messages, properties.getMaxOutputTokens(), 0.2);
        }

        return new AiChatResponse(
                completion, null, null, null,
                List.of(), List.of(), "GENERAL_ASSISTANCE",
                List.of(
                        "How does AccessMap verify accessibility?",
                        "Find accessible hospitals near me",
                        "How can I report a broken ramp?"
                ),
                client.getProviderName(), client.getProviderName(), lang.getCode()
        );
    }

    /**
     * Builds a language instruction string to append to system prompts for multilingual responses.
     */
    private String buildLanguageInstruction(SupportedLanguage lang) {
        return switch (lang) {
            case HINDI -> "7. Respond in Hindi (हिन्दी). Use Devanagari script. Keep place names, addresses and identifiers in their original form.\n";
            case BENGALI -> "7. Respond in Bengali (বাংলা). Use Bengali script. Keep place names, addresses and identifiers in their original form.\n";
            case ODIA -> "7. Respond in Odia (ଓଡ଼ିଆ). Use Odia script. Keep place names, addresses and identifiers in their original form.\n";
            case TAMIL -> "7. Respond in Tamil (தமிழ்). Use Tamil script. Keep place names, addresses and identifiers in their original form.\n";
            case TELUGU -> "7. Respond in Telugu (తెలుగు). Use Telugu script. Keep place names, addresses and identifiers in their original form.\n";
            case MARATHI -> "7. Respond in Marathi (मराठी). Use Devanagari script. Keep place names, addresses and identifiers in their original form.\n";
            case GUJARATI -> "7. Respond in Gujarati (ગુજરાતી). Use Gujarati script. Keep place names, addresses and identifiers in their original form.\n";
            case PUNJABI -> "7. Respond in Punjabi (ਪੰਜਾਬੀ). Use Gurmukhi script. Keep place names, addresses and identifiers in their original form.\n";
            case KANNADA -> "7. Respond in Kannada (ಕನ್ನಡ). Use Kannada script. Keep place names, addresses and identifiers in their original form.\n";
            case MALAYALAM -> "7. Respond in Malayalam (മലയാളം). Use Malayalam script. Keep place names, addresses and identifiers in their original form.\n";
            case URDU -> "7. Respond in Urdu (اردو). Use Nastaliq script, right-to-left. Keep place names, addresses and identifiers in their original form.\n";
            case HINGLISH -> "7. Respond in Hinglish (mixed Hindi-English). Use casual Roman script Hindi mixed with English. Keep place names, addresses and identifiers in their original form.\n";
            default -> "7. Respond in English. Keep place names, addresses and identifiers in their original form.\n";
        };
    }

    /**
     * Stage 1D: Handles similarity requests comparing real database records against a reference venue.
     */
    private AiChatResponse handleSimilarPlacesChat(
            Place targetPlace,
            String query,
            AiClient client,
            SupportedLanguage lang,
            String rateLimitKey
    ) {
        PlaceDto targetDto = placeService.getPlaceById(targetPlace.getId());

        // 1. Retrieve candidates in same category and location
        Page<PlaceDto> candidatesPage = placeService.getPlaces(
                null,
                targetPlace.getCategory(),
                targetPlace.getCity(),
                targetPlace.getState(),
                List.of(),
                PageRequest.of(0, 20)
        );

        List<PlaceDto> candidateList = new ArrayList<>(candidatesPage.getContent());
        // Broaden search if local results are insufficient
        if (candidateList.size() <= 1) {
            Page<PlaceDto> broaderPage = placeService.getPlaces(
                    null,
                    targetPlace.getCategory(),
                    null,
                    null,
                    List.of(),
                    PageRequest.of(0, 20)
            );
            for (PlaceDto b : broaderPage.getContent()) {
                if (candidateList.stream().noneMatch(c -> c.id().equals(b.id()))) {
                    candidateList.add(b);
                }
            }
        }

        // 2. Build ranked similar recommendations
        List<AiPlaceRecommendation> recommendations = recommendationBuilder.buildSimilarPlaceRecommendations(
                targetDto,
                candidateList,
                query
        );

        AiSearchFiltersDto filters = new AiSearchFiltersDto(
                targetPlace.getCategory(),
                targetPlace.getCity(),
                targetPlace.getState(),
                List.of(),
                null,
                List.of("Similar to " + targetPlace.getName()),
                targetPlace.getId(),
                targetPlace.getName()
        );

        if (recommendations.isEmpty()) {
            String reply;
            if (lang == SupportedLanguage.HINDI) {
                reply = String.format("AccessMap रिकॉर्ड में %s (%s) के समान कोई अन्य सत्यापित स्थान नहीं मिला। AccessMap में स्थानों का कभी मनगढ़ंत विवरण नहीं दिया जाता।",
                        targetPlace.getName(), targetPlace.getCategory().replace('_', ' '));
            } else {
                reply = String.format("No other venues matching category '%s' similar to %s were found in AccessMap database records. AccessMap strictly grounds recommendations in recorded database venues.",
                        targetPlace.getCategory().replace('_', ' '), targetPlace.getName());
            }
            return new AiChatResponse(
                    reply, targetPlace.getId(), targetPlace.getName(),
                    filters,
                    List.of(), List.of(), List.of(), "INSUFFICIENT_DATA",
                    multilingualResponseService.getSuggestedQuestions(lang, targetPlace.getName()),
                    client.getProviderName(), client.getProviderName(), lang.getCode()
            );
        }

        // 3. Build evidence sources from similar recommendations
        List<AiEvidenceSourceDto> sources = recommendations.stream()
                .limit(5)
                .map(rec -> {
                    String status = rec.confirmedFeatures().isEmpty() ? "UNKNOWN" : "AVAILABLE";
                    // Preserve data provenance; never fabricate INDEPENDENT_AUDIT label from OSM origin.
                    String srcCat = switch (rec.dataSource()) {
                        case "OPEN_STREET_MAP" -> "OPEN_STREET_MAP";
                        case "IMPORTED" -> "IMPORTED";
                        case "COMMUNITY_REPORT" -> "COMMUNITY_REPORT";
                        case "INDEPENDENT_AUDIT" -> "INDEPENDENT_AUDIT";
                        default -> "PLATFORM_SEED";
                    };
                    // Only expose a verification date when a real accessibility audit timestamp exists.
                    java.time.OffsetDateTime verificationDate = null;
                    if (!"UNKNOWN".equals(status) && rec.place() != null && rec.place().features() != null) {
                        verificationDate = rec.place().features().stream()
                                .filter(f -> f.lastVerifiedAt() != null)
                                .map(f -> f.lastVerifiedAt())
                                .max(java.time.OffsetDateTime::compareTo)
                                .orElse(null);
                    }
                    return new AiEvidenceSourceDto(
                            rec.placeId(),
                            rec.placeName(),
                            rec.category(),
                            status,
                            verificationDate,
                            srcCat,
                            rec.similarityReason() != null ? rec.similarityReason() : rec.matchReason(),
                            rec.evidenceLevel()
                    );
                })
                .toList();

        List<PlaceDto> matchedPlaces = recommendations.stream().map(AiPlaceRecommendation::place).toList();
        String overallReliability = recommendationBuilder.overallReliability(recommendations);

        // 4. Build grounded reply citing similarities
        StringBuilder replyBuilder = new StringBuilder();
        replyBuilder.append(multilingualResponseService.getSimilarPlacesIntro(lang, targetPlace.getName())).append("\n\n");
        for (int i = 0; i < Math.min(recommendations.size(), 3); i++) {
            AiPlaceRecommendation rec = recommendations.get(i);
            replyBuilder.append(String.format("• %s (%s) — %s, %s.%n  → %s%n",
                    rec.placeName(), rec.category(), rec.address(), rec.city(),
                    truncateReason(rec.similarityReason() != null ? rec.similarityReason() : rec.matchReason(), 150)));
        }

        return new AiChatResponse(
                replyBuilder.toString().trim(),
                targetPlace.getId(),
                targetPlace.getName(),
                filters,
                recommendations,
                matchedPlaces,
                sources,
                overallReliability,
                multilingualResponseService.getSuggestedQuestions(lang, targetPlace.getName()),
                client.getProviderName(),
                client.getProviderName(),
                lang.getCode()
        );
    }

    private AiChatResponse handlePlaceSpecificChat(UUID placeId, String query, AiClient client) {
        return handlePlaceSpecificChat(placeId, query, client,
                languageDetectionService.detectLanguage(query, null));
    }

    private AiChatResponse handlePlaceSpecificChat(UUID placeId, String query, AiClient client, SupportedLanguage lang) {
        Place place = placeRepository.findById(placeId).orElse(null);
        if (place == null) {
            return new AiChatResponse(
                    "The requested venue could not be found in AccessMap records.",
                    null, null, null, List.of(), List.of(), "INSUFFICIENT_DATA", List.of(),
                    client.getProviderName(), client.getProviderName(), lang.getCode()
            );
        }

        AccessibilityProfileDto profile = accessibilityService.getPlaceAccessibilityProfile(placeId);
        List<AccessibilityReport> communityReports = reportRepository.findAllByPlaceIdOrderByCreatedAtDesc(placeId);

        String lower = query.toLowerCase();

        StringBuilder answerBuilder = new StringBuilder();
        List<AiEvidenceSourceDto> sources = new ArrayList<>();
        String overallReliability = "HIGH_EVIDENCE";

        // Stage 1B.3 + 1C Honest Uncertainty: Inquiries about Opening Hours / Timings
        if (lower.contains("hour") || lower.contains("timing") || lower.contains("open") || lower.contains("close") ||
                lower.contains("when does") || lower.contains("समय") || lower.contains("horario") ||
                lower.contains("samay") || lower.contains("kab") || lower.contains("waqt")) {
            String phone = place.getPhone() != null && !place.getPhone().isBlank() ? place.getPhone() : null;
            String reply = multilingualResponseService.getUntrackedHoursReply(lang, place.getName(), phone);
            List<String> suggestions = multilingualResponseService.getSuggestedQuestions(lang, place.getName());
            return new AiChatResponse(
                    reply,
                    place.getId(),
                    place.getName(),
                    null,
                    List.of(),
                    List.of(),
                    List.of(),
                    "INSUFFICIENT_DATA",
                    suggestions,
                    client.getProviderName(),
                    client.getProviderName(),
                    lang.getCode()
            );
        }

        // Stage 1B.3 + 1C Honest Uncertainty: Inquiries about Pricing / Entry Fee / Ticket Costs
        if (lower.contains("price") || lower.contains("ticket") || lower.contains("fee") || lower.contains("cost") ||
                lower.contains("admission") || lower.contains("charge") || lower.contains("शुल्क") || lower.contains("precio") ||
                lower.contains("kitna") || lower.contains("paisa") || lower.contains("rupee") || lower.contains("rupay")) {
            String reply = multilingualResponseService.getUntrackedPricingReply(lang, place.getName());
            List<String> suggestions = multilingualResponseService.getSuggestedQuestions(lang, place.getName());
            return new AiChatResponse(
                    reply,
                    place.getId(),
                    place.getName(),
                    null,
                    List.of(),
                    List.of(),
                    List.of(),
                    "INSUFFICIENT_DATA",
                    suggestions,
                    client.getProviderName(),
                    client.getProviderName(),
                    lang.getCode()
            );
        }

        // Check specific feature inquiries — Stage 1C: use multilingualResponseService for all language modes
        if (lower.contains("wheelchair") || lower.contains("entrance") || lower.contains("ramp") ||
                lower.contains("रैंप") || lower.contains("प्रवेश") || lower.contains("व्हीलचेयर") || lower.contains("silla") ||
                lower.contains("র‍্যাম্প") || lower.contains("হুইলচেয়ার") ||
                lower.contains("சக்கர நாற்காலி") || lower.contains("சாய்வுதளம்") ||
                lower.contains("వీల్ చైర్") || lower.contains("ర్యాంప్") ||
                lower.contains("વ્હીલચેર") || lower.contains("રેમ્પ") ||
                lower.contains("ਰੈਂਪ") || lower.contains("ਵ੍ਹੀਲਚੇਅਰ") ||
                lower.contains("ಗಾಲಿಕುರ್ಚಿ") || lower.contains("ಇಳಿಜಾರು") ||
                lower.contains("വീൽചെയർ") || lower.contains("റാംപ്") ||
                lower.contains("وہیل چیئر") || lower.contains("ریمپ") ||
                lower.contains("ହ୍ୱିଲଚେୟାର") || lower.contains("ରାମ୍ପ")) {
            FeatureStatus status = findFeatureStatus(profile, FeatureType.WHEELCHAIR_ACCESSIBLE_ENTRANCE);
            if (status == FeatureStatus.UNKNOWN) {
                status = findFeatureStatus(profile, FeatureType.STEP_FREE_ENTRANCE);
            }

            String featureLabel = "Wheelchair Accessible Entrance";
            answerBuilder.append(multilingualResponseService.getFeatureStatusReply(lang, place.getName(), featureLabel, status));

            sources.add(new AiEvidenceSourceDto(
                    place.getId(),
                    place.getName(),
                    "WHEELCHAIR_ACCESSIBLE_ENTRANCE",
                    status.name(),
                    profile.lastVerifiedAt(),
                    status == FeatureStatus.UNKNOWN ? "UNVERIFIED" : "INDEPENDENT_AUDIT",
                    status == FeatureStatus.UNKNOWN ? "Feature status is unrecorded in database (unknown, not confirmed inaccessible)." : "Official entrance audit assessment.",
                    status == FeatureStatus.AVAILABLE ? "HIGH_EVIDENCE" : (status == FeatureStatus.NOT_AVAILABLE ? "MODERATE_EVIDENCE" : "INSUFFICIENT_DATA")
            ));
            if (status == FeatureStatus.UNKNOWN) {
                overallReliability = "INSUFFICIENT_DATA";
            }

        } else if (lower.contains("elevator") || lower.contains("lift") || lower.contains("लिफ्ट") || lower.contains("ascensor") ||
                lower.contains("लिफट") || lower.contains("ਲਿਫਟ") || lower.contains("লিফট") || lower.contains("ਲਿਫ਼ਟ")) {
            FeatureStatus status = findFeatureStatus(profile, FeatureType.ELEVATOR_AVAILABILITY);
            String featureLabel = "Elevator / Lift Availability";
            answerBuilder.append(multilingualResponseService.getFeatureStatusReply(lang, place.getName(), featureLabel, status));

            sources.add(new AiEvidenceSourceDto(
                    place.getId(),
                    place.getName(),
                    "ELEVATOR_AVAILABILITY",
                    status.name(),
                    profile.lastVerifiedAt(),
                    status == FeatureStatus.UNKNOWN ? "UNVERIFIED" : "INDEPENDENT_AUDIT",
                    status == FeatureStatus.UNKNOWN ? "Feature status is unrecorded in database (unknown, not confirmed inaccessible)." : "Vertical access elevator audit.",
                    status == FeatureStatus.AVAILABLE ? "HIGH_EVIDENCE" : (status == FeatureStatus.NOT_AVAILABLE ? "MODERATE_EVIDENCE" : "INSUFFICIENT_DATA")
            ));
            if (status == FeatureStatus.UNKNOWN) {
                overallReliability = "INSUFFICIENT_DATA";
            }

        } else if (lower.contains("washroom") || lower.contains("restroom") || lower.contains("toilet") ||
                lower.contains("शौचालय") || lower.contains("baño") || lower.contains("ਟਾਇਲਟ") ||
                lower.contains("শৌচালয়") || lower.contains("கழிவறை") || lower.contains("మరుగుదొడ్డి")) {
            FeatureStatus status = findFeatureStatus(profile, FeatureType.ACCESSIBLE_WASHROOM);
            String featureLabel = "Accessible Restroom / Washroom";
            answerBuilder.append(multilingualResponseService.getFeatureStatusReply(lang, place.getName(), featureLabel, status));

            sources.add(new AiEvidenceSourceDto(
                    place.getId(),
                    place.getName(),
                    "ACCESSIBLE_WASHROOM",
                    status.name(),
                    profile.lastVerifiedAt(),
                    status == FeatureStatus.UNKNOWN ? "UNVERIFIED" : "INDEPENDENT_AUDIT",
                    status == FeatureStatus.UNKNOWN ? "Feature status is unrecorded in database (unknown, not confirmed inaccessible)." : "Sanitary stall clearance and grab bar audit.",
                    status == FeatureStatus.AVAILABLE ? "HIGH_EVIDENCE" : (status == FeatureStatus.NOT_AVAILABLE ? "MODERATE_EVIDENCE" : "INSUFFICIENT_DATA")
            ));
            if (status == FeatureStatus.UNKNOWN) {
                overallReliability = "INSUFFICIENT_DATA";
            }

        } else if (lower.contains("parking") || lower.contains("car") || lower.contains("पार्किंग") || lower.contains("aparcamiento") ||
                lower.contains("ਪਾਰਕਿੰਗ") || lower.contains("পার্কিং") || lower.contains("பார்க்கிங்") || lower.contains("పార్కింగ్")) {
            FeatureStatus status = findFeatureStatus(profile, FeatureType.ACCESSIBLE_PARKING);
            if (status == FeatureStatus.UNKNOWN) {
                status = findFeatureStatus(profile, FeatureType.RESERVED_WHEELCHAIR_PARKING);
            }
            String featureLabel = "Accessible Parking";
            answerBuilder.append(multilingualResponseService.getFeatureStatusReply(lang, place.getName(), featureLabel, status));

            sources.add(new AiEvidenceSourceDto(
                    place.getId(),
                    place.getName(),
                    "ACCESSIBLE_PARKING",
                    status.name(),
                    profile.lastVerifiedAt(),
                    status == FeatureStatus.UNKNOWN ? "UNVERIFIED" : "INDEPENDENT_AUDIT",
                    status == FeatureStatus.UNKNOWN ? "Facility status is unrecorded in database (unknown, not confirmed inaccessible)." : "Parking accessibility audit assessment.",
                    status == FeatureStatus.AVAILABLE ? "HIGH_EVIDENCE" : (status == FeatureStatus.NOT_AVAILABLE ? "HIGH_EVIDENCE" : "INSUFFICIENT_DATA")
            ));
            if (status == FeatureStatus.UNKNOWN) {
                overallReliability = "INSUFFICIENT_DATA";
            }

        } else {
            // General overview of the place
            if (profile.availableCount() == 0 && profile.notAvailableCount() == 0 && profile.notVerifiedCount() == 0) {
                answerBuilder.append(String.format("%s is a registered %s located at %s. No physical accessibility audits have been recorded for this venue yet — all %d features are currently unknown. In AccessMap, missing data is never assumed to be accessible or inaccessible. Community audits are encouraged!",
                        place.getName(), place.getCategory().replace('_', ' '), place.getAddress(), profile.unknownCount()));
                overallReliability = "INSUFFICIENT_DATA";
            } else {
                answerBuilder.append(String.format("%s is a %s located at %s. Verified features: %d available, %d barriers, %d unknown.",
                        place.getName(), place.getCategory(), place.getAddress(),
                        profile.availableCount(), profile.notAvailableCount(), profile.unknownCount()));
            }

            for (FeatureStatusDto f : profile.features()) {
                if (f.status() == FeatureStatus.AVAILABLE || f.status() == FeatureStatus.NOT_AVAILABLE) {
                    sources.add(new AiEvidenceSourceDto(
                            place.getId(),
                            place.getName(),
                            f.name() != null ? f.name() : f.code(),
                            f.status().name(),
                            f.lastVerifiedAt() != null ? f.lastVerifiedAt() : profile.lastVerifiedAt(),
                            "INDEPENDENT_AUDIT",
                            f.notes() != null ? f.notes() : "Verified on-site physical feature",
                            f.status() == FeatureStatus.AVAILABLE ? "HIGH_EVIDENCE" : "MODERATE_EVIDENCE"
                    ));
                }
            }
        }

        // Add Community Reports distinction if present — Stage 1C: localized
        if (!communityReports.isEmpty()) {
            AccessibilityReport latestReport = communityReports.get(0);
            answerBuilder.append(multilingualResponseService.getCommunityReportNotice(
                    lang,
                    latestReport.getCreatedAt().toLocalDate(),
                    latestReport.getDescription(),
                    latestReport.getStatus().name()
            ));

            sources.add(new AiEvidenceSourceDto(
                    place.getId(),
                    place.getName(),
                    latestReport.getCategory().name(),
                    latestReport.getStatus().name(),
                    latestReport.getCreatedAt(),
                    "COMMUNITY_REPORT",
                    latestReport.getDescription(),
                    "COMMUNITY_REPORTED"
            ));
        }

        // Freshness assessment — Stage 1C: localized stale-data notice
        OffsetDateTime verifiedAt = profile.lastVerifiedAt();
        if (verifiedAt != null) {
            if (verifiedAt.isBefore(OffsetDateTime.now().minusDays(180))) {
                answerBuilder.append(multilingualResponseService.getStaleDataNotice(lang, verifiedAt.toLocalDate()));
                overallReliability = "STALE_DATA";
            } else if (!"INSUFFICIENT_DATA".equals(overallReliability)) {
                overallReliability = "HIGH_EVIDENCE";
            }
        } else {
            overallReliability = communityReports.isEmpty() ? "INSUFFICIENT_DATA" : "COMMUNITY_REPORTED";
        }

        List<String> suggestedQuestions = multilingualResponseService.getSuggestedQuestions(lang, place.getName());
        return new AiChatResponse(
                answerBuilder.toString(),
                place.getId(),
                place.getName(),
                null,
                List.of(),
                sources,
                overallReliability,
                suggestedQuestions,
                client.getProviderName(),
                client.getProviderName(),
                lang.getCode()
        );
    }

    private Optional<Place> findCandidatePlaceInQuery(String query) {
        String lower = query.toLowerCase();
        List<Place> allActive = placeRepository.findAllByIsActiveTrue();
        return allActive.stream()
                .filter(p -> {
                    String name = p.getName().toLowerCase();
                    return lower.contains(name) || (name.length() > 6 && lower.contains(name.substring(0, name.length() - 3)));
                })
                .findFirst();
    }

    private boolean isQueryAskingAboutSpecificUnrecordedPlace(String query) {
        String lower = query.toLowerCase();
        return (lower.contains("does ") || lower.contains("is ") || lower.contains("can i visit ") || lower.contains("क्या ")) &&
               (lower.contains("school") || lower.contains("hospital") || lower.contains("clinic") ||
                lower.contains("college") || lower.contains("station") || lower.contains("center") ||
                lower.contains("hall") || lower.contains("restroom") || lower.contains("elevator") ||
                lower.contains("ramp") || lower.contains("wheelchair"));
    }

    private String extractPotentialVenueName(String query) {
        // Extracts venue candidate string from typical question patterns
        String q = query.replaceAll("(?i)^(does|is|can i visit|what about|tell me about)\\s+", "");
        q = q.replaceAll("(?i)\\s+(have|has|accessible|wheelchair|ramp|elevator|restroom|entrance|available|near).*$", "");
        q = q.trim();
        return q.length() > 2 ? q : "the requested venue";
    }

    private FeatureStatus findFeatureStatus(AccessibilityProfileDto profile, FeatureType type) {
        return profile.features().stream()
                .filter(f -> type.name().equalsIgnoreCase(f.code()))
                .map(FeatureStatusDto::status)
                .findFirst()
                .orElse(FeatureStatus.UNKNOWN);
    }

    private AiSearchFiltersDto extractSearchParameters(String query) {
        String lower = query.toLowerCase();
        String category = null;
        String city = null;
        String state = null;
        List<String> requiredFeatures = new ArrayList<>();
        String extractedKeyword = null;

        Set<String> knownCategories = getKnownCategoryCodes();

        // Try LLM parsing if external provider is available
        AiClient client = selectClient();
        if (client.isAvailable() && client != fallbackClient) {
            try {
                String prompt = String.format(
                        "Extract search filters as JSON with keys: category (one of %s), city (string or null), state (string or null), requiredFeatures (array of FeatureType codes or empty), keyword (string or null). Query: \"%s\". Return JSON only.",
                        knownCategories, query
                );
                String json = client.completeChat(prompt, List.of(AiChatMessage.user(query)), 200, 0.0);
                if (json != null && json.contains("{")) {
                    JsonNode node = objectMapper.readTree(json.substring(json.indexOf("{"), json.lastIndexOf("}") + 1));
                    String catNode = node.path("category").asText(null);
                    if (catNode != null && knownCategories.contains(catNode.toUpperCase())) {
                        category = catNode.toUpperCase();
                    }
                    String cityNode = node.path("city").asText(null);
                    if (cityNode != null && !cityNode.isBlank() && !"null".equalsIgnoreCase(cityNode)) {
                        city = cityNode;
                    }
                    String stateNode = node.path("state").asText(null);
                    if (stateNode != null && !stateNode.isBlank() && !"null".equalsIgnoreCase(stateNode)) {
                        state = stateNode;
                    }
                    String kwNode = node.path("keyword").asText(null);
                    if (kwNode != null && !kwNode.isBlank() && !"null".equalsIgnoreCase(kwNode)) {
                        extractedKeyword = kwNode;
                    }
                    JsonNode feats = node.path("requiredFeatures");
                    if (feats.isArray()) {
                        for (JsonNode f : feats) {
                            requiredFeatures.add(f.asText());
                        }
                    }
                }
            } catch (Exception e) {
                log.warn("External AI filter extraction failed, falling back to rule-based: {}", e.getMessage());
            }
        }

        // 1. Resolve Location (City, District, State) using Indian Administrative Directory
        if (city == null && state == null && indianLocationService != null) {
            Optional<IndianLocationService.ResolvedLocation> locOpt = indianLocationService.resolveLocationFromText(query);
            if (locOpt.isPresent()) {
                IndianLocationService.ResolvedLocation loc = locOpt.get();
                city = loc.cityName();
                state = loc.stateName();
            }
        }

        // Secondary fallback for unlisted city after preposition "in"
        if (city == null && state == null) {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\bin\\s+([A-Z][a-z]+|[a-z]+)\\b", java.util.regex.Pattern.CASE_INSENSITIVE).matcher(query);
            if (m.find()) {
                String candidate = m.group(1);
                List<String> stopWords = List.of("the", "a", "an", "this", "our", "my", "all", "order", "addition", "wheelchair", "hospital", "transit", "college");
                if (!stopWords.contains(candidate.toLowerCase())) {
                    city = candidate.substring(0, 1).toUpperCase() + candidate.substring(1).toLowerCase();
                }
            }
        }

        // 2. Resolve Category & Category Synonyms
        if (category == null) {
            // Check exact known categories first
            for (String cat : knownCategories) {
                String catLower = cat.toLowerCase();
                if (lower.contains(catLower) || lower.contains(catLower + "s")) {
                    category = cat;
                    break;
                }
            }
        }

        if (category == null) {
            // Check category synonyms and activity groupings (multilingual support: English, Indian scripts & Romanized)
            if (lower.contains("hangout") || lower.contains("hang out") || lower.contains("outing") || lower.contains("chill") ||
                    lower.contains("घूमने") || lower.contains("मौज-मस्ती")) {
                category = "CAFE,RESTAURANT,PARK,SHOPPING_MALL";
            } else if (lower.contains("coffee") || lower.contains("cafe") || lower.contains("cafes") || lower.contains("कैफे") || lower.contains("ক্যাফে")) {
                category = "CAFE";
            } else if (lower.contains("hotel") || lower.contains("होटल") || lower.contains("stay") || lower.contains("lodge") || lower.contains("resort")) {
                category = "HOTEL";
            } else if (lower.contains("food") || lower.contains("dining") || lower.contains("eatery") || lower.contains("eat") ||
                    lower.contains("dinner") || lower.contains("lunch") || lower.contains("restaurant") || lower.contains("रेस्तरां") ||
                    lower.contains("রেস্তোরাঁ") || lower.contains("உணவகம்") || lower.contains("రెస్టారెంట్") || lower.contains("dhaba")) {
                category = "RESTAURANT";
            } else if (lower.contains("toilet") || lower.contains("washroom") || lower.contains("restroom") || lower.contains("lavatory") || lower.contains("शौचालय")) {
                category = "PUBLIC_TOILET";
            } else if (lower.contains("pharmacy") || lower.contains("chemist") || lower.contains("medical store") || lower.contains("दवाखाना") || lower.contains("औषधालय")) {
                category = "PHARMACY";
            } else if (lower.contains("diagnostic") || lower.contains("pathology") || lower.contains("lab") || lower.contains("x-ray") || lower.contains("जांच केंद्र")) {
                category = "DIAGNOSTIC_CENTRE";
            } else if (lower.contains("clinic") || lower.contains("क्लीनिक") || lower.contains("dispensary") || lower.contains("पॉलीक्लीनिक")) {
                category = "CLINIC";
            } else if (lower.contains("doctor") || lower.contains("doctors") || lower.contains("डॉक्टर") || lower.contains("physician") || lower.contains("consultant")) {
                category = "DOCTORS";
            } else if (lower.contains("hospital") || lower.contains("medical college") ||
                    lower.contains("अस्पताल") || lower.contains("aspataal") || lower.contains("aspatal") ||
                    lower.contains("হাসপাতাল") || lower.contains("மருத்துவமனை") || lower.contains("ఆసుపత్రి") || lower.contains("रुग्णालय") ||
                    lower.contains("હોસ્પિટલ") || lower.contains("ਹਸਪਤਾਲ") || lower.contains("ಆಸ್ಪತ್ರೆ") || lower.contains("ആശുപത്രി") ||
                    lower.contains("ہسپتال") || lower.contains("ଚିକିତ୍ସାଳୟ")) {
                category = "HOSPITAL";
            } else if (lower.contains("university") || lower.contains("विश्वविद्यालय") || lower.contains("varsity")) {
                category = "UNIVERSITY";
            } else if (lower.contains("college") || lower.contains("campus") || lower.contains("uni") ||
                    lower.contains("कॉलेज") || lower.contains("কলেজ") || lower.contains("கல்லூரி") ||
                    lower.contains("కళాశాల") || lower.contains("महाविद्यालय")) {
                category = "COLLEGE";
            } else if (lower.contains("school") || lower.contains("academy") || lower.contains("स्कूल") || lower.contains("विद्यालय") ||
                    lower.contains("স্কুল") || lower.contains("பள்ளி") || lower.contains("పాఠశాల") || lower.contains("ಶಾಲೆ") || lower.contains("اسکول")) {
                category = "SCHOOL";
            } else if (lower.contains("metro") || lower.contains("subway") || lower.contains("मेट्रो") || lower.contains("মেট্রো")) {
                category = "METRO_STATION";
            } else if (lower.contains("railway") || lower.contains("train") || lower.contains("rail") || lower.contains("रेलवे") || lower.contains("రైల్వే")) {
                category = "RAILWAY_STATION";
            } else if (lower.contains("bus") || lower.contains("बस स्टैंड") || lower.contains("bus stand") || lower.contains("bus stop")) {
                category = "BUS_STATION";
            } else if (lower.contains("station") || lower.contains("terminal") || lower.contains("transit") || lower.contains("स्टेशन")) {
                category = "TRANSIT_STATION";
            } else if (lower.contains("park") || lower.contains("garden") || lower.contains("पार्क") || lower.contains("बगीचा") ||
                    lower.contains("বাগান") || lower.contains("பூங்கா") || lower.contains("తోట") || lower.contains("ಬಾಗ")) {
                category = "PARK";
            } else if (lower.contains("atm") || lower.contains("एटीएम") || lower.contains("cash")) {
                category = "ATM";
            } else if (lower.contains("bank") || lower.contains("बैंक")) {
                category = "BANK";
            } else if (lower.contains("supermarket") || lower.contains("grocery") || lower.contains("kirana")) {
                category = "SUPERMARKET";
            } else if (lower.contains("mall") || lower.contains("shopping") || lower.contains("market") || lower.contains("मॉल") || lower.contains("বাজার")) {
                category = "SHOPPING_MALL";
            } else if (lower.contains("theater") || lower.contains("theatre") || lower.contains("cinema") || lower.contains("movie") || lower.contains("सिनेमा")) {
                category = "THEATER";
            } else if (lower.contains("library") || lower.contains("books") || lower.contains("पुस्तकालय") || lower.contains("গ্রন্থাগার")) {
                category = "LIBRARY";
            } else if (lower.contains("civic") || lower.contains("government") || lower.contains("office") || lower.contains("कार्यालय")) {
                category = "PUBLIC_OFFICE";
            }
        }

        // 3. Resolve Descriptive Keywords & User Preferences
        if (extractedKeyword == null) {
            List<String> keywords = List.of(
                    "peaceful", "quiet", "family-friendly", "family outing", "family",
                    "emergency", "pedestrian", "botanical", "roastery", "arcade",
                    "heritage", "green", "garden", "specialty coffee",
                    "शांत", "परिवार", "shant", "parivar"
            );
            for (String kw : keywords) {
                if (lower.contains(kw)) {
                    extractedKeyword = (kw.equals("family-friendly") || kw.equals("family outing") || kw.equals("परिवार") || kw.equals("parivar")) ? "family" : (kw.equals("शांत") || kw.equals("shant") ? "peaceful" : kw);
                    break;
                }
            }
        }

        // 4. Resolve Required Accessibility Features (Multilingual Indian Scripts & English)
        if (lower.contains("wheelchair") || lower.contains("wheelchair-accessible") || lower.contains("wheelchair access") ||
                lower.contains("व्हीलचेयर") || lower.contains("হুইলচেয়ার") || lower.contains("சக்கர நாற்காலி") ||
                lower.contains("వీల్ చైర్") || lower.contains("વ્હીલચેર") || lower.contains("ਵ੍ਹੀਲਚੇਅਰ") ||
                lower.contains("ಗಾಲಿಕುರ್ಚಿ") || lower.contains("വീൽചെയർ") || lower.contains("وہیل چیئر")) {
            if (!requiredFeatures.contains("WHEELCHAIR_ACCESSIBLE_ENTRANCE")) {
                requiredFeatures.add("WHEELCHAIR_ACCESSIBLE_ENTRANCE");
            }
        } else if (lower.contains("step-free") || lower.contains("step free") || lower.contains("level entry")) {
            if (!requiredFeatures.contains("STEP_FREE_ENTRANCE")) {
                requiredFeatures.add("STEP_FREE_ENTRANCE");
            }
        }
        if (lower.contains("elevator") || lower.contains("lift") || lower.contains("लिफ्ट") ||
                lower.contains("লিফট") || lower.contains("மின்தூக்கி") || lower.contains("లిఫ్ట్") ||
                lower.contains("લિફ્ટ") || lower.contains("ਲਿਫਟ") || lower.contains("ലിഫ്റ്റ്") || lower.contains("لفٹ")) {
            if (!requiredFeatures.contains("ELEVATOR_AVAILABILITY")) {
                requiredFeatures.add("ELEVATOR_AVAILABILITY");
            }
        }
        if (lower.contains("restroom") || lower.contains("toilet") || lower.contains("washroom") ||
                lower.contains("शौचालय") || lower.contains("শৌচালয়") || lower.contains("கழிவறை") ||
                lower.contains("మరుగుదొడ్డి") || lower.contains("શૌચાલય") || lower.contains("ਟਾਇਲਟ") ||
                lower.contains("ಶೌಚಾಲಯ") || lower.contains("ശൗചാലയം") || lower.contains("بیت الخلا")) {
            if (!requiredFeatures.contains("ACCESSIBLE_RESTROOM")) {
                requiredFeatures.add("ACCESSIBLE_RESTROOM");
            }
        }
        if (lower.contains("ramp") || lower.contains("रैंप") || lower.contains("র‍্যাম্প") ||
                lower.contains("சாய்வுதளம்") || lower.contains("ర్యాంప్") || lower.contains("રેમ્પ") ||
                lower.contains("ਰੈਂਪ") || lower.contains("ಇಳಿಜಾರು") || lower.contains("റാംപ്") || lower.contains("ریمپ")) {
            if (!requiredFeatures.contains("ENTRANCE_RAMP")) {
                requiredFeatures.add("ENTRANCE_RAMP");
            }
        }
        if (lower.contains("parking") || lower.contains("पार्किंग") || lower.contains("পার্কিং") ||
                lower.contains("பார்க்கிங்") || lower.contains("పార్కింగ్") || lower.contains("પાર્કિંગ") ||
                lower.contains("ਪਾਰਕਿੰਗ") || lower.contains("ಪಾರ್ಕಿಂಗ್") || lower.contains("പാർക്കിംഗ്") || lower.contains("پارکنگ")) {
            if (!requiredFeatures.contains("ACCESSIBLE_PARKING")) {
                requiredFeatures.add("ACCESSIBLE_PARKING");
            }
        }
        if (lower.contains("braille") || lower.contains("tactile")) {
            if (!requiredFeatures.contains("BRAILLE_SIGNAGE")) {
                requiredFeatures.add("BRAILLE_SIGNAGE");
            }
        }
        if (lower.contains("automatic door") || lower.contains("automated door")) {
            if (!requiredFeatures.contains("AUTOMATIC_DOORS")) {
                requiredFeatures.add("AUTOMATIC_DOORS");
            }
        }

        // Stage 1D: Interpret descriptive clues & preferences
        List<ClueInterpretationService.InterpretedClue> interpretedClues = clueInterpretationService != null
                ? clueInterpretationService.interpretClues(query)
                : List.of();
        List<String> interpretedClueNames = interpretedClues.stream()
                .map(c -> c.type().name())
                .distinct()
                .toList();

        // If category was not explicitly found, infer from interpreted clues
        if (category == null && clueInterpretationService != null) {
            List<String> suggestedCats = clueInterpretationService.getSuggestedCategories(interpretedClues);
            if (!suggestedCats.isEmpty()) {
                category = String.join(",", suggestedCats);
            }
        }

        // Infer required accessibility features from clues
        if (clueInterpretationService != null) {
            List<String> clueFeatureCodes = clueInterpretationService.getRequiredFeatureCodes(interpretedClues);
            for (String featCode : clueFeatureCodes) {
                if (!requiredFeatures.contains(featCode)) {
                    requiredFeatures.add(featCode);
                }
            }
        }

        return new AiSearchFiltersDto(category, city, state, requiredFeatures, extractedKeyword,
                interpretedClueNames, null, null);
    }

    private String generateSearchExplanation(String query, AiSearchFiltersDto filters, int count) {
        StringBuilder sb = new StringBuilder();

        if (count == 0) {
            if (filters.city() != null || filters.state() != null) {
                String loc = (filters.city() != null ? filters.city() : "") +
                             (filters.city() != null && filters.state() != null ? ", " : "") +
                             (filters.state() != null && !filters.state().equalsIgnoreCase(filters.city()) ? filters.state() : "");
                sb.append("No venues currently recorded in ").append(loc).append(" in the AccessMap database. ");
                sb.append("AccessMap strictly relies on real database records and never assumes or fabricates accessibility data. ");
                sb.append("You can explore other cities or submit a community report to add venues in this area.");
            } else {
                sb.append("No venues found matching your criteria in the AccessMap database. ");
                sb.append("Try adjusting your keywords, selecting a different category, or broadening your location.");
            }
            return sb.toString();
        }

        sb.append("Found ").append(count).append(" venue").append(count == 1 ? "" : "s");

        if (filters.city() != null || filters.state() != null) {
            sb.append(" in ");
            if (filters.city() != null) sb.append(filters.city());
            if (filters.city() != null && filters.state() != null) sb.append(", ");
            if (filters.state() != null && !filters.state().equalsIgnoreCase(filters.city())) sb.append(filters.state());
        }

        if (filters.category() != null) {
            if (filters.category().contains(",")) {
                sb.append(" suitable for hangout and leisure");
            } else {
                sb.append(" matching category '").append(filters.category()).append("'");
            }
        }

        if (filters.extractedKeyword() != null) {
            sb.append(" matching '").append(filters.extractedKeyword()).append("'");
        }

        if (filters.interpretedClues() != null && !filters.interpretedClues().isEmpty()) {
            sb.append(" evaluating preferences: ").append(String.join(", ", filters.interpretedClues()));
        }

        if (!filters.requiredFeatures().isEmpty()) {
            sb.append(" with confirmed ").append(String.join(", ", filters.requiredFeatures()));
        }

        sb.append(". Accessibility information is tracked using AccessMap's Four-State Model. A venue's registration does not mean its physical accessibility has been audited.");
        return sb.toString();
    }

    private String detectFeatureCodeFromText(String text) {
        String lower = text.toLowerCase();
        if (lower.contains("elevator") || lower.contains("lift")) return "ELEVATOR_AVAILABILITY";
        if (lower.contains("ramp") || lower.contains("slope")) return "ENTRANCE_RAMP";
        if (lower.contains("restroom") || lower.contains("toilet") || lower.contains("washroom")) return "ACCESSIBLE_RESTROOM";
        if (lower.contains("parking") || lower.contains("car")) return "ACCESSIBLE_PARKING";
        if (lower.contains("step") || lower.contains("door") || lower.contains("entrance")) return "STEP_FREE_ENTRANCE";
        return "WHEELCHAIR_ACCESSIBLE_ENTRANCE";
    }

    private void validateInput(String input, String fieldName) {
        if (input == null || input.trim().isEmpty()) {
            throw new BadRequestException(fieldName + " cannot be empty");
        }
        if (input.length() > properties.getMaxInputChars()) {
            throw new BadRequestException(fieldName + " exceeds maximum length of " + properties.getMaxInputChars() + " characters");
        }
    }

    private AiClient selectClient() {
        if (openAiClient != null && openAiClient.isAvailable()) {
            return openAiClient;
        }
        return fallbackClient;
    }

    /**
     * Truncates a recommendation match reason to a readable inline length.
     */
    private String truncateReason(String reason, int maxLen) {
        if (reason == null) return "";
        return reason.length() <= maxLen ? reason : reason.substring(0, maxLen - 3) + "...";
    }

    /**
     * Stage 1B.3: Determines whether a query is ambiguous, pronoun-based, or lacking venue/city context.
     */
    private boolean isAmbiguousQuery(String query, AiChatRequest request) {
        String lower = query.toLowerCase().trim();

        // Check if query is looking for places near user without location coordinates or city
        boolean asksNearMe = (lower.contains("near me") || lower.contains("nearby") ||
                lower.contains("কাছাকাছি") || lower.contains("आस-पास") || lower.contains("पास में") ||
                lower.contains("அருகில்") || lower.contains("సమీపంలో") || lower.contains("जवळ") ||
                lower.contains("નજીક") || lower.contains("ਨੇੜੇ") || lower.contains("ନିକଟରେ") ||
                lower.contains("ಹತ್ತಿರ") || lower.contains("അടുത്ത്") || lower.contains("قریب")) &&
                request.latitude() == null && request.longitude() == null;
        boolean hasLocationInText = indianLocationService != null &&
                indianLocationService.resolveLocationFromText(query).isPresent();
        if (asksNearMe && !hasLocationInText) {
            return true;
        }

        // Check if query is asking facility questions with pronouns or without an entity/location context
        boolean isFacilityQuestion = lower.contains("entrance") || lower.contains("ramp") ||
                lower.contains("elevator") || lower.contains("lift") || lower.contains("washroom") ||
                lower.contains("restroom") || lower.contains("toilet") || lower.contains("parking") ||
                lower.contains("door") || lower.contains("wheelchair access") || lower.contains("step-free");

        boolean usesPronounOrIncomplete = lower.startsWith("is it ") || lower.startsWith("does it ") ||
                lower.startsWith("can i ") || lower.startsWith("is there ") || lower.startsWith("are there ") ||
                lower.startsWith("is the entrance") || lower.startsWith("does the entrance") ||
                lower.equals("is it accessible?") || lower.equals("is it accessible") ||
                lower.equals("accessible?") || lower.equals("is there a ramp?") ||
                lower.equals("is there a ramp") || lower.equals("does it have an elevator?") ||
                lower.equals("is the entrance accessible?") || lower.equals("is the entrance wheelchair accessible?");

        if (usesPronounOrIncomplete && !hasLocationInText) {
            return true;
        }

        return false;
    }

    /**
     * Stage 1B.3 + 1C: Generates an honest, clarifying response when the user's inquiry is ambiguous.
     * Delegates to the language-aware 3-arg overload using ENGLISH as default.
     */
    private AiChatResponse handleAmbiguousQuery(String query, AiClient client) {
        return handleAmbiguousQuery(query, client, SupportedLanguage.ENGLISH);
    }

    /**
     * Stage 1C: Language-aware ambiguous query handler.
     */
    private AiChatResponse handleAmbiguousQuery(String query, AiClient client, SupportedLanguage lang) {
        String lower = query.toLowerCase().trim();
        boolean isNearMe = lower.contains("near me") || lower.contains("nearby") ||
                lower.contains("কাছাকাছি") || lower.contains("आस-पास") || lower.contains("पास") ||
                lower.contains("அருகில்") || lower.contains("సమీపంలో") || lower.contains("जवळ") ||
                lower.contains("નજીક") || lower.contains("ਨੇੜੇ") || lower.contains("ନିକଟରେ") ||
                lower.contains("ಹತ್ತಿರ") || lower.contains("അടുത്ത്") || lower.contains("قریب");

        String reply = multilingualResponseService.getAmbiguousQueryReply(lang, isNearMe);
        List<String> suggestions = multilingualResponseService.getSuggestedQuestions(lang, null);

        return new AiChatResponse(
                reply,
                null,
                null,
                null,
                List.of(),
                List.of(),
                List.of(),
                "INSUFFICIENT_DATA",
                suggestions,
                client.getProviderName(),
                client.getProviderName(),
                lang.getCode()
        );
    }
}
