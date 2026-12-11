-- alert-evaluator schema, owned by this service only (database-per-service, architecture.md §4.3).
-- Flyway runs this once on an empty database and records it in flyway_schema_history.

-- Local copy of every rule, built from RuleChangedEvents (Event-Carried State Transfer).
-- rule_id is NOT generated here: it is subscription-api's id, copied from the event.
CREATE TABLE rule_replica (
    rule_id             UUID             PRIMARY KEY,
    user_id             VARCHAR(100)     NOT NULL,
    city_key            VARCHAR(100)     NOT NULL,
    condition_type      VARCHAR(32)      NOT NULL,   -- "condition" is a reserved word in SQL
    threshold           DOUBLE PRECISION NOT NULL,
    channel             VARCHAR(16)      NOT NULL,
    channel_target      VARCHAR(320),                -- NULL for CONSOLE
    -- false = deactivated by the user OR deleted. A deleted rule stays as a "tombstone" row,
    -- so that a late, out-of-order event for it can still be recognised as stale (see RuleReplica).
    active              BOOLEAN          NOT NULL,
    deleted             BOOLEAN          NOT NULL DEFAULT FALSE,
    -- Version of the last applied event. An event is applied only if its version is greater.
    source_version      BIGINT           NOT NULL,
    -- Edge-trigger state. Evaluator-only data: subscription-api knows nothing about it.
    currently_triggered BOOLEAN          NOT NULL DEFAULT FALSE,
    updated_at          TIMESTAMPTZ      NOT NULL
);

-- Every reading asks: "which ACTIVE rules watch this city?" A partial index contains only those rows.
CREATE INDEX idx_rule_replica_active_city ON rule_replica (city_key) WHERE active;

-- History of fired alerts, served by GET /api/alerts?userId=...
CREATE TABLE triggered_alert (
    alert_id            UUID             PRIMARY KEY, -- deterministic: hash of rule id + reading id
    rule_id             UUID             NOT NULL,    -- no FOREIGN KEY: the replica row may be a tombstone later
    user_id             VARCHAR(100)     NOT NULL,
    city_key            VARCHAR(100)     NOT NULL,
    resolved_name       VARCHAR(200),
    condition_type      VARCHAR(32)      NOT NULL,
    threshold           DOUBLE PRECISION NOT NULL,
    actual_value        DOUBLE PRECISION NOT NULL,
    reading_message_id  UUID             NOT NULL,
    observed_at         TIMESTAMPTZ      NOT NULL,
    triggered_at        TIMESTAMPTZ      NOT NULL
);

-- Matches the query "alerts of one user, newest first".
CREATE INDEX idx_triggered_alert_user_time ON triggered_alert (user_id, triggered_at DESC);
