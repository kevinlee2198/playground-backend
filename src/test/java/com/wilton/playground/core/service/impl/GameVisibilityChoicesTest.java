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
    void aGameOfASeason_isForEverybodyOrForItsOwnPeople() {
        Game ofASeason = new Game();
        ofASeason.setSeasonId(5L);

        assertHasOnly(ofASeason, GameVisibility.PUBLIC, GameVisibility.PRIVATE);
    }

    @Test
    void aGameOfAGroup_isNotJoinedByInvitation() {
        Game ofAGroup = new Game();
        ofAGroup.setGroupId(6L);

        assertHasOnly(ofAGroup, GameVisibility.PUBLIC, GameVisibility.LINK, GameVisibility.PRIVATE);
    }

    @Test
    void aLoggedGame_isNotForEverybody() {
        Game logged = new Game();
        logged.setOrigin(GameOrigin.LOGGED);

        assertHasOnly(logged, GameVisibility.LINK, GameVisibility.PRIVATE);
    }

    private static void assertHasOnly(Game game, GameVisibility... choices) {
        for (GameVisibility visibility : GameVisibility.values()) {
            if (List.of(choices).contains(visibility)) {
                GameVisibilityChoices.requireAllowed(game, visibility);
            } else {
                assertThatThrownBy(() -> GameVisibilityChoices.requireAllowed(game, visibility))
                        .isInstanceOf(InputNotAcceptedException.class);
            }
        }
    }
}
