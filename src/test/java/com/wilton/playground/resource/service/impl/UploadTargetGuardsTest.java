package com.wilton.playground.resource.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.resource.domain.UploadPurpose;
import com.wilton.playground.resource.service.UploadTargetDecision;
import com.wilton.playground.resource.service.UploadTargetGuard;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class UploadTargetGuardsTest {

    @Test
    void oneGuardPerNonLogoPurpose_builds() {
        UploadTargetGuard self = guardFor(UploadPurpose.USER_PROFILE_PICTURE);
        UploadTargetGuard game = guardFor(UploadPurpose.GAME_MEDIA);
        UploadTargetGuard chat = guardFor(UploadPurpose.CHAT_MEDIA);

        UploadTargetGuards guards = new UploadTargetGuards(List.of(self, game, chat));

        assertThat(guards.forPurpose(UploadPurpose.USER_PROFILE_PICTURE)).isSameAs(self);
        assertThat(guards.forPurpose(UploadPurpose.GAME_MEDIA)).isSameAs(game);
        assertThat(guards.forPurpose(UploadPurpose.CHAT_MEDIA)).isSameAs(chat);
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

    @Test
    void logoPurposeWithoutGuard_isTolerated_butLookupThrows() {
        UploadTargetGuards guards = new UploadTargetGuards(List.of(
                guardFor(UploadPurpose.USER_PROFILE_PICTURE),
                guardFor(UploadPurpose.GAME_MEDIA),
                guardFor(UploadPurpose.CHAT_MEDIA)));

        assertThatThrownBy(() -> guards.forPurpose(UploadPurpose.LEAGUE_LOGO))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("LEAGUE_LOGO");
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
