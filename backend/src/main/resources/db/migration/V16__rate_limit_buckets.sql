-- =============================================================================
-- V16__rate_limit_buckets.sql
-- Distributed Rate Limiting Buckets for Multi-Instance Cloud Run Deployments
-- =============================================================================
-- Additive, non-destructive migration supporting PostgreSQL-backed rate limits
-- across multiple stateless Cloud Run instances without requiring Redis.
-- =============================================================================

CREATE TABLE IF NOT EXISTS rate_limit_buckets (
    bucket_key      VARCHAR(255) PRIMARY KEY,
    window_start_ms BIGINT       NOT NULL,
    request_count   INTEGER      NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_rate_limit_buckets_window
    ON rate_limit_buckets (window_start_ms);
