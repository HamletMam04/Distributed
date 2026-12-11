-- notifier schema, owned by this service only (database-per-service, architecture.md §4.4).

CREATE TABLE notification (
    id          UUID         PRIMARY KEY,
    -- Idempotency key: one row per alert. The UNIQUE constraint is the last line of defence if two
    -- notifier instances process the same alert at the same moment: the second INSERT fails.
    alert_id    UUID         NOT NULL UNIQUE,
    user_id     VARCHAR(100) NOT NULL,
    channel     VARCHAR(16)  NOT NULL,
    target      VARCHAR(320),                 -- URL or e-mail address; NULL for CONSOLE
    subject     VARCHAR(300),
    body        TEXT,
    status      VARCHAR(16)  NOT NULL,        -- SENT | FAILED (outcome of the last attempt)
    attempts    INTEGER      NOT NULL,
    last_error  VARCHAR(1000),
    created_at  TIMESTAMPTZ  NOT NULL,
    sent_at     TIMESTAMPTZ
);

-- "Notifications of one user, newest first" (GET /api/notifications?userId=...).
CREATE INDEX idx_notification_user_created ON notification (user_id, created_at DESC);
