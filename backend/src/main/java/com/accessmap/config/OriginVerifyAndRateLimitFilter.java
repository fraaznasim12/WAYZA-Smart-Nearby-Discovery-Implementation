package com.accessmap.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.lang.NonNull;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.regex.Pattern;

/**
 * Enforces production edge-hardening controls:
 * <ol>
 *   <li>Direct-origin bypass protection via {@code X-Origin-Verify} shared secret when configured
 *       (allowing Cloud Run health probes on {@code /actuator/health/**} and {@code /actuator/info}).</li>
 *   <li>Strict client IP extraction: trusts {@code CF-Connecting-IP} only after successful
 *       {@code X-Origin-Verify} validation (failing closed if missing/invalid), never trusting
 *       arbitrary client-supplied forwarding headers.</li>
 *   <li>Distributed rate limiting with keyed HMAC-SHA256 IP pseudonymization, returning HTTP 429
 *       for quota exceeded and HTTP 503 ({@code RATE_LIMITER_UNAVAILABLE}) on backing-store failure.</li>
 * </ol>
 */
@Component
public class OriginVerifyAndRateLimitFilter extends OncePerRequestFilter {

    static final String ORIGIN_VERIFY_HEADER = "X-Origin-Verify";
    private static final String HMAC_ALGORITHM = "HmacSHA256";
    private static final Pattern IPV4_PATTERN = Pattern.compile(
            "^(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)(\\.(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)){3}$"
    );
    private static final Pattern IPV6_PATTERN = Pattern.compile(
            "^[0-9a-fA-F:]{2,39}$"
    );

    private final DistributedRateLimiterService rateLimiterService;
    private final String originVerifySecret;
    private final byte[] rateLimitHmacKey;
    private final int loginLimitPerMinute;
    private final int registerLimitPerMinute;
    private final int discoverLimitPerMinute;

    public OriginVerifyAndRateLimitFilter(
            DistributedRateLimiterService rateLimiterService,
            String originVerifySecret,
            int loginLimitPerMinute,
            int registerLimitPerMinute,
            int discoverLimitPerMinute) {
        this(rateLimiterService, originVerifySecret, "", loginLimitPerMinute, registerLimitPerMinute, discoverLimitPerMinute);
    }

    @Autowired
    public OriginVerifyAndRateLimitFilter(
            DistributedRateLimiterService rateLimiterService,
            @Value("${accessmap.security.origin-verify-secret:}") String originVerifySecret,
            @Value("${accessmap.security.rate-limit-hash-secret:}") String rateLimitHashSecret,
            @Value("${accessmap.security.rate-limit.login-per-minute:10}") int loginLimitPerMinute,
            @Value("${accessmap.security.rate-limit.register-per-minute:5}") int registerLimitPerMinute,
            @Value("${accessmap.security.rate-limit.discover-per-minute:30}") int discoverLimitPerMinute) {
        this.rateLimiterService = rateLimiterService;
        this.originVerifySecret = originVerifySecret != null ? originVerifySecret.trim() : "";
        this.rateLimitHmacKey = resolveHmacKey(rateLimitHashSecret);
        this.loginLimitPerMinute = loginLimitPerMinute;
        this.registerLimitPerMinute = registerLimitPerMinute;
        this.discoverLimitPerMinute = discoverLimitPerMinute;
    }

    @Override
    protected void doFilterInternal(
            @NonNull HttpServletRequest request,
            @NonNull HttpServletResponse response,
            @NonNull FilterChain filterChain) throws ServletException, IOException {

        String path = request.getRequestURI();
        String method = request.getMethod();

        // Allow Cloud Run / platform health probes without Cloudflare edge header
        boolean isHealthProbe = path.equals("/actuator/health")
                || path.startsWith("/actuator/health/")
                || path.equals("/actuator/info")
                || path.equals("/api/v1/health");

        boolean originSecretConfigured = !originVerifySecret.isEmpty();
        if (originSecretConfigured && !isHealthProbe && !"OPTIONS".equalsIgnoreCase(method)) {
            String provided = request.getHeader(ORIGIN_VERIFY_HEADER);
            if (!constantTimeEquals(originVerifySecret, provided)) {
                writeJsonError(
                        response,
                        HttpStatus.FORBIDDEN,
                        "ORIGIN_VERIFICATION_FAILED",
                        "Direct origin access is not permitted."
                );
                return;
            }
        }

        // Apply distributed rate limiting to sensitive public endpoints
        Integer limit = resolveEndpointLimit(method, path);
        if (limit != null) {
            String clientIp = resolveClientIp(request, originSecretConfigured);
            if (clientIp == null) {
                writeJsonError(
                        response,
                        HttpStatus.FORBIDDEN,
                        "INVALID_CLIENT_IP",
                        "A valid verified client IP header is required."
                );
                return;
            }

            String bucketPrefix = resolveBucketPrefix(path);
            String bucketKey = bucketPrefix + ":" + hashClientIp(clientIp);
            DistributedRateLimiterService.Decision decision = rateLimiterService.checkLimit(bucketKey, limit);
            if (decision == DistributedRateLimiterService.Decision.UNAVAILABLE) {
                writeJsonError(
                        response,
                        HttpStatus.SERVICE_UNAVAILABLE,
                        "RATE_LIMITER_UNAVAILABLE",
                        "Rate limiting service is temporarily unavailable. Please try again shortly."
                );
                return;
            }
            if (decision == DistributedRateLimiterService.Decision.RATE_LIMIT_EXCEEDED) {
                writeRateLimited(response, resolveLimitMessage(path));
                return;
            }
        }

        filterChain.doFilter(request, response);
    }

