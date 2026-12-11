package com.weatheralert.common.message;

/**
 * The weather conditions a rule can watch.
 *
 * <p>This enum lives in {@code common} because it is part of the wire contract: subscription-api
 * validates it, alert-evaluator evaluates it, notifier prints it. The evaluation LOGIC is not
 * here on purpose (see design-patterns.md §2.5): it lives in alert-evaluator's Strategy classes,
 * so the shared module contains no business rules.
 */
public enum Condition {

    TEMPERATURE_ABOVE("°C"),
    TEMPERATURE_BELOW("°C"),
    WIND_SPEED_ABOVE("km/h"),
    PRECIPITATION_ABOVE("mm"),
    HUMIDITY_ABOVE("%");

    private final String unit;

    Condition(String unit) {
        this.unit = unit;
    }

    /** Unit of the threshold and of the measured value (Open-Meteo default units). */
    public String unit() {
        return unit;
    }
}
