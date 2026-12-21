package com.storeplanning.invplan.impact;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class SessionKeyTest {
    @Test
    void storesOnlyAStableSha256Digest() {
        String d = SessionKey.digest("abc");
        assertThat(d).isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
        assertThat(d).hasSize(64).doesNotContain("abc");
        assertThat(SessionKey.digest("abd")).isNotEqualTo(d);
    }
}
