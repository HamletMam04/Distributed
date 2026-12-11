package com.weatheralert.poller.port;

import java.util.List;

/** PORT: which cities must be polled now. Implemented by SubscriptionApiClient (with fallback). */
public interface ActiveCitySource {

    /** City keys (normalised, e.g. "new york"). Never throws: implementations fall back instead. */
    List<String> activeCityKeys();
}
