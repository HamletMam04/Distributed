package com.weatheralert.subscription.web.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Class-level constraint: "channelTarget must fit channel". It is on the CLASS because it needs two
 * fields at once, and a field annotation only sees its own field.
 *
 * <p>{@code message}, {@code groups} and {@code payload} are required by the Bean Validation spec for
 * every constraint annotation. {@code @Constraint} names the class that does the checking.
 */
@Documented
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = ChannelTargetValidator.class)
public @interface ValidChannelTarget {

    String message() default "invalid channel target";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
