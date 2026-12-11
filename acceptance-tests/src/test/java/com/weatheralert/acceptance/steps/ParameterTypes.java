package com.weatheralert.acceptance.steps;

import com.weatheralert.common.message.ChannelType;
import com.weatheralert.common.message.Condition;
import io.cucumber.java.ParameterType;

/**
 * Custom parameter types for Cucumber expressions. With them a step can say {@code {condition}} and
 * receive a {@link Condition} enum instead of a String to convert by hand.
 *
 * <p>Example: in "with TEMPERATURE_ABOVE 30 via WEBHOOK", {@code {condition}} matches "TEMPERATURE_ABOVE"
 * and {@code {channel}} matches "WEBHOOK". The regular expression says WHICH text may match; the method
 * converts it. An unknown name ("TEMPERATURE_SIDEWAYS") fails with a clear message from valueOf.
 */
public class ParameterTypes {

    @ParameterType("[A-Z_]+")
    public Condition condition(String name) {
        return Condition.valueOf(name);
    }

    @ParameterType("CONSOLE|WEBHOOK|EMAIL")
    public ChannelType channel(String name) {
        return ChannelType.valueOf(name);
    }
}
