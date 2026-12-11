-- Flyway migration V1: initial schema of subscription_db.
-- Flyway runs every V<n>__*.sql file exactly once, in order, and records it in table flyway_schema_history.
-- Never edit this file after it has run anywhere. Add V2__... instead.

CREATE TABLE alert_rule
(
    id             UUID PRIMARY KEY,
    user_id        VARCHAR(100)             NOT NULL,
    city           VARCHAR(100)             NOT NULL,
    city_key       VARCHAR(100)             NOT NULL,
    condition_type VARCHAR(30)              NOT NULL,
    threshold      DOUBLE PRECISION         NOT NULL,
    channel        VARCHAR(10)              NOT NULL,
    channel_target VARCHAR(320),
    active         BOOLEAN                  NOT NULL,
    version        BIGINT                   NOT NULL,
    created_at     TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at     TIMESTAMP WITH TIME ZONE NOT NULL
);

-- GET /api/rules?userId=... filters on user_id.
CREATE INDEX idx_alert_rule_user_id ON alert_rule (user_id);

-- GET /internal/cities reads city_key of active rules only. A partial index contains just those rows.
CREATE INDEX idx_alert_rule_active_city_key ON alert_rule (city_key) WHERE active;
