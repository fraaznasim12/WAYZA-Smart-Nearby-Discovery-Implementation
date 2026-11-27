package com.accessmap.service.ai;

import org.springframework.stereotype.Service;

import java.util.*;
import java.util.regex.Pattern;

/**
 * Stage 1C: Language and Script Detection Service for AccessMap.
 * Accurately detects 13 language modes:
 * Hindi, Bengali, Odia, Tamil, Telugu, Marathi, Gujarati, Punjabi,
 * Kannada, Malayalam, Urdu, English, and Hinglish.
 */
@Service
public class LanguageDetectionService {

    // Native Script Regex Patterns
    private static final Pattern BENGALI_SCRIPT = Pattern.compile("[\\u0980-\\u09FF]");
    private static final Pattern ODIA_SCRIPT = Pattern.compile("[\\u0B00-\\u0B7F]");
    private static final Pattern TAMIL_SCRIPT = Pattern.compile("[\\u0B80-\\u0BFF]");
    private static final Pattern TELUGU_SCRIPT = Pattern.compile("[\\u0C00-\\u0C7F]");
    private static final Pattern GUJARATI_SCRIPT = Pattern.compile("[\\u0A80-\\u0AFF]");
    private static final Pattern GURMUKHI_SCRIPT = Pattern.compile("[\\u0A00-\\u0A7F]");
    private static final Pattern KANNADA_SCRIPT = Pattern.compile("[\\u0C80-\\u0CFF]");
    private static final Pattern MALAYALAM_SCRIPT = Pattern.compile("[\\u0D00-\\u0D7F]");
    private static final Pattern ARABIC_URDU_SCRIPT = Pattern.compile("[\\u0600-\\u06FF\\u0750-\\u077F\\uFB50-\\uFDFF\\uFE70-\\uFEFF]");
    private static final Pattern DEVANAGARI_SCRIPT = Pattern.compile("[\\u0900-\\u097F]");

    // Distinctive Marathi markers in Devanagari
    private static final Pattern MARATHI_DISTINCTIVE_LETTER = Pattern.compile("[\\u0933]"); // ळ
    private static final Set<String> MARATHI_WORDS = Set.of(
            "आहे", "नाही", "नाहीत", "काय", "कुठे", "कसा", "कशी", "येथे", "प्रवेश", "रुग्णालय",
            "दवाखाना", "शौचालय", "सुविधा", "चाकखुर्ची", "माहिती", "सांगा", "करा", "होय", "आहेत",
            "शोध", "शोधा", "मध्ये", "कडे", "आणि", "किंवा"
    );

    // Common Hinglish / Romanized Hindi keywords
    private static final Set<String> HINGLISH_KEYWORDS = Set.of(
            "kya", "hai", "hain", "kahan", "kaha", "kaise", "batao", "bataiye", "chahiye", "milega",
            "mil", "sakta", "sakti", "dekhna", "mera", "meri", "mere", "mujhe", "aap", "hum", "nahi",
            "kidhar", "dikhao", "suno", "theek", "accha", "kripya", "zaroorat", "shauchalay", "dawa",
            "aspataal", "aspatal", "ka", "ki", "ke", "ko", "se", "mein", "par", "aur", "ya",
            "karein", "hoga", "hogi", "bhi", "toh", "ye", "yeh", "woh", "vahan", "yahan"
    );

    // Romanized Regional Language markers
    private static final Set<String> ROMANIZED_BENGALI = Set.of("kothay", "ache", "achhe", "bhalo", "shondhan", "ashpatal", "khujun", "dekhun");
    private static final Set<String> ROMANIZED_TAMIL = Set.of("enge", "irukku", "eppadi", "maruthuvamanai", "solla", "paarunga");
    private static final Set<String> ROMANIZED_TELUGU = Set.of("ekkada", "undi", "undha", "ela", "aasupatri", "cheppandi", "chudandi");
    private static final Set<String> ROMANIZED_MARATHI = Set.of("kuthe", "aahe", "nahi", "dawakana", "sang", "dakhav", "madhe");

