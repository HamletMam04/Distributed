package com.weatheralert.common.message;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class CityKeysTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "Berlin        | berlin",
            "'  New   York ' | new york",
            "SÃO PAULO     | são paulo",   // non-ASCII letters are kept, only lower-cased
            "Yerevan       | yerevan"
    })
    void normalizes(String input, String expected) {
        assertThat(CityKeys.normalize(input)).isEqualTo(expected);
    }
}
