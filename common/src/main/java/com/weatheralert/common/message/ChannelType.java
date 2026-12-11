package com.weatheralert.common.message;

/** How the owner of a rule wants to be notified. */
public enum ChannelType {
    /** Write the alert to the notifier's log. No target needed. */
    CONSOLE,
    /** HTTP POST the alert as JSON to the URL in {@code channelTarget}. */
    WEBHOOK,
    /** Send an e-mail to the address in {@code channelTarget}. */
    EMAIL
}
