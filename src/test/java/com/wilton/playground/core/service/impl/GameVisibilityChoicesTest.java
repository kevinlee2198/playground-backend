package com.wilton.playground.core.service.impl;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.common.exception.InputNotAcceptedException;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameOrigin;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class GameVisibilityChoicesTest {

    @ParameterizedTest
    @EnumSource(GameVisibility.class)
    void aPlannedGameThatBelongsToNothing_hasEveryChoice(GameVisibility visibility) {
        assertThatCode(() -> GameVisibilityChoices.requireAllowed(new Game(), visibility))
                .doesNotThrowAnyException();
    }

    @Test
    void aGameOfASeasonOrAGroup_andALoggedOne_areNotJoinedByInvitation() {
        Game ofASeason = new Game();
        ofASeason.setSeasonId(5L);
        Game ofAGroup = new Game();
        ofAGroup.setGroupId(6L);
        Game logged = new Game();
        logged.setOrigin(GameOrigin.LOGGED);

        for (Game game : List.of(ofASeason, ofAGroup, logged)) {
            GameVisibilityChoices.requireAllowed(game, GameVisibility.PUBLIC);
            GameVisibilityChoices.requireAllowed(game, GameVisibility.PRIVATE);
            assertThatThrownBy(() -> GameVisibilityChoices.requireAllowed(game, GameVisibility.PROTECTED))
                    .isInstanceOf(InputNotAcceptedException.class);
        }
    }
}
