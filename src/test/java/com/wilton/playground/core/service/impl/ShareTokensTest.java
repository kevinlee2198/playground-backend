package com.wilton.playground.core.service.impl;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ShareTokensTest {

    @Test
    void newToken_is22UrlSafeCharacters_andDiffersEachCall() {
        Set<String> tokens = new HashSet<>();
        for (int i = 0; i < 1000; i++) {
            tokens.add(ShareTokens.newToken());
        }

        assertThat(tokens.size()).isEqualTo(1000);
        assertThat(tokens.stream()
                        .filter(token -> !token.matches("^[A-Za-z0-9_-]{22}$"))
                        .count())
                .isZero();
    }

    @Test
    void matches_equalOnly_nullOrDifferentLengthIsFalse() {
        String token = ShareTokens.newToken();

        assertThat(ShareTokens.matches(token, new String(token))).isTrue();
        assertThat(ShareTokens.matches(token, ShareTokens.newToken())).isFalse();
        assertThat(ShareTokens.matches(token, token.substring(0, 21))).isFalse();
        assertThat(ShareTokens.matches(token, token + "A")).isFalse();
        assertThat(ShareTokens.matches(token, null)).isFalse();
        assertThat(ShareTokens.matches(null, token)).isFalse();
        assertThat(ShareTokens.matches(null, null)).isFalse();
    }
}
