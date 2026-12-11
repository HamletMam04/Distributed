package com.weatheralert.subscription.web.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.regex.Pattern;

/**
 * Checks {@code channelTarget} against {@code channel} (FR-05):
 * <ul>
 *   <li>CONSOLE: no target allowed (it would be silently ignored, which would confuse the user)</li>
 *   <li>WEBHOOK: an absolute http(s) URL with a host</li>
 *   <li>EMAIL: something@domain.tld (a pragmatic check; only sending proves an address really exists)</li>
 * </ul>
 * The error is attached to the {@code channelTarget} property, so the API response says which field is wrong.
 */
public class ChannelTargetValidator implements ConstraintValidator<ValidChannelTarget, HasChannelTarget> {

    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

    @Override
    public boolean isValid(HasChannelTarget value, ConstraintValidatorContext context) {
        // Missing body or missing channel is reported by @NotNull elsewhere. Don't report twice.
        if (value == null || value.channel() == null) {
            return true;
        }
        String target = value.channelTarget();
        boolean blank = target == null || target.isBlank();

        String error = switch (value.channel()) {
            case CONSOLE -> blank ? null : "must be empty for channel CONSOLE";
            case WEBHOOK -> blank || !isHttpUrl(target.trim()) ? "must be an absolute http(s) URL for channel WEBHOOK" : null;
            case EMAIL -> blank || !EMAIL.matcher(target.trim()).matches() ? "must be an e-mail address for channel EMAIL" : null;
        };
        if (error == null) {
            return true;
        }
        // Replace the generic class-level message with a field-level one.
        context.disableDefaultConstraintViolation();
        context.buildConstraintViolationWithTemplate(error)
                .addPropertyNode("channelTarget")
                .addConstraintViolation();
        return false;
    }

    private static boolean isHttpUrl(String text) {
        try {
            URI uri = new URI(text);
            return uri.isAbsolute()
                    && ("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                    && uri.getHost() != null;
        } catch (URISyntaxException e) {
            return false;
        }
    }
}
