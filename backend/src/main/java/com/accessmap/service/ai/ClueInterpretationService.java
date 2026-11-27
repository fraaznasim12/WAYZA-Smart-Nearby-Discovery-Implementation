package com.accessmap.service.ai;

import com.accessmap.dto.AccessibilityFeatureDto;
import com.accessmap.dto.PlaceDto;
import com.accessmap.entity.FeatureStatus;
import org.springframework.stereotype.Service;

import java.util.*;

/**
 * Stage 1D: Clue Interpretation & Natural-Language Preference Parsing Service.
 *
 * <p>Translates descriptive user requests (e.g. "peaceful place to spend time with friends",
 * "place without stairs", "suitable for elderly people", "where children can enjoy") into
 * structured criteria grounded in actual database attributes.
 *
 * <p>CRITICAL PRINCIPLES:
 * 1. Never assume a place is peaceful, family-friendly, child-friendly, or suitable for seniors
 *    unless supporting evidence exists in database records (descriptions or confirmed features).
 * 2. If a request has multiple requirements, evaluate each separately.
 * 3. Missing information is explicitly identified as unrecorded (unknown), not assumed as a match or barrier.
 * 4. Full multilingual support across all 13 supported language modes.
 */
@Service
public class ClueInterpretationService {

    public enum ClueType {
        PEACEFUL_ENVIRONMENT("Peaceful / Quiet Atmosphere"),
        FAMILY_OUTING("Family & Friends Outing"),
        CHILD_FRIENDLY("Child-Friendly Environment"),
        ELDERLY_SUITABLE("Suitable for Elderly / Seniors"),
        STEP_FREE("Step-Free / No Stairs Access"),
        WHEELCHAIR_SUITABLE("Wheelchair Accessible Infrastructure");

        private final String displayName;

        ClueType(String displayName) {
            this.displayName = displayName;
        }

        public String getDisplayName() {
            return displayName;
        }
    }

    public record InterpretedClue(
            ClueType type,
            String queryTrigger,
            List<String> suggestedCategories,
            List<String> requiredFeatureCodes
    ) {}

    public record ClueEvaluationResult(
            List<String> supportedClues,
            List<String> unsupportedClues,
            int clueScore
    ) {}

