package com.accessmap.config;

import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.Set;

/**
 * Validates critical security configuration at application startup.
 * Fails fast in production if JWT_SECRET or required ORIGIN_VERIFY_SECRET is missing,
 * uses a known placeholder, or lacks sufficient cryptographic length.
 */
@Component
public class ProductionSecurityValidator {

    static final int MIN_JWT_SECRET_BYTES = 32;
    static final int MIN_ORIGIN_VERIFY_BYTES = 16;
    static final int MIN_RATE_LIMIT_HASH_BYTES = 16;
    private static final Set<String> KNOWN_PLACEHOLDER_SECRETS = Set.of(
            "thisisaplaceholdersecretchangeitinproductionnow!!",
            "replace_with_a_secure_random_256_bit_secret_key_in_production",
            "replace_with_random_origin_verify_secret",
            "replace_with_random_rate_limit_hash_secret",
            "changeme",
            "secret",
            "dev-secret"
    );

    private final Environment environment;
    private final String jwtSecret;
    private final boolean enforceProdChecks;
    private final boolean requireOriginVerify;
    private final String originVerifySecret;
    private final String rateLimitHashSecret;

    public ProductionSecurityValidator(
            Environment environment,
            @Value("${accessmap.jwt.secret:}") String jwtSecret,
            @Value("${accessmap.security.enforce-prod-checks:false}") boolean enforceProdChecks,
            @Value("${accessmap.security.require-origin-verify:false}") boolean requireOriginVerify,
            @Value("${accessmap.security.origin-verify-secret:}") String originVerifySecret,
            @Value("${accessmap.security.rate-limit-hash-secret:}") String rateLimitHashSecret) {
        this.environment = environment;
        this.jwtSecret = jwtSecret;
        this.enforceProdChecks = enforceProdChecks;
        this.requireOriginVerify = requireOriginVerify;
        this.originVerifySecret = originVerifySecret;
        this.rateLimitHashSecret = rateLimitHashSecret;
    }

    @PostConstruct
    public void validate() {
        boolean isProd = enforceProdChecks || (environment != null && environment.matchesProfiles("prod"));
        if (!isProd) {
            return;
        }
        validateJwtSecret(jwtSecret);
        validateRateLimitHashSecret(rateLimitHashSecret);
        if (requireOriginVerify) {
            validateOriginVerifySecret(originVerifySecret);
        }
    }

    /**
     * Validates that the configured JWT signing secret is suitable for production.
     */
    public static void validateJwtSecret(String secret) {
        validateSecret(secret, "JWT_SECRET", MIN_JWT_SECRET_BYTES);
    }

    /**
     * Validates that ORIGIN_VERIFY_SECRET is set and non-trivial when origin verification is required.
     */
    public static void validateOriginVerifySecret(String secret) {
        validateSecret(secret, "ORIGIN_VERIFY_SECRET", MIN_ORIGIN_VERIFY_BYTES);
    }

    /**
     * Validates that RATE_LIMIT_HASH_SECRET is set and non-trivial for HMAC-SHA256 IP pseudonymization.
     */
    public static void validateRateLimitHashSecret(String secret) {
        validateSecret(secret, "RATE_LIMIT_HASH_SECRET", MIN_RATE_LIMIT_HASH_BYTES);
    }

    private static void validateSecret(String secret, String name, int minBytes) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException(
                    "SECURITY ERROR: " + name + " must be set to a cryptographically random >= " + minBytes + "-byte secret in production.");
        }
        String trimmed = secret.trim();
        String lower = trimmed.toLowerCase();
        if (KNOWN_PLACEHOLDER_SECRETS.contains(lower) || lower.contains("placeholder") || lower.startsWith("replace_with_")) {
            throw new IllegalStateException(
                    "SECURITY ERROR: Placeholder " + name + " detected in production. Generate a random secret (e.g. openssl rand -base64 48).");
        }
        byte[] keyBytes = trimmed.getBytes(StandardCharsets.UTF_8);
        if (keyBytes.length < minBytes) {
            throw new IllegalStateException(
                    "SECURITY ERROR: " + name + " must be at least " + minBytes + " bytes in production; found " + keyBytes.length + " bytes.");
        }
        long distinctChars = trimmed.chars().distinct().count();
        if (distinctChars < 8) {
            throw new IllegalStateException(
                    "SECURITY ERROR: " + name + " has insufficient entropy (too few distinct characters) for production.");
        }
    }
}
