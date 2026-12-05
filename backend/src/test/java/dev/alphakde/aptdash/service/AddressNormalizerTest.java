package dev.alphakde.aptdash.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class AddressNormalizerTest {
    @ParameterizedTest
    @CsvSource(delimiter = '|', nullValues = "NULL", value = {
        "1000 Bergen Street #4B, Brooklyn | 1000 BERGEN ST",
        "123 East 18th Street, Apt 2      | 123 E 18 ST",
        "55 Hanson Pl. Unit 2C            | 55 HANSON PL",
        "50 Bridge Park Drive             | 50 BRIDGE PARK DR",
        "10-12 W 4th St                   | 10-12 W 4 ST",
        "5 West St                        | 5 WEST ST",
        "Bergen Street                    | NULL",
    })
    void normalizes(String raw, String expected) {
        assertThat(AddressNormalizer.normalize(raw)).isEqualTo(expected);
    }

    @org.junit.jupiter.api.Test
    void blankIsNull() {
        assertThat(AddressNormalizer.normalize("")).isNull();
        assertThat(AddressNormalizer.normalize(null)).isNull();
    }
}