    /**
     * Interprets natural language query text into structured clues.
     */
    public List<InterpretedClue> interpretClues(String query) {
        if (query == null || query.isBlank()) {
            return List.of();
        }
        String lower = query.toLowerCase().trim();
        List<InterpretedClue> clues = new ArrayList<>();

        // 1. Peaceful / Quiet / Relaxing Environment
        if (containsAny(lower,
                "peaceful", "quiet", "calm", "relax", "relaxing", "tranquil", "serene", "nature",
                "शांत", "शांति", "सुकून", "নীরব", "শান্ত", "அமைதியான", "ప్రశాంతమైన",
                "शांत", "શાંત", "ਸ਼ਾਂਤ", "ಶಾಂತಿಯುತ", "ശാന്തമായ", "پرسکون", "shant", "sukoon"
        )) {
            clues.add(new InterpretedClue(
                    ClueType.PEACEFUL_ENVIRONMENT,
                    "peaceful atmosphere",
                    List.of("PARK", "LIBRARY", "CAFE"),
                    List.of()
            ));
        }

        // 2. Family Outing / Spending Time With Friends / Hangout
        if (containsAny(lower,
                "family outing", "family-friendly", "family friendly", "family", "spend time with friends",
                "outing with friends", "friends hangout", "hangout with friends", "picnic",
                "परिवार", "दोस्तों", "मित्रों", "पिकनिक", "पारीবারিক", "குடும்ப",
                "కుటుంబ", "कुटुंब", "પરિવાર", "ਪਰਿਵਾਰ", "ಕುಟುಂಬ", "കുടുംബം", "خاندان", "parivar"
        )) {
            clues.add(new InterpretedClue(
                    ClueType.FAMILY_OUTING,
                    "family/friends outing",
                    List.of("PARK", "RESTAURANT", "CAFE", "SHOPPING_MALL"),
                    List.of()
            ));
        }

        // 3. Child-Friendly / Where Children Can Enjoy Themselves
        if (containsAny(lower,
                "children", "child", "kids", "child-friendly", "children can enjoy", "kids can play",
                "playground", "play area",
                "बच्चे", "बच्चों", "বাচ্চা", "குழந்தைகள்", "పిల్లలు", "मुले",
                "બાળકો", "ਬੱਚੇ", "ಮಕ್ಕಳು", "കുട്ടികൾ", "بچے", "bachhe"
        )) {
            clues.add(new InterpretedClue(
                    ClueType.CHILD_FRIENDLY,
                    "child-friendly facilities",
                    List.of("PARK", "SHOPPING_MALL", "THEATER"),
                    List.of()
            ));
        }

        // 4. Suitable for Elderly People / Seniors
        if (containsAny(lower,
                "elderly", "elderly people", "seniors", "senior citizen", "senior citizens", "older people", "old people",
                "बुजुर्ग", "वरिष्ठ नागरिक", "वरिष्ठ", "वयस्क", "বয়স্ক", "மூத்த குடிமக்கள்",
                "వృద్ధులు", "ज्येष्ठ नागरिक", "વૃદ્ધો", "ਬਜ਼ੁਰਗ", "ಹಿರಿಯರು", "മുതിർന്നവർ", "بزرگ", "bujurg"
        )) {
            clues.add(new InterpretedClue(
                    ClueType.ELDERLY_SUITABLE,
                    "suitable for elderly (step-free, seating, handrails)",
                    List.of("PARK", "HOSPITAL", "CLINIC", "LIBRARY", "CAFE"),
                    List.of("STEP_FREE_ENTRANCE", "ENTRANCE_RAMP", "ACCESSIBLE_SEATING", "HANDRAILS")
            ));
        }

        // 5. Without Stairs / No Stairs / Step-Free Access
        if (containsAny(lower,
                "no stairs", "without stairs", "step-free", "step free", "no steps", "level entry", "zero stairs",
                "बिना सीढ़ी", "सीढ़ियों के बिना", "सिड़ियां नहीं", "সিঁড়ি ছাড়া",
                "படிகள் இல்லாமல்", "மெట్లు లేకుండా", "पायऱ्यांशिवाय", "પગથિયાં વિના",
                "ਪੌੜੀਆਂ ਤੋਂ ਬਿਨਾਂ", "ಮೆಟ್ಟಿಲುಗಳಿಲ್ಲದೆ", "പടികളില്ലാതെ", "سیڑھیوں کے بغیر", "bina seedhi"
        )) {
            clues.add(new InterpretedClue(
                    ClueType.STEP_FREE,
                    "step-free / stair-free entrance",
                    List.of(),
                    List.of("STEP_FREE_ENTRANCE", "ENTRANCE_RAMP")
            ));
        }

        // 6. Wheelchair Accessible
        if (containsAny(lower,
                "wheelchair", "wheelchair users", "wheelchair accessible", "wheelchair friendly",
                "व्हीलचेयर", "হুইলচেয়ার", "சக்கர நாற்காலி", "వీల్ చైర్",
                "વ્હીલચેર", "ਵ੍ਹੀਲਚੇਅਰ", "ಗಾಲಿಕುರ್ಚಿ", "വീൽചെയർ", "وہیل چیئر"
        )) {
            clues.add(new InterpretedClue(
                    ClueType.WHEELCHAIR_SUITABLE,
                    "wheelchair access",
                    List.of(),
                    List.of("WHEELCHAIR_ACCESSIBLE_ENTRANCE")
            ));
        }

        return clues;
    }

    /**
     * Extracts suggested categories across all interpreted clues.
     */
    public List<String> getSuggestedCategories(List<InterpretedClue> clues) {
        if (clues == null || clues.isEmpty()) return List.of();
        Set<String> cats = new LinkedHashSet<>();
        for (InterpretedClue c : clues) {
            cats.addAll(c.suggestedCategories());
        }
        return new ArrayList<>(cats);
    }

