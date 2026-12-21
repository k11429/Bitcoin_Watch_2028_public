CREATE TABLE investment_plan (
    user_id BIGINT PRIMARY KEY REFERENCES users(id),
    revision BIGINT NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    payload_json TEXT NOT NULL
);
CREATE TABLE investment_plan_version (
    user_id BIGINT NOT NULL REFERENCES users(id),
    revision BIGINT NOT NULL,
    saved_at TIMESTAMP WITH TIME ZONE NOT NULL,
    payload_json TEXT NOT NULL,
    PRIMARY KEY (user_id, revision)
);
CREATE TABLE investment_decision (
    id VARCHAR(36) PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES users(id),
    request_id VARCHAR(36) NOT NULL,
    plan_revision BIGINT NOT NULL,
    evaluated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    recorded_at TIMESTAMP WITH TIME ZONE NOT NULL,
    payload_json TEXT NOT NULL,
    UNIQUE (user_id, request_id),
    FOREIGN KEY (user_id, plan_revision) REFERENCES investment_plan_version(user_id, revision)
);
CREATE INDEX ix_investment_decision_user ON investment_decision(user_id, recorded_at, id);
