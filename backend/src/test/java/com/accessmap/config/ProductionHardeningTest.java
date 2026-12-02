package com.accessmap.config;

import com.accessmap.ai.AiRateLimiterService;
import com.accessmap.ai.OpenAiCompatibleAiClient;
import com.accessmap.ai.RuleBasedFallbackAiClient;
import com.accessmap.exception.AiServiceUnavailableException;
import com.accessmap.repository.AccessibilityReportRepository;
import com.accessmap.repository.PlaceRepository;
import com.accessmap.service.*;
import com.accessmap.service.ai.ClueInterpretationService;
import com.accessmap.service.ai.LanguageDetectionService;
import com.accessmap.service.ai.MultilingualResponseService;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ProductionHardeningTest {

    @Test
    @DisplayName("JWT validator rejects blank, placeholder, short, and low-entropy secrets")
    void testJwtSecretValidationRejectsWeakSecrets() {
        assertThatThrownBy(() -> ProductionSecurityValidator.validateJwtSecret(null))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> ProductionSecurityValidator.validateJwtSecret("ThisIsAPlaceholderSecretChangeItInProductionNow!!"))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> ProductionSecurityValidator.validateJwtSecret("replace_with_a_secure_random_256_bit_secret_key_in_production"))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> ProductionSecurityValidator.validateJwtSecret("short-secret-123"))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> ProductionSecurityValidator.validateJwtSecret("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"))
                .isInstanceOf(IllegalStateException.class);

        assertThatCode(() -> ProductionSecurityValidator.validateJwtSecret(
                "9f8e7d6c5b4a39281726354453627180abcdef1234567890"))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("ORIGIN_VERIFY_SECRET and RATE_LIMIT_HASH_SECRET validators reject missing, placeholder, and short secrets")
    void testOriginVerifyAndRateLimitHashSecretValidation() {
        assertThatThrownBy(() -> ProductionSecurityValidator.validateOriginVerifySecret(null))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> ProductionSecurityValidator.validateOriginVerifySecret("replace_with_random_origin_verify_secret"))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> ProductionSecurityValidator.validateOriginVerifySecret("too-short"))
                .isInstanceOf(IllegalStateException.class);

        assertThatThrownBy(() -> ProductionSecurityValidator.validateRateLimitHashSecret(null))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> ProductionSecurityValidator.validateRateLimitHashSecret("replace_with_random_rate_limit_hash_secret"))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> ProductionSecurityValidator.validateRateLimitHashSecret("short"))
                .isInstanceOf(IllegalStateException.class);

        assertThatCode(() -> ProductionSecurityValidator.validateOriginVerifySecret("cf-origin-secret-9a8b7c6d5e4f"))
                .doesNotThrowAnyException();
        assertThatCode(() -> ProductionSecurityValidator.validateRateLimitHashSecret("hmac-rate-limit-key-9a8b7c6d5e4f"))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Production rate limiter returns UNAVAILABLE (HTTP 503) instead of 429 or in-memory fallback when PostgreSQL is unavailable")
    void testRateLimiterReturns503UnavailableInProdWithoutPostgres() throws Exception {
        MockEnvironment prodEnv = new MockEnvironment();
        prodEnv.setActiveProfiles("prod");
        DistributedRateLimiterService prodLimiter = new DistributedRateLimiterService(null, prodEnv, true);

        assertThat(prodLimiter.checkLimit("auth:login:hashed", 10))
                .isEqualTo(DistributedRateLimiterService.Decision.UNAVAILABLE);

        OriginVerifyAndRateLimitFilter filter = new OriginVerifyAndRateLimitFilter(
                prodLimiter, "cf-origin-secret-9a8b7c6d5e4f", "hmac-rate-limit-key-9a8b7c6d5e4f", 10, 5, 30);
        FilterChain chain = mock(FilterChain.class);

        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        req.addHeader("X-Origin-Verify", "cf-origin-secret-9a8b7c6d5e4f");
        req.addHeader("CF-Connecting-IP", "203.0.113.10");
        MockHttpServletResponse res = new MockHttpServletResponse();
        filter.doFilter(req, res, chain);

        assertThat(res.getStatus()).isEqualTo(503);
        assertThat(res.getContentAsString()).contains("RATE_LIMITER_UNAVAILABLE");
        assertThat(res.getHeader("Retry-After")).isNull();
    }

    @Test
    @DisplayName("Verified Cloudflare requests missing valid CF-Connecting-IP fail closed without trusting X-Forwarded-For")
    void testClientIpFailsClosedWhenVerifiedCloudflareMissingCfHeader() throws Exception {
        DistributedRateLimiterService limiter = new DistributedRateLimiterService(null);
        OriginVerifyAndRateLimitFilter filter = new OriginVerifyAndRateLimitFilter(
                limiter, "cf-origin-secret-9a8b7c6d5e4f", "hmac-rate-limit-key-9a8b7c6d5e4f", 10, 5, 30);
        FilterChain chain = mock(FilterChain.class);

        MockHttpServletRequest missingCfIp = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        missingCfIp.addHeader("X-Origin-Verify", "cf-origin-secret-9a8b7c6d5e4f");
        missingCfIp.addHeader("X-Forwarded-For", "198.51.100.22");
        MockHttpServletResponse res = new MockHttpServletResponse();
        filter.doFilter(missingCfIp, res, chain);

        assertThat(res.getStatus()).isEqualTo(403);
        assertThat(res.getContentAsString()).contains("INVALID_CLIENT_IP");
    }

    @Test
    @DisplayName("Client IP resolution ignores forwarding headers in local mode and uses keyed HMAC-SHA256")
    void testClientIpResolutionAndKeyedHmac() {
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.addHeader("CF-Connecting-IP", "1.2.3.4");
        req.addHeader("X-Forwarded-For", "9.9.9.9, 198.51.100.22");
        req.setRemoteAddr("127.0.0.1");

        // Local/test mode (verifiedCloudflareEdge=false) ignores forwarding headers and uses remoteAddr
        assertThat(OriginVerifyAndRateLimitFilter.resolveClientIp(req, false)).isEqualTo("127.0.0.1");
        // Verified Cloudflare mode trusts valid CF-Connecting-IP
        assertThat(OriginVerifyAndRateLimitFilter.resolveClientIp(req, true)).isEqualTo("1.2.3.4");

        // Keyed HMAC-SHA256 depends on secret key and never leaks raw IP
        DistributedRateLimiterService limiter = new DistributedRateLimiterService(null);
        OriginVerifyAndRateLimitFilter f1 = new OriginVerifyAndRateLimitFilter(
                limiter, "", "secret-key-one-1234567890", 10, 5, 30);
        OriginVerifyAndRateLimitFilter f2 = new OriginVerifyAndRateLimitFilter(
                limiter, "", "secret-key-two-1234567890", 10, 5, 30);

        String h1 = f1.hashClientIp("198.51.100.22");
        String h2 = f2.hashClientIp("198.51.100.22");
        assertThat(h1).hasSize(32).doesNotContain("198.51.100.22").isNotEqualTo(h2);
    }

    @Test
    @DisplayName("MediaStorageService fails fast when remote storage is required but local/auto or dev defaults are configured")
    void testRemoteStorageValidationRejectsLocalAndDefaults() {
        assertThatThrownBy(() -> MediaStorageService.validateRemoteStorageSettings(
                "local", "https://acct.r2.cloudflarestorage.com", "key", "secret", "bucket"))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> MediaStorageService.validateRemoteStorageSettings(
                "auto", "https://acct.r2.cloudflarestorage.com", "key", "secret", "bucket"))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> MediaStorageService.validateRemoteStorageSettings(
                "s3", "http://localhost:9000", "key", "secret", "bucket"))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> MediaStorageService.validateRemoteStorageSettings(
                "s3", "https://acct.r2.cloudflarestorage.com", "accessmap_minio", "secret", "bucket"))
                .isInstanceOf(IllegalStateException.class);

        assertThatCode(() -> MediaStorageService.validateRemoteStorageSettings(
                "s3", "https://123456.r2.cloudflarestorage.com", "r2_access_key", "r2_secret_key", "accessmap-media"))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("OriginVerifyAndRateLimitFilter blocks direct origin bypass when secret is configured and allows health probes")
    void testOriginVerifyBlocksDirectBypassAndAllowsHealthProbes() throws Exception {
        DistributedRateLimiterService limiter = new DistributedRateLimiterService(null);
        OriginVerifyAndRateLimitFilter filter = new OriginVerifyAndRateLimitFilter(
                limiter, "super-secret-edge-token", "hmac-rate-limit-key-9a8b7c6d5e4f", 10, 5, 30);

        FilterChain chain = mock(FilterChain.class);

        MockHttpServletRequest badReq = new MockHttpServletRequest("GET", "/api/v1/places/discover");
        MockHttpServletResponse badRes = new MockHttpServletResponse();
        filter.doFilter(badReq, badRes, chain);
        assertThat(badRes.getStatus()).isEqualTo(403);
        assertThat(badRes.getContentAsString()).contains("ORIGIN_VERIFICATION_FAILED");

        MockHttpServletRequest healthReq = new MockHttpServletRequest("GET", "/actuator/health/liveness");
        MockHttpServletResponse healthRes = new MockHttpServletResponse();
        filter.doFilter(healthReq, healthRes, chain);
        assertThat(healthRes.getStatus()).isEqualTo(200);

        MockHttpServletRequest okReq = new MockHttpServletRequest("GET", "/api/v1/places/discover");
        okReq.addHeader("X-Origin-Verify", "super-secret-edge-token");
        okReq.addHeader("CF-Connecting-IP", "203.0.113.55");
        MockHttpServletResponse okRes = new MockHttpServletResponse();
        filter.doFilter(okReq, okRes, chain);
        assertThat(okRes.getStatus()).isEqualTo(200);
    }

    @Test
    @DisplayName("OriginVerifyAndRateLimitFilter returns 429 with Retry-After when quota is exceeded")
    void testRateLimitingReturns429WhenQuotaExceeded() throws Exception {
        DistributedRateLimiterService limiter = new DistributedRateLimiterService(null);
        OriginVerifyAndRateLimitFilter filter = new OriginVerifyAndRateLimitFilter(
                limiter, "", "hmac-rate-limit-key-9a8b7c6d5e4f", 2, 1, 2);
        FilterChain chain = mock(FilterChain.class);

        for (int i = 0; i < 2; i++) {
            MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/auth/login");
            req.setRemoteAddr("203.0.113.10");
            MockHttpServletResponse res = new MockHttpServletResponse();
            filter.doFilter(req, res, chain);
            assertThat(res.getStatus()).isEqualTo(200);
        }

        MockHttpServletRequest blockedReq = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        blockedReq.setRemoteAddr("203.0.113.10");
        MockHttpServletResponse blockedRes = new MockHttpServletResponse();
        filter.doFilter(blockedReq, blockedRes, chain);
        assertThat(blockedRes.getStatus()).isEqualTo(429);
        assertThat(blockedRes.getHeader("Retry-After")).isEqualTo("60");
        assertThat(blockedRes.getContentAsString()).contains("RATE_LIMIT_EXCEEDED");
    }

    @Test
    @DisplayName("AiAssistantService rejects requests in prod profile when live OpenAI-compatible provider is unconfigured")
    void testAiDisabledOrMockRejectedInProd() {
        AiConfigProperties props = new AiConfigProperties();
        props.setEnabled(false);

        OpenAiCompatibleAiClient openAiClient = mock(OpenAiCompatibleAiClient.class);
        when(openAiClient.isAvailable()).thenReturn(false);

        AiAssistantService service = new AiAssistantService(
                props, openAiClient, new RuleBasedFallbackAiClient(), new AiRateLimiterService(props),
                mock(PlaceService.class), mock(AccessibilityService.class),
                mock(PlaceRepository.class), mock(AccessibilityReportRepository.class),
                new IndianLocationService(), new RecommendationBuilderService(),
                new ObjectMapper(), new LanguageDetectionService(),
                new MultilingualResponseService(), new ClueInterpretationService(),
                mock(PlaceDiscoveryService.class)
        );
        ReflectionTestUtils.setField(service, "environment", new MockEnvironment().withProperty("dummy", "1"));

        assertThatThrownBy(() -> service.chat(new com.accessmap.dto.ai.AiChatRequest("Find hospitals", null, null, null, null), "k1"))
                .isInstanceOf(AiServiceUnavailableException.class);

        props.setEnabled(true);
        MockEnvironment prodEnv = new MockEnvironment();
        prodEnv.setActiveProfiles("prod");
        ReflectionTestUtils.setField(service, "environment", prodEnv);

        assertThatThrownBy(() -> service.chat(new com.accessmap.dto.ai.AiChatRequest("Find hospitals", null, null, null, null), "k2"))
                .isInstanceOf(AiServiceUnavailableException.class);
    }
}
