CREATE TABLE market_flow_minute (
 stream VARCHAR(40) NOT NULL, minute_at TIMESTAMP WITH TIME ZONE NOT NULL,
 available_at TIMESTAMP WITH TIME ZONE NOT NULL, status VARCHAR(30) NOT NULL,
 payload_hash VARCHAR(64) NOT NULL, payload_json TEXT NOT NULL,
 PRIMARY KEY(stream, minute_at)
);
CREATE TABLE market_flow_gap (
 id VARCHAR(36) PRIMARY KEY, stream VARCHAR(40) NOT NULL,
 from_at TIMESTAMP WITH TIME ZONE NOT NULL, through_at TIMESTAMP WITH TIME ZONE NOT NULL,
 available_at TIMESTAMP WITH TIME ZONE NOT NULL, reason VARCHAR(40) NOT NULL
);
CREATE INDEX idx_flow_gap_stream_time ON market_flow_gap(stream, from_at, through_at);
CREATE TABLE market_flow_alert (
 id VARCHAR(36) PRIMARY KEY, assessment_id VARCHAR(36) NOT NULL REFERENCES market_flow_assessment(id),
 code VARCHAR(60) NOT NULL, severity VARCHAR(20) NOT NULL,
 created_at TIMESTAMP WITH TIME ZONE NOT NULL, message TEXT NOT NULL,
 UNIQUE(assessment_id, code)
);
CREATE INDEX idx_flow_alert_time ON market_flow_alert(created_at);
CREATE TABLE market_flow_sample (
 metric VARCHAR(40) NOT NULL, provider VARCHAR(40) NOT NULL, observed_at TIMESTAMP WITH TIME ZONE NOT NULL,
 available_at TIMESTAMP WITH TIME ZONE NOT NULL, value_text VARCHAR(128) NOT NULL,
 PRIMARY KEY(metric,provider,observed_at)
);
CREATE TABLE market_flow_external_revision (
 id VARCHAR(36) PRIMARY KEY, metric VARCHAR(50) NOT NULL, observation_at TIMESTAMP WITH TIME ZONE NOT NULL,
 revision INTEGER NOT NULL, available_at TIMESTAMP WITH TIME ZONE NOT NULL,
 payload_hash VARCHAR(64) NOT NULL, payload_json TEXT NOT NULL,
 UNIQUE(metric, observation_at, revision)
);
