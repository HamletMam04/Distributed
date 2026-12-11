-- weather-poller schema, owned by this service only (database-per-service, architecture.md §4.2).

-- Geocoding cache + fallback city list. NOT a copy of the rules: only city keys and places.
CREATE TABLE tracked_city (
    city_key            VARCHAR(100)     PRIMARY KEY,   -- normalised, e.g. "new york" (CityKeys.normalize)
    resolved_name       VARCHAR(200),                   -- from geocoding, e.g. "New York"
    country_code        VARCHAR(8),
    latitude            DOUBLE PRECISION,               -- NULL until geocoded
    longitude           DOUBLE PRECISION,
    geocoding_failed    BOOLEAN          NOT NULL DEFAULT FALSE,
    last_seen_active_at TIMESTAMPTZ      NOT NULL       -- last time subscription-api listed it
);

-- Every reading that was fetched. id = messageId of the published WeatherReadingMessage.
CREATE TABLE weather_reading (
    id                  UUID             PRIMARY KEY,
    city_key            VARCHAR(100)     NOT NULL,
    resolved_name       VARCHAR(200),
    latitude            DOUBLE PRECISION NOT NULL,
    longitude           DOUBLE PRECISION NOT NULL,
    temperature_c       DOUBLE PRECISION NOT NULL,
    wind_speed_kmh      DOUBLE PRECISION NOT NULL,
    precipitation_mm    DOUBLE PRECISION NOT NULL,
    humidity_pct        DOUBLE PRECISION NOT NULL,
    observed_at         TIMESTAMPTZ      NOT NULL,      -- Open-Meteo's measurement time
    polled_at           TIMESTAMPTZ      NOT NULL       -- when we fetched it
);

-- Matches "newest reading of a city" (GET /api/readings/latest).
CREATE INDEX idx_weather_reading_city_polled ON weather_reading (city_key, polled_at DESC);
