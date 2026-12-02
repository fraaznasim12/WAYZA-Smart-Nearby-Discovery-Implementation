package com.accessmap.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Multi-instance rate limiter backed by PostgreSQL (`rate_limit_buckets`) in production
 * so limits are shared across all Cloud Run instances, with an in-memory fallback
 * strictly for non-production (local/H2 test) environments.
 *
 * <p>In production, database failures fail closed with {@link Decision#UNAVAILABLE} (HTTP 503)
 * rather than silently downgrading to per-instance in-memory counters or misreporting
 * infrastructure outages as user quota violations (HTTP 429).
 */
@Service
@Slf4j
public class DistributedRateLimiterService {

    public enum Decision {
        ALLOWED,
        RATE_LIMIT_EXCEEDED,
        UNAVAILABLE
    }

    private static final long WINDOW_MS = 60_000L;
    private static final long RETENTION_MS = 5 * 60_000L;
    private static final int CLEANUP_INTERVAL_REQUESTS = 100;

    private final JdbcTemplate jdbcTemplate;
    private final Environment environment;
    private final boolean enforceProdChecks;
    private volatile Boolean isPostgres;
    private final Map<String, WindowCounter> inMemoryBuckets = new ConcurrentHashMap<>();
    private final AtomicInteger requestCounter = new AtomicInteger(0);

    public DistributedRateLimiterService(@Autowired(required = false) JdbcTemplate jdbcTemplate) {
        this(jdbcTemplate, null, false);
    }

    @Autowired
    public DistributedRateLimiterService(
            @Autowired(required = false) JdbcTemplate jdbcTemplate,
            @Autowired(required = false) Environment environment,
            @Value("${accessmap.security.enforce-prod-checks:false}") boolean enforceProdChecks) {
        this.jdbcTemplate = jdbcTemplate;
        this.environment = environment;
        this.enforceProdChecks = enforceProdChecks;
    }

    /**
     * Evaluates whether a request for the given bucket key is within the allowed per-minute limit.
     */
    public Decision checkLimit(String bucketKey, int maxRequestsPerMinute) {
        if (maxRequestsPerMinute <= 0) {
            return Decision.ALLOWED;
        }
        long now = System.currentTimeMillis();
        long windowStart = (now / WINDOW_MS) * WINDOW_MS;
        boolean isProd = enforceProdChecks || (environment != null && environment.matchesProfiles("prod"));

        if (isPostgresDatabase()) {
            try {
                Integer count = jdbcTemplate.queryForObject(
                        """
                        INSERT INTO rate_limit_buckets (bucket_key, window_start_ms, request_count)
                        VALUES (?, ?, 1)
                        ON CONFLICT (bucket_key) DO UPDATE
                        SET request_count = CASE
                                WHEN rate_limit_buckets.window_start_ms = EXCLUDED.window_start_ms
                                    THEN rate_limit_buckets.request_count + 1
                                ELSE 1
                            END,
                            window_start_ms = EXCLUDED.window_start_ms
                        RETURNING request_count
                        """,
                        Integer.class,
                        bucketKey,
                        windowStart
                );
                if (requestCounter.incrementAndGet() % CLEANUP_INTERVAL_REQUESTS == 0) {
                    cleanupExpiredPostgresBuckets(now - RETENTION_MS);
                }
                if (count == null) {
                    if (isProd) {
                        log.error("PostgreSQL rate limit query returned null count in production; failing closed.");
                        return Decision.UNAVAILABLE;
                    }
                    return Decision.ALLOWED;
                }
                return count <= maxRequestsPerMinute ? Decision.ALLOWED : Decision.RATE_LIMIT_EXCEEDED;
            } catch (Exception e) {
                if (isProd) {
                    log.error("PostgreSQL rate limit check failed in production; failing closed with 503: {}", e.getMessage());
                    return Decision.UNAVAILABLE;
                }
                log.warn("PostgreSQL rate limit check failed in non-prod environment, using in-memory fallback: {}",
                        e.getMessage());
            }
        } else if (isProd) {
            log.error("PostgreSQL datasource is required for distributed rate limiting in production; failing closed with 503.");
            return Decision.UNAVAILABLE;
        }

        return tryConsumeInMemory(bucketKey, windowStart, maxRequestsPerMinute)
                ? Decision.ALLOWED
                : Decision.RATE_LIMIT_EXCEEDED;
    }

    private void cleanupExpiredPostgresBuckets(long cutoffWindowMs) {
        try {
            jdbcTemplate.update("DELETE FROM rate_limit_buckets WHERE window_start_ms < ?", cutoffWindowMs);
        } catch (Exception e) {
            log.debug("Rate limit bucket cleanup skipped: {}", e.getMessage());
        }
    }

    private boolean tryConsumeInMemory(String bucketKey, long windowStart, int maxRequestsPerMinute) {
        if (inMemoryBuckets.size() > 10_000) {
            inMemoryBuckets.entrySet().removeIf(entry -> entry.getValue().windowStart < windowStart);
        }
        WindowCounter updated = inMemoryBuckets.compute(bucketKey, (k, existing) -> {
            if (existing == null || existing.windowStart != windowStart) {
                return new WindowCounter(windowStart, 1);
            }
            return new WindowCounter(windowStart, existing.count + 1);
        });
        return updated.count <= maxRequestsPerMinute;
    }

    private boolean isPostgresDatabase() {
        if (isPostgres != null) {
            return isPostgres;
        }
        if (jdbcTemplate == null) {
            isPostgres = false;
            return false;
        }
        DataSource ds = jdbcTemplate.getDataSource();
        if (ds == null) {
            isPostgres = false;
            return false;
        }
        try (Connection conn = ds.getConnection()) {
            String product = conn.getMetaData().getDatabaseProductName();
            isPostgres = product != null && product.toLowerCase().contains("postgresql");
        } catch (Exception e) {
            isPostgres = false;
        }
        return isPostgres;
    }

    private record WindowCounter(long windowStart, int count) {}
}
