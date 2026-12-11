package com.weatheralert.common.message;

import java.util.Locale;

/**
 * The ONE definition of a city key, shared by every service that matches cities:
 * subscription-api (stores it on the rule), weather-poller (polls and publishes per key, and looks up
 * {@code GET /api/readings/latest?city=...}), alert-evaluator (matches readings to rules).
 *
 * <p>Moved here in Step 4 from {@code AlertRule}: if two services normalised differently, "New York"
 * could be stored as "new york" by one and looked up as "new  york" by the other, and no rule would
 * ever fire. Pure string logic, so it fits the "contracts only, no business rules" idea of common.
 */
public final class CityKeys {

    private CityKeys() {
    }

    /**
     * {@code "  New   York "} → {@code "new york"}: trimmed, inner whitespace collapsed, lower-case.
     * Two users typing "Berlin" and "berlin" must end up watching the same city.
     */
    public static String normalize(String city) {
        return city.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }
}
