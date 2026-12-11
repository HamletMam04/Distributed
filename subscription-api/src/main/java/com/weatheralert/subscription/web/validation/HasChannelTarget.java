package com.weatheralert.subscription.web.validation;

import com.weatheralert.common.message.ChannelType;

/**
 * Implemented by both request records. Records generate {@code channel()} and {@code channelTarget()}
 * accessors automatically, so implementing this interface costs nothing. It lets ONE validator check
 * both request types.
 */
public interface HasChannelTarget {

    ChannelType channel();

    String channelTarget();
}
