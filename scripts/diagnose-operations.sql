-- PostgreSQL V9+ only. Read-only; no HTTP fetch, acknowledgement, or recovery trigger.
-- Counts and byte totals share one snapshot. Physical sizes can change during the query.
\set ON_ERROR_STOP on
\pset pager off
\timing on
BEGIN TRANSACTION ISOLATION LEVEL REPEATABLE READ READ ONLY;
SET LOCAL statement_timeout = '30s';
SET LOCAL lock_timeout = '2s';
SET LOCAL TIME ZONE 'Asia/Seoul';

\echo runtime_and_schema
SELECT now() AS checked_at, current_database() AS database,
       current_setting('server_version') AS postgres_version,
       pg_database_size(current_database()) AS database_bytes,
       pg_size_pretty(pg_database_size(current_database())) AS database_size;
SELECT version, success FROM flyway_schema_history ORDER BY installed_rank DESC LIMIT 3;
SELECT (SELECT count(*) FROM users) AS users,
       (SELECT count(*) FROM market_update_checkpoint) AS checkpoints,
       (SELECT count(*) FROM market_candles) AS candles,
       (SELECT count(*) FROM market_observation_version) AS observation_versions;

\echo collector_latest_success_and_attempt
SELECT collector, last_status, last_attempt_at, last_success_at,
       round(extract(epoch FROM now() - last_success_at)) AS success_age_seconds
FROM market_collection_state ORDER BY collector;

\echo collection_runs_last_6h_not_a_scheduled_uptime_measurement
WITH runs AS (
    SELECT *, lag(attempted_at) OVER (PARTITION BY collector ORDER BY attempted_at, id) AS previous_attempt
    FROM market_collection_run WHERE attempted_at >= now() - interval '6 hours'
)
SELECT collector, status, count(*) AS runs, min(attempted_at) AS first_attempt,
       max(attempted_at) AS last_attempt,
       round(max(extract(epoch FROM completed_at - attempted_at)), 3) AS max_duration_seconds,
       round(max(extract(epoch FROM attempted_at - previous_attempt)), 3) AS max_attempt_gap_seconds
FROM runs GROUP BY collector, status ORDER BY collector, status;
-- COMPOSITE_REGIME successes are snapshots/publications, not SUCCESS run rows.
-- Do not compute its failure rate from market_collection_run alone.

\echo coingecko_recent_runs_including_restarts_and_recovery
SELECT attempted_at, completed_at, status, observation_count
FROM market_collection_run WHERE collector = 'COINGECKO'
ORDER BY attempted_at DESC LIMIT 12;

\echo environment_snapshot_observation_ranges
SELECT s.collector, series.key AS metric, jsonb_array_length(series.value) AS points,
       bounds.first_period_start, bounds.last_period_end
FROM market_collection_state s
CROSS JOIN LATERAL jsonb_each(s.snapshot_json::jsonb->'series') series
CROSS JOIN LATERAL (
    SELECT min((point->>'start')::timestamptz) AS first_period_start,
           max((point->>'end')::timestamptz) AS last_period_end
    FROM jsonb_array_elements(series.value) point
) bounds ORDER BY s.collector, metric;

\echo funding_latest_raw_settlements_and_metadata_not_a_quality_verdict
SELECT collector, snapshot_json::jsonb->>'fundingMetadataStatus' AS metadata_status,
       jsonb_array_length(snapshot_json::jsonb->'funding') AS available_settlements,
       (SELECT jsonb_agg(p ORDER BY (p->>'at')::timestamptz) FROM (
           SELECT p FROM jsonb_array_elements(snapshot_json::jsonb->'funding') p
           ORDER BY (p->>'at')::timestamptz DESC LIMIT 2
       ) recent) AS latest_pair,
       jsonb_array_length(snapshot_json::jsonb->'fundingSchedules') AS schedule_ranges,
       (SELECT jsonb_agg(p ORDER BY (p->>'receivedAt')::timestamptz) FROM (
           SELECT p FROM jsonb_array_elements(snapshot_json::jsonb->'fundingSchedules') p
           ORDER BY (p->>'receivedAt')::timestamptz DESC LIMIT 5
       ) recent) AS latest_observed_schedules
FROM market_collection_state WHERE collector IN ('BINANCE_FUTURES', 'BYBIT') ORDER BY collector;

\echo latest_published_derivatives_quality_not_live_api
WITH latest AS (
    SELECT evaluated_at, payload_json::jsonb AS body FROM market_analysis_publication
    ORDER BY evaluated_at DESC, published_at DESC, id DESC LIMIT 1
)
SELECT evaluated_at, p->>'provider' AS provider, p->>'status' AS status,
       p->>'priceOiQuality' AS price_oi_quality, p->>'fundingQuality' AS funding_quality,
       p#>>'{metrics,fundingAt}' AS funding_at,
       p#>>'{metrics,fundingIntervalHours}' AS interval_hours,
       p#>>'{metrics,fundingRate8hPercent}' AS normalized_8h_percent,
       p->'warnings' AS warnings
