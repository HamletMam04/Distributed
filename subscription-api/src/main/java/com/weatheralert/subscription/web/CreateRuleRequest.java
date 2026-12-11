package com.weatheralert.subscription.web;

import com.weatheralert.common.message.ChannelType;
import com.weatheralert.common.message.Condition;
import com.weatheralert.subscription.web.validation.HasChannelTarget;
import com.weatheralert.subscription.web.validation.ValidChannelTarget;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Body of {@code POST /api/rules}. Validated by {@code @Valid} in the controller.
 *
 * <p>{@code threshold} is a {@code Double} (object), not a {@code double}: a missing JSON field
 * becomes {@code null} and {@code @NotNull} rejects it. A primitive would silently become 0.0.
 */
@ValidChannelTarget
public record CreateRuleRequest(
        @NotBlank @Size(max = 100) String userId,
        @NotBlank @Size(max = 100) String city,
        @NotNull Condition condition,
        @NotNull Double threshold,
        @NotNull ChannelType channel,
        @Size(max = 320) String channelTarget) implements HasChannelTarget {
}
