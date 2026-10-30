package com.wilton.playground.league.ical.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.league.ical.config.IcalProperties;
import com.wilton.playground.league.shared.domain.OwnerType;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class IcalFeedTokenCodecTest {

    private static final String KEY_A = "0123456789abcdef0123456789abcdef";
    private static final String KEY_B = "fedcba9876543210fedcba9876543210";
    private static final String ICAL_TOKEN = "ical-token-1";

    private static IcalFeedTokenCodec codec(Map<String, String> keys) {
        return new IcalFeedTokenCodec(new IcalProperties(keys));
    }

    private final IcalFeedTokenCodec codec = codec(Map.of("v1", KEY_A));

    private String token() {
        return codec.issue(42L, OwnerType.LEAGUE, 7L, ICAL_TOKEN);
    }

    @Test
    void issue_hasV1UserIdMacShape() {
        assertThat(token()).matches("^v1\\.42\\.[A-Za-z0-9_-]{43}$");
    }

    @Test
    void verify_acceptsOwnToken() {
        assertThat(codec.verify(token(), 42L, OwnerType.LEAGUE, 7L, ICAL_TOKEN)).isTrue();
    }

    @Test
    void verify_rejectsOtherOwnerId() {
        assertThat(codec.verify(token(), 42L, OwnerType.LEAGUE, 8L, ICAL_TOKEN)).isFalse();
    }

    @Test
    void verify_rejectsOtherKind() {
        String leagueToken = codec.issue(42L, OwnerType.LEAGUE, 7L, ICAL_TOKEN);
        assertThat(codec.verify(leagueToken, 42L, OwnerType.GROUP, 7L, ICAL_TOKEN))
                .isFalse();
    }

    @Test
    void verify_rejectsRotatedIcalToken() {
        assertThat(codec.verify(token(), 42L, OwnerType.LEAGUE, 7L, "ical-token-2"))
                .isFalse();
    }

    @Test
    void verify_rejectsTamperedUserId() {
        String tampered = token().replace(".42.", ".43.");
        assertThat(codec.verify(tampered, 43L, OwnerType.LEAGUE, 7L, ICAL_TOKEN))
                .isFalse();
    }

    @Test
    void verify_rejectsDifferentServerKey() {
        IcalFeedTokenCodec other = codec(Map.of("v1", KEY_B));
        assertThat(other.verify(token(), 42L, OwnerType.LEAGUE, 7L, ICAL_TOKEN)).isFalse();
    }

    @Test
    void userIdOf_readsIdFromWellFormedToken() {
        assertThat(codec.userIdOf(token())).hasValue(42L);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"  ", "v2.1.x", "v1.x.y", "v1.1", "v1.1.2.3"})
    void userIdOf_rejectsMalformed(String token) {
        assertThat(codec.userIdOf(token)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"042", "+42", "-0", "٤٢"})
    void nonCanonicalUserId_rejected(String idSegment) {
        String mac = token().split("\\.")[2];
        String forged = "v1." + idSegment + "." + mac;
        assertThat(codec.userIdOf(forged)).isEmpty();
        assertThat(codec.verify(forged, 42L, OwnerType.LEAGUE, 7L, ICAL_TOKEN)).isFalse();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"v1.42", "v1.42.", "garbage", "v1.42.!!!!"})
    void verify_rejectsMalformed(String token) {
        assertThat(codec.verify(token, 42L, OwnerType.LEAGUE, 7L, ICAL_TOKEN)).isFalse();
    }

    @Test
    void rotation_newTokensUseHighestVersion() {
        IcalFeedTokenCodec rotated = codec(Map.of("v1", KEY_A, "v2", KEY_B));
        assertThat(rotated.issue(42L, OwnerType.LEAGUE, 7L, ICAL_TOKEN)).startsWith("v2.");
    }

    @Test
    void rotation_oldV1TokenStillVerifies() {
        String v1Token = token();
        IcalFeedTokenCodec rotated = codec(Map.of("v1", KEY_A, "v2", KEY_B));
        assertThat(rotated.verify(v1Token, 42L, OwnerType.LEAGUE, 7L, ICAL_TOKEN))
                .isTrue();
    }

    @Test
    void rotation_v1TokenFailsAfterV1Removed() {
        String v1Token = token();
        IcalFeedTokenCodec v2Only = codec(Map.of("v2", KEY_B));
        assertThat(v2Only.verify(v1Token, 42L, OwnerType.LEAGUE, 7L, ICAL_TOKEN))
                .isFalse();
        assertThat(v2Only.userIdOf(v1Token)).isEmpty();
    }

    @Test
    void verify_usesPrefixKeyNotCurrentKey() {
        // A v2-keyed MAC presented under the v1 prefix must not verify.
        IcalFeedTokenCodec rotated = codec(Map.of("v1", KEY_A, "v2", KEY_B));
        String v2Token = rotated.issue(42L, OwnerType.LEAGUE, 7L, ICAL_TOKEN);
        String relabelled = "v1." + v2Token.substring("v2.".length());
        assertThat(rotated.verify(relabelled, 42L, OwnerType.LEAGUE, 7L, ICAL_TOKEN))
                .isFalse();
    }

    @Test
    void versionPrefixSwap_rejected() {
        IcalFeedTokenCodec rotated = codec(Map.of("v1", KEY_A, "v2", KEY_B));
        String genuineV1 = token();
        String genuineSwapped = "v2." + genuineV1.substring("v1.".length());
        assertThat(rotated.verify(genuineSwapped, 42L, OwnerType.LEAGUE, 7L, ICAL_TOKEN))
                .isFalse();
    }
}
