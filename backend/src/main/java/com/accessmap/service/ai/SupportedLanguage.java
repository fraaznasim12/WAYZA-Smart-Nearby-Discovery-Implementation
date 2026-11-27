package com.accessmap.service.ai;

import lombok.Getter;

/**
 * Stage 1C: 13 Target Language Modes for AccessMap Multilingual AI.
 * Supports native scripts, Romanized Indian input, and mixed Hindi-English (Hinglish).
 */
@Getter
public enum SupportedLanguage {
    HINDI("hi", "Hindi", "हिन्दी", "Devanagari", false),
    BENGALI("bn", "Bengali", "বাংলা", "Bengali", false),
    ODIA("or", "Odia", "ଓଡ଼ିଆ", "Odia", false),
    TAMIL("ta", "Tamil", "தமிழ்", "Tamil", false),
    TELUGU("te", "Telugu", "తెలుగు", "Telugu", false),
    MARATHI("mr", "Marathi", "मराठी", "Devanagari", false),
    GUJARATI("gu", "Gujarati", "ગુજરાતી", "Gujarati", false),
    PUNJABI("pa", "Punjabi", "ਪੰਜਾਬੀ", "Gurmukhi", false),
    KANNADA("kn", "Kannada", "ಕನ್ನಡ", "Kannada", false),
    MALAYALAM("ml", "Malayalam", "മലയാളം", "Malayalam", false),
    URDU("ur", "Urdu", "اردو", "Arabic", true),
    ENGLISH("en", "English", "English", "Latin", false),
    HINGLISH("hinglish", "Hinglish", "Hinglish", "Latin", false);

    private final String code;
    private final String displayName;
    private final String nativeName;
    private final String script;
    private final boolean rightToLeft;

    SupportedLanguage(String code, String displayName, String nativeName, String script, boolean rightToLeft) {
        this.code = code;
        this.displayName = displayName;
        this.nativeName = nativeName;
        this.script = script;
        this.rightToLeft = rightToLeft;
    }

    /**
     * Resolves language mode from a code or string identifier.
     */
    public static SupportedLanguage fromCode(String code) {
        if (code == null || code.isBlank() || "auto".equalsIgnoreCase(code.trim())) {
            return null;
        }
        String clean = code.trim().toLowerCase();
        for (SupportedLanguage lang : values()) {
            if (lang.code.equalsIgnoreCase(clean) ||
                lang.name().equalsIgnoreCase(clean) ||
                lang.displayName.equalsIgnoreCase(clean) ||
                lang.nativeName.equalsIgnoreCase(clean)) {
                return lang;
            }
        }
        // Common aliases
        if ("hi-latn".equalsIgnoreCase(clean) || "hinglish".equalsIgnoreCase(clean) || "romanized-hindi".equalsIgnoreCase(clean)) {
            return HINGLISH;
        }
        if ("odia".equalsIgnoreCase(clean) || "oriya".equalsIgnoreCase(clean) || "ori".equalsIgnoreCase(clean)) {
            return ODIA;
        }
        if ("punjabi".equalsIgnoreCase(clean) || "panjabi".equalsIgnoreCase(clean)) {
            return PUNJABI;
        }
        if ("bangla".equalsIgnoreCase(clean)) {
            return BENGALI;
        }
        return null;
    }

    public boolean isIndianLanguage() {
        return this != ENGLISH;
    }
}

