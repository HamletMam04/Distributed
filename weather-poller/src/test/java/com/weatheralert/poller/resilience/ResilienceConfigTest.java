package com.weatheralert.poller.resilience;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;

import static org.assertj.core.api.Assertions.assertThat;

class ResilienceConfigTest {

    @Test
    void ioErrors5xxAnd429AreTransient() {
        assertThat(ResilienceConfig.isTransient(new ResourceAccessException("connect timed out"))).isTrue();
        assertThat(ResilienceConfig.isTransient(
                HttpServerErrorException.create(HttpStatus.BAD_GATEWAY, "", null, null, null))).isTrue();
        assertThat(ResilienceConfig.isTransient(
                HttpClientErrorException.create(HttpStatus.TOO_MANY_REQUESTS, "", null, null, null))).isTrue();
    }

    @Test
    void otherClientErrorsAndBugsAreNot() {
        assertThat(ResilienceConfig.isTransient(
                HttpClientErrorException.create(HttpStatus.BAD_REQUEST, "", null, null, null))).isFalse();
        assertThat(ResilienceConfig.isTransient(
                HttpClientErrorException.create(HttpStatus.NOT_FOUND, "", null, null, null))).isFalse();
        assertThat(ResilienceConfig.isTransient(new IllegalStateException("bug"))).isFalse();
    }
}