    private Integer resolveEndpointLimit(String method, String path) {
        if ("POST".equalsIgnoreCase(method) && "/api/v1/auth/login".equals(path)) {
            return loginLimitPerMinute;
        }
        if ("POST".equalsIgnoreCase(method) && "/api/v1/auth/register".equals(path)) {
            return registerLimitPerMinute;
        }
        if ("GET".equalsIgnoreCase(method) && isDiscoveryPath(path)) {
            return discoverLimitPerMinute;
        }
        return null;
    }

    private String resolveBucketPrefix(String path) {
        if ("/api/v1/auth/login".equals(path)) return "auth:login";
        if ("/api/v1/auth/register".equals(path)) return "auth:register";
        return "places:discover";
    }

    private String resolveLimitMessage(String path) {
        if ("/api/v1/auth/login".equals(path)) {
            return "Too many login attempts. Please wait a minute and try again.";
        }
        if ("/api/v1/auth/register".equals(path)) {
            return "Too many registration attempts. Please wait a minute and try again.";
        }
        return "Discovery rate limit exceeded. Please wait a moment before retrying.";
    }

    private boolean isDiscoveryPath(String path) {
        return "/api/v1/places/discover".equals(path)
                || "/api/v1/places/discover/detailed".equals(path)
                || "/api/v1/places/viewport".equals(path);
    }

    /**
     * Resolves client IP safely:
     * <ul>
     *   <li>When Cloudflare origin verification is active and verified, requires a valid
     *       {@code CF-Connecting-IP} literal and returns {@code null} (fail closed) if missing/invalid.</li>
     *   <li>In local/test mode (origin verification disabled), uses {@code request.getRemoteAddr()}
     *       without trusting spoofable forwarding headers.</li>
     * </ul>
     */
    static String resolveClientIp(HttpServletRequest request, boolean verifiedCloudflareEdge) {
        if (verifiedCloudflareEdge) {
            String cfIp = request.getHeader("CF-Connecting-IP");
            if (isValidIpLiteral(cfIp)) {
                return cfIp.trim();
            }
            return null;
        }
        String remote = request.getRemoteAddr();
        return (remote != null && !remote.isBlank()) ? remote.trim() : "unknown";
    }

    static boolean isValidIpLiteral(String candidate) {
        if (candidate == null || candidate.isBlank()) {
            return false;
        }
        String trimmed = candidate.trim();
        if (IPV4_PATTERN.matcher(trimmed).matches()) {
            return true;
        }
        return trimmed.contains(":") && IPV6_PATTERN.matcher(trimmed).matches();
    }

    /**
     * Pseudonymizes client IP using keyed HMAC-SHA256 so raw IP addresses are never persisted.
     */
    String hashClientIp(String clientIp) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(rateLimitHmacKey, HMAC_ALGORITHM));
            byte[] digest = mac.doFinal((clientIp != null ? clientIp : "unknown").getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest, 0, 16);
        } catch (NoSuchAlgorithmException | InvalidKeyException e) {
            throw new IllegalStateException("Unable to compute HMAC-SHA256 for rate limit key", e);
        }
    }

    private static byte[] resolveHmacKey(String configuredSecret) {
        if (configuredSecret != null && !configuredSecret.isBlank()) {
            return configuredSecret.trim().getBytes(StandardCharsets.UTF_8);
        }
        // Ephemeral per-process random key for non-production local/test environments
        byte[] ephemeral = new byte[32];
        new SecureRandom().nextBytes(ephemeral);
        return ephemeral;
    }

    private static boolean constantTimeEquals(String expected, String actual) {
        if (actual == null) {
            return false;
        }
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                actual.getBytes(StandardCharsets.UTF_8)
        );
    }

    private static void writeRateLimited(HttpServletResponse response, String message) throws IOException {
        response.setHeader("Retry-After", "60");
        writeJsonError(response, HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMIT_EXCEEDED", message);
    }

    private static void writeJsonError(
            HttpServletResponse response,
            HttpStatus status,
            String code,
            String message) throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write(
                "{\"success\":false,\"error\":{\"code\":\"" + code + "\",\"message\":\"" + message + "\"}}"
        );
    }
}