    /**
     * Extracts required feature codes across all interpreted clues.
     */
    public List<String> getRequiredFeatureCodes(List<InterpretedClue> clues) {
        if (clues == null || clues.isEmpty()) return List.of();
        Set<String> feats = new LinkedHashSet<>();
        for (InterpretedClue c : clues) {
            feats.addAll(c.requiredFeatureCodes());
        }
        return new ArrayList<>(feats);
    }

    /**
     * Checks if user is asking for similar places (e.g. "suggest places similar to this restaurant").
     */
    public boolean isSimilarPlaceQuery(String query) {
        if (query == null || query.isBlank()) return false;
        String lower = query.toLowerCase().trim();
        return containsAny(lower,
                "similar to", "places like", "places similar to", "suggest places similar",
                "like this place", "like this restaurant", "like this hospital", "like this cafe",
                "similar places", "more like this", "similar venues",
                "जैसा", "जैसे स्थान", "के समान", "এর মতো", "অনুরূপ", "போன்ற இடங்கள்",
                "వంటి ప్రదేశాలు", "सारखी ठिकाणे", "જેવા સ્થળો", "ਵਰਗੇ ਸਥਾਨ", "ପରି ସ୍ଥାନ",
                "ನಂತಹ ಸ್ಥಳಗಳು", "സമാനമായ സ്ഥലങ്ങൾ", "جیسے مقامات", "jaisa", "similar"
        );
    }

    /**
     * Extracts potential reference venue name from similarity queries.
     * E.g. "Suggest places similar to AIIMS New Delhi" -> "AIIMS New Delhi"
     */
    public Optional<String> extractSimilarTargetPlaceName(String query) {
        if (query == null || query.isBlank()) return Optional.empty();
        String lower = query.toLowerCase().trim();

        String[] patterns = {
                "similar to\\s+(.+)",
                "places like\\s+(.+)",
                "places similar to\\s+(.+)",
                "suggest places similar to\\s+(.+)",
                "more like\\s+(.+)"
        };

        for (String pat : patterns) {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile(pat, java.util.regex.Pattern.CASE_INSENSITIVE).matcher(lower);
            if (m.find()) {
                String candidate = m.group(1).replaceAll("(?i)\\s+(in|near|around|with).*$", "").trim();
                if (candidate.length() > 2 && !candidate.equalsIgnoreCase("this") && !candidate.equalsIgnoreCase("this place") && !candidate.equalsIgnoreCase("this restaurant")) {
                    return Optional.of(candidate);
                }
            }
        }
        return Optional.empty();
    }