FROM latest CROSS JOIN LATERAL jsonb_array_elements(body#>'{regime,inputs,derivatives,providers}') p;

\echo recovery_cursor_and_unresolved_gaps
SELECT * FROM market_history_recovery ORDER BY collector;
SELECT collector, reason, count(*) AS gaps, min(from_at) AS first_gap_start,
       max(to_at) AS last_gap_end, max(attempts) AS max_attempts, min(retry_at) AS next_retry
FROM market_history_recovery_gap GROUP BY collector, reason ORDER BY collector, reason;

SELECT to_regclass('public.candle_history_recovery') IS NOT NULL AS has_candle_recovery \gset
\if :has_candle_recovery
\echo candle_recovery_scan_position_not_a_full_coverage_claim
SELECT r.*, (SELECT count(*) FROM candle_history_recovery_gap g
    WHERE g.provider=r.provider AND g.symbol=r.symbol AND g.timeframe=r.timeframe) AS unresolved_windows
FROM candle_history_recovery r ORDER BY provider, timeframe;
SELECT provider, symbol, timeframe, count(*) AS unresolved_windows, sum(missing_candles) AS missing_candles,
    min(from_at) AS first_from, max(to_at) AS last_to, min(retry_at) AS next_retry
FROM candle_history_recovery_gap GROUP BY provider,symbol,timeframe ORDER BY provider,timeframe;
SELECT * FROM candle_rest_cooldown ORDER BY provider;
\endif

\echo minute_candles_latest_closed
SELECT provider, symbol, count(*) AS closed_candles,
       max(close_time) AS last_close_time, max(received_at) AS last_received_at
FROM market_candles WHERE timeframe = 'MINUTE_1' AND closed
GROUP BY provider, symbol ORDER BY provider, symbol;

\echo expired_but_open_candles_last_30m_not_a_source_completeness_verdict
SELECT provider, timeframe, count(*) AS expired_open_candles,
       min(close_time) AS first_close_time, max(close_time) AS last_close_time,
       max(received_at) AS last_received_at
FROM market_candles
WHERE NOT closed AND close_time < now() - interval '1 minute'
    AND close_time >= now() - interval '30 minutes'
GROUP BY provider, timeframe ORDER BY provider, timeframe;

\echo publication_volume_body_projection_not_actual_disk_growth
SELECT count(*) AS publications, min(published_at) AS first_publication,
       max(published_at) AS last_publication,
       round(avg(payload_bytes)) AS mean_body_bytes, max(payload_bytes) AS max_body_bytes,
       sum(payload_bytes) AS total_body_bytes,
       round(avg(payload_bytes) * 288 / 1048576, 2) AS projected_body_mib_per_day_at_5m
FROM market_analysis_publication;
SELECT date_trunc('hour', published_at) AS hour, count(*) AS publications,
       round(avg(payload_bytes)) AS mean_body_bytes, sum(payload_bytes) AS body_bytes
FROM market_analysis_publication WHERE published_at >= now() - interval '24 hours'
GROUP BY 1 ORDER BY 1;

\echo latest_100_publication_gaps
WITH recent AS (
    SELECT id, published_at FROM market_analysis_publication
    ORDER BY published_at DESC LIMIT 100
), gaps AS (
    SELECT published_at, extract(epoch FROM published_at - lag(published_at) OVER (ORDER BY published_at, id)) AS seconds
    FROM recent
)
SELECT count(seconds) AS intervals, round(min(seconds), 3) AS min_gap_seconds,
       round(max(seconds), 3) AS max_gap_seconds,
       count(*) FILTER (WHERE seconds > 600) AS gaps_over_10m FROM gaps;

\echo latest_100_publication_integrity
WITH recent AS (
    SELECT * FROM market_analysis_publication
    ORDER BY published_at DESC LIMIT 100
)
SELECT count(*) AS checked,
       count(*) FILTER (WHERE payload_bytes <> octet_length(payload_json)) AS byte_mismatches,
       count(*) FILTER (WHERE payload_sha256 <> encode(sha256(convert_to(payload_json, 'UTF8')), 'hex')) AS sha256_mismatches,
       count(*) FILTER (WHERE id IS DISTINCT FROM payload_json::jsonb->>'id'
           OR snapshot_id IS DISTINCT FROM payload_json::jsonb->>'snapshotId'
           OR evaluated_at IS DISTINCT FROM (payload_json::jsonb->>'evaluatedAt')::timestamptz
           OR published_at IS DISTINCT FROM (payload_json::jsonb->>'publishedAt')::timestamptz
           OR schema_version IS DISTINCT FROM payload_json::jsonb->>'schemaVersion'
           OR quality IS DISTINCT FROM payload_json::jsonb#>>'{regime,quality}') AS header_mismatches
FROM recent;

\echo collection_observation_references_not_duplicate_observation_values
SELECT r.collector, count(*) AS reference_rows, count(DISTINCT r.id) AS runs,
       count(DISTINCT c.observation_id) AS distinct_observations
FROM market_collection_observation c JOIN market_collection_run r ON r.id = c.run_id
GROUP BY r.collector ORDER BY reference_rows DESC;

\echo physical_table_sizes_including_toast_and_indexes
SELECT relname, pg_total_relation_size(relid) AS total_bytes,
       pg_table_size(relid) AS table_and_toast_bytes, pg_indexes_size(relid) AS index_bytes,
       n_live_tup AS estimated_live_rows, n_dead_tup AS estimated_dead_rows
FROM pg_stat_user_tables ORDER BY pg_total_relation_size(relid) DESC LIMIT 15;
COMMIT;
