package lk.apexbank.common.util;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class MaskingTest {

    @Test
    void masksNicKeepingLastFour() {
        assertThat(Masking.nic("912345678V")).isEqualTo("******678V");
        assertThat(Masking.nic("199123456789")).isEqualTo("********6789");
    }

    @Test
    void masksPhoneMiddle() {
        assertThat(Masking.phone("+94771234567")).isEqualTo("+9477****567");
    }

    @Test
    void keepsOnlyTailOfId() {
        assertThat(Masking.id(UUID.fromString("7c9e6679-7425-40de-944b-e07fc1f90ae7"))).isEqualTo("****0ae7");
    }

    @Test
    void hidesMissingOrShortValues() {
        assertThat(Masking.nic(null)).isEqualTo("****");
        assertThat(Masking.nic("123V")).isEqualTo("****");
        assertThat(Masking.phone("+9477")).isEqualTo("****");
        assertThat(Masking.phone(null)).isEqualTo("****");
        assertThat(Masking.id(null)).isEqualTo("****");
    }
}
