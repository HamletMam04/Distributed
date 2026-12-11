package com.weatheralert.subscription.web;

import com.weatheralert.common.message.ChannelType;
import com.weatheralert.common.message.Condition;
import com.weatheralert.subscription.web.validation.HasChannelTarget;
import com.weatheralert.subscription.web.validation.ValidChannelTarget;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Body of {@code PUT /api/rules/{id}}: a full replacement of the editable fields.
 * {@code userId} is absent on purpose, because the owner of a rule never changes.
 */
@ValidChannelTarget
public record UpdateRuleRequest(
        @NotBlank @Size(max = 100) String city,
        @NotNull Condition condition,
        @NotNull Double threshold,
        @NotNull ChannelType channel,
        @Size(max = 320) String channelTarget,
        Boolean active) implements HasChannelTarget {

    /** Omitting "active" keeps the rule active, the common case. */
    public boolean activeOrDefault() {
        return active == null || active;
    }
}