    /**
     * Evaluates a place against interpreted clues strictly using database records.
     * Never assumes or invents compliance.
     */
    public ClueEvaluationResult evaluatePlaceAgainstClues(PlaceDto place, List<InterpretedClue> clues) {
        if (clues == null || clues.isEmpty()) {
            return new ClueEvaluationResult(List.of(), List.of(), 0);
        }

        List<String> supported = new ArrayList<>();
        List<String> unsupported = new ArrayList<>();
        int score = 0;

        String name = place.name() != null ? place.name().toLowerCase() : "";
        String desc = place.description() != null ? place.description().toLowerCase() : "";
        String cat = place.category() != null ? place.category().toUpperCase() : "";

        List<AccessibilityFeatureDto> features = place.features() != null ? place.features() : List.of();

        for (InterpretedClue clue : clues) {
            switch (clue.type()) {
                case PEACEFUL_ENVIRONMENT -> {
                    boolean descMatch = containsAny(desc, "peaceful", "quiet", "calm", "relax", "tranquil", "botanical", "nature", "garden");
                    boolean nameMatch = containsAny(name, "peaceful", "quiet", "garden", "eco", "shanti");
                    boolean catMatch = "LIBRARY".equals(cat);

                    if (descMatch || nameMatch || catMatch) {
                        supported.add("Peaceful environment supported by records (" + (catMatch ? "library facility" : "description") + ")");
                        score += 25;
                    } else {
                        unsupported.add("Atmosphere calmness / quietness is not recorded in database records");
                    }
                }
                case FAMILY_OUTING -> {
                    boolean descMatch = containsAny(desc, "family", "picnic", "friends", "outing", "children", "kids", "group", "park");
                    boolean catMatch = "PARK".equals(cat) || "RESTAURANT".equals(cat) || "SHOPPING_MALL".equals(cat);

                    if (descMatch) {
                        supported.add("Family/friends leisure supported by venue records");
                        score += 25;
                    } else if (catMatch) {
                        supported.add("Category (" + cat.replace('_', ' ') + ") suitable for family outings");
                        score += 15;
                    } else {
                        unsupported.add("Family/group amenities are not audited in database records");
                    }
                }
                case CHILD_FRIENDLY -> {
                    boolean descMatch = containsAny(desc, "children", "kids", "playground", "play area", "fun");
                    if (descMatch) {
                        supported.add("Child-friendly facilities verified in venue description");
                        score += 25;
                    } else {
                        unsupported.add("Child-friendly amenities (e.g. play areas) are unrecorded in database");
                    }
                }
                case ELDERLY_SUITABLE -> {
                    // Evaluates multiple requirements separately
                    List<String> elderlySupportSub = new ArrayList<>();
                    boolean hasStepFree = features.stream().anyMatch(f ->
                            (f.featureType() != null && (f.featureType().name().contains("STEP_FREE") || f.featureType().name().contains("RAMP")))
                            && f.status() == FeatureStatus.AVAILABLE
                    );
                    boolean hasElevator = features.stream().anyMatch(f ->
                            f.featureType() != null && f.featureType().name().contains("ELEVATOR") && f.status() == FeatureStatus.AVAILABLE
                    );
                    boolean hasSeating = features.stream().anyMatch(f ->
                            f.featureType() != null && f.featureType().name().contains("SEATING") && f.status() == FeatureStatus.AVAILABLE
                    ) || containsAny(desc, "bench", "seating", "rest", "resting");

                    if (hasStepFree) elderlySupportSub.add("verified step-free entry");
                    if (hasElevator) elderlySupportSub.add("working elevator");
                    if (hasSeating) elderlySupportSub.add("resting seating");

                    if (!elderlySupportSub.isEmpty()) {
                        supported.add("Senior-friendly features confirmed: " + String.join(", ", elderlySupportSub));
                        score += (elderlySupportSub.size() * 15);
                    } else {
                        unsupported.add("Senior-specific physical ease (seating/step-free) has not been audited yet");
                    }
                }
                case STEP_FREE -> {
                    boolean hasStepFree = features.stream().anyMatch(f ->
                            (f.featureType() != null && (f.featureType().name().contains("STEP_FREE") || f.featureType().name().contains("RAMP")))
                            && f.status() == FeatureStatus.AVAILABLE
                    );
                    if (hasStepFree) {
                        supported.add("Confirmed step-free access / ramp available");
                        score += 30;
                    } else {
                        unsupported.add("Step-free access data is unrecorded (unknown)");
                    }
                }
                case WHEELCHAIR_SUITABLE -> {
                    boolean hasWheelchair = features.stream().anyMatch(f ->
                            f.featureType() != null && f.featureType().name().contains("WHEELCHAIR") && f.status() == FeatureStatus.AVAILABLE
                    );
                    if (hasWheelchair) {
                        supported.add("Verified wheelchair accessibility infrastructure");
                        score += 30;
                    } else {
                        unsupported.add("Wheelchair accessibility infrastructure is unrecorded (unknown)");
                    }
                }
            }
        }

        return new ClueEvaluationResult(supported, unsupported, score);
    }

    private boolean containsAny(String text, String... candidates) {
        if (text == null) return false;
        for (String c : candidates) {
            if (text.contains(c.toLowerCase())) return true;
        }
        return false;
    }
}
