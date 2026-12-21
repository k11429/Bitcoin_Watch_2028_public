-- Runtime evidence starts with this migration. Do not backfill uptime or infer old outages.
CREATE TABLE application_runtime_session (
    id VARCHAR(36) PRIMARY KEY,
    application_name VARCHAR(80) NOT NULL,
    started_at TIMESTAMP WITH TIME ZONE NOT NULL,
    ready_at TIMESTAMP WITH TIME ZONE,
    last_heartbeat_at TIMESTAMP WITH TIME ZONE NOT NULL,
    stopped_at TIMESTAMP WITH TIME ZONE,
    interruption_detected_at TIMESTAMP WITH TIME ZONE,
    interrupted_by_session_id VARCHAR(36) REFERENCES application_runtime_session(id),
    state VARCHAR(32) NOT NULL,
    CHECK (CASE state
        WHEN 'STARTING' THEN TRUE
        WHEN 'READY' THEN TRUE
        WHEN 'STOPPED_GRACEFULLY' THEN TRUE
        WHEN 'STARTUP_FAILED' THEN TRUE
        WHEN 'INTERRUPTION_UNCONFIRMED' THEN TRUE
        ELSE FALSE END),
    CHECK (last_heartbeat_at >= started_at),
    CHECK (ready_at IS NULL OR ready_at >= started_at),
    CHECK (stopped_at IS NULL OR stopped_at >= started_at),
    CHECK (interruption_detected_at IS NULL OR interruption_detected_at >= last_heartbeat_at),
    CHECK (
        (state = 'STARTING' AND ready_at IS NULL AND stopped_at IS NULL AND interruption_detected_at IS NULL AND interrupted_by_session_id IS NULL)
        OR (state = 'READY' AND ready_at IS NOT NULL AND stopped_at IS NULL AND interruption_detected_at IS NULL AND interrupted_by_session_id IS NULL)
        OR (state = 'STOPPED_GRACEFULLY' AND stopped_at IS NOT NULL AND interruption_detected_at IS NULL AND interrupted_by_session_id IS NULL)
        OR (state = 'STARTUP_FAILED' AND stopped_at IS NOT NULL AND interruption_detected_at IS NULL AND interrupted_by_session_id IS NULL)
        OR (state = 'INTERRUPTION_UNCONFIRMED' AND stopped_at IS NULL AND interruption_detected_at IS NOT NULL AND interrupted_by_session_id IS NOT NULL)
    )
);

CREATE INDEX application_runtime_window_idx ON application_runtime_session(application_name, started_at);
CREATE INDEX application_runtime_open_idx ON application_runtime_session(application_name, state);