    /**
     * Detects the effective language mode from the user query and an optional explicit preference.
     *
     * @param query Raw natural language query
     * @param preferredLanguage Optional explicit preference code passed by the client
     * @return Resolved SupportedLanguage
     */
    public SupportedLanguage detectLanguage(String query, String preferredLanguage) {
        // 1. Check explicit user preference parameter
        if (preferredLanguage != null && !preferredLanguage.isBlank()) {
            SupportedLanguage explicit = SupportedLanguage.fromCode(preferredLanguage);
            if (explicit != null) {
                return explicit;
            }
        }

        if (query == null || query.isBlank()) {
            return SupportedLanguage.ENGLISH;
        }

        String trimmed = query.trim();
        String lower = trimmed.toLowerCase();

        // 2. Check explicit in-query instructions (e.g. "reply in hindi", "answer in tamil")
        SupportedLanguage inQueryExplicit = detectExplicitLanguageInText(lower);
        if (inQueryExplicit != null) {
            return inQueryExplicit;
        }

        // 3. Native Script Detection
        if (BENGALI_SCRIPT.matcher(trimmed).find()) {
            return SupportedLanguage.BENGALI;
        }
        if (ODIA_SCRIPT.matcher(trimmed).find()) {
            return SupportedLanguage.ODIA;
        }
        if (TAMIL_SCRIPT.matcher(trimmed).find()) {
            return SupportedLanguage.TAMIL;
        }
        if (TELUGU_SCRIPT.matcher(trimmed).find()) {
            return SupportedLanguage.TELUGU;
        }
        if (GUJARATI_SCRIPT.matcher(trimmed).find()) {
            return SupportedLanguage.GUJARATI;
        }
        if (GURMUKHI_SCRIPT.matcher(trimmed).find()) {
            return SupportedLanguage.PUNJABI;
        }
        if (KANNADA_SCRIPT.matcher(trimmed).find()) {
            return SupportedLanguage.KANNADA;
        }
        if (MALAYALAM_SCRIPT.matcher(trimmed).find()) {
            return SupportedLanguage.MALAYALAM;
        }
        if (ARABIC_URDU_SCRIPT.matcher(trimmed).find()) {
            return SupportedLanguage.URDU;
        }

        // Devanagari: Distinguish Marathi from Hindi
        if (DEVANAGARI_SCRIPT.matcher(trimmed).find()) {
            if (isMarathiDevanagari(trimmed)) {
                return SupportedLanguage.MARATHI;
            }
            return SupportedLanguage.HINDI;
        }

        // 4. Latin Script: Check Romanized Indian Languages & Hinglish
        String[] tokens = lower.replaceAll("[^a-zA-Z0-9\\s]", " ").split("\\s+");
        int hinglishMatches = 0;
        int romanizedBengaliMatches = 0;
        int romanizedTamilMatches = 0;
        int romanizedTeluguMatches = 0;
        int romanizedMarathiMatches = 0;

        for (String token : tokens) {
            if (token.isBlank()) continue;
            if (HINGLISH_KEYWORDS.contains(token)) hinglishMatches++;
            if (ROMANIZED_BENGALI.contains(token)) romanizedBengaliMatches++;
            if (ROMANIZED_TAMIL.contains(token)) romanizedTamilMatches++;
            if (ROMANIZED_TELUGU.contains(token)) romanizedTeluguMatches++;
            if (ROMANIZED_MARATHI.contains(token)) romanizedMarathiMatches++;
        }

        if (romanizedBengaliMatches >= 2) return SupportedLanguage.BENGALI;
        if (romanizedTamilMatches >= 2) return SupportedLanguage.TAMIL;
        if (romanizedTeluguMatches >= 2) return SupportedLanguage.TELUGU;
        if (romanizedMarathiMatches >= 2) return SupportedLanguage.MARATHI;

        // If at least one distinct Hinglish marker or conversational particle is used
        if (hinglishMatches >= 1) {
            return SupportedLanguage.HINGLISH;
        }

        // Default to English for general Latin script input
        return SupportedLanguage.ENGLISH;
    }

    private SupportedLanguage detectExplicitLanguageInText(String lower) {
        if (lower.contains("in hindi") || lower.contains("hindi mein") || lower.contains("hindi me")) return SupportedLanguage.HINDI;
        if (lower.contains("in bengali") || lower.contains("in bangla") || lower.contains("bangla te")) return SupportedLanguage.BENGALI;
        if (lower.contains("in odia") || lower.contains("in oriya")) return SupportedLanguage.ODIA;
        if (lower.contains("in tamil") || lower.contains("tamilil")) return SupportedLanguage.TAMIL;
        if (lower.contains("in telugu") || lower.contains("telugulo")) return SupportedLanguage.TELUGU;
        if (lower.contains("in marathi") || lower.contains("marathit")) return SupportedLanguage.MARATHI;
        if (lower.contains("in gujarati") || lower.contains("gujaratima")) return SupportedLanguage.GUJARATI;
        if (lower.contains("in punjabi") || lower.contains("punjabivich")) return SupportedLanguage.PUNJABI;
        if (lower.contains("in kannada") || lower.contains("kannadadalli")) return SupportedLanguage.KANNADA;
        if (lower.contains("in malayalam") || lower.contains("malayalathil")) return SupportedLanguage.MALAYALAM;
        if (lower.contains("in urdu") || lower.contains("urdu mein")) return SupportedLanguage.URDU;
        if (lower.contains("in hinglish") || lower.contains("hinglish mein")) return SupportedLanguage.HINGLISH;
        if (lower.contains("in english")) return SupportedLanguage.ENGLISH;
        return null;
    }

    private boolean isMarathiDevanagari(String text) {
        if (MARATHI_DISTINCTIVE_LETTER.matcher(text).find()) {
            return true;
        }
        String[] words = text.split("\\s+");
        for (String w : words) {
            String clean = w.replaceAll("[^\\u0900-\\u097F]", "");
            if (MARATHI_WORDS.contains(clean)) {
                return true;
            }
        }
        return false;
    }
}

