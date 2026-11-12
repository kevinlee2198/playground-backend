package com.wilton.playground.resource.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.resource.domain.UploadPurpose;
import com.wilton.playground.resource.service.UploadTargetDecision;
import com.wilton.playground.resource.service.UploadTargetGuard;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class UploadTargetGuardsTest {

    @Test
    void oneGuardPerPurpose_builds() {
        Map<UploadPurpose, UploadTargetGuard> byPurpose = new EnumMap<>(UploadPurpose.class);
        for (UploadPurpose purpose : UploadPurpose.values()) {
            byPurpose.put(purpose, guardFor(purpose));
        }

        UploadTargetGuards guards = new UploadTargetGuards(List.copyOf(byPurpose.values()));

        assertThat(byPurpose).hasSize(6);
        byPurpose.forEach((purpose, guard) ->
                assertThat(guards.forPurpose(purpose)).as(purpose.name()).isSameAs(guard));
    }

    @ParameterizedTest
    @EnumSource(UploadPurpose.class)
    void anyPurposeWithoutGuard_failsStartup_namingIt(UploadPurpose missing) {
        List<UploadTargetGuard> allButOne = Arrays.stream(UploadPurpose.values())
                .filter(purpose -> purpose != missing)
                .map(UploadTargetGuardsTest::guardFor)
                .toList();

        assertThatThrownBy(() -> new UploadTargetGuards(allButOne))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(missing.name());
    }

    @Test
    void missingGuard_failsStartup_namingThePurpose() {
        List<UploadTargetGuard> withoutChat =
                List.of(guardFor(UploadPurpose.USER_PROFILE_PICTURE), guardFor(UploadPurpose.GAME_MEDIA));

        assertThatThrownBy(() -> new UploadTargetGuards(withoutChat))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("CHAT_MEDIA");
    }

    @Test
    void twoGuardsForOnePurpose_failsStartup_namingThePurpose() {
        List<UploadTargetGuard> twoGameGuards = List.of(
                guardFor(UploadPurpose.USER_PROFILE_PICTURE),
                guardFor(UploadPurpose.GAME_MEDIA),
                guardFor(UploadPurpose.GAME_MEDIA),
                guardFor(UploadPurpose.CHAT_MEDIA));

        assertThatThrownBy(() -> new UploadTargetGuards(twoGameGuards))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("GAME_MEDIA");
    }

    private static UploadTargetGuard guardFor(UploadPurpose purpose) {
        return new UploadTargetGuard() {
            @Override
            public Set<UploadPurpose> purposes() {
                return Set.of(purpose);
            }

            @Override
            public UploadTargetDecision check(UploadPurpose purpose, Long targetId, PlaygroundPrincipal principal) {
                return new UploadTargetDecision.Allowed();
            }
        };
    }
}
