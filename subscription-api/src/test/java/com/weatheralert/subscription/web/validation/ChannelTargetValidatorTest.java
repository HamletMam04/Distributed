package com.weatheralert.subscription.web.validation;

import com.weatheralert.common.message.ChannelType;
import com.weatheralert.common.message.Condition;
import com.weatheralert.subscription.web.CreateRuleRequest;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs the real Bean Validation engine (Hibernate Validator) without Spring. This tests the annotation
 * wiring as well as the validator logic.
 */
class ChannelTargetValidatorTest {

    private static ValidatorFactory factory;
    private static Validator validator;

    @BeforeAll
    static void setUp() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void tearDown() {
        factory.close();
    }

    @ParameterizedTest(name = "{0} with target \"{1}\" is valid = {2}")
    @CsvSource(nullValues = "NULL", value = {
            "CONSOLE, NULL,                       true",
            "CONSOLE, '',                         true",
            "CONSOLE, https://example.org,        false",
            "WEBHOOK, https://example.org/hook,   true",
            "WEBHOOK, http://wiremock:8080/hook,  true",
            "WEBHOOK, NULL,                       false",
            "WEBHOOK, not-a-url,                  false",
            "WEBHOOK, ftp://example.org/x,        false",
            "WEBHOOK, /relative/path,             false",
            "EMAIL,   alice@example.org,          true",
            "EMAIL,   alice@example,              false",
            "EMAIL,   alice.example.org,          false",
            "EMAIL,   NULL,                       false",
    })
    void validatesTargetAgainstChannel(ChannelType channel, String target, boolean expectedValid) {
        CreateRuleRequest request = new CreateRuleRequest("alice", "Berlin", Condition.TEMPERATURE_ABOVE,
                30.0, channel, target);

        Set<ConstraintViolation<CreateRuleRequest>> violations = validator.validate(request);

        assertThat(violations.isEmpty()).isEqualTo(expectedValid);
        // When invalid, the error must point at the channelTarget field, not at the whole object.
        violations.forEach(v -> assertThat(v.getPropertyPath().toString()).isEqualTo("channelTarget"));
    }
}
