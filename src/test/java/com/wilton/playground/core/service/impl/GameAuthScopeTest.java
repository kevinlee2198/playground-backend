package com.wilton.playground.core.service.impl;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.core.domain.Game;
import org.junit.jupiter.api.Test;

class GameAuthScopeTest {

    @Test
    void ofGame_mapsEveryFieldToItsOwnAccessor() {
        Game game = new Game();
        game.setId(10L);
        game.setGameStatus(GameStatus.COMPLETE);
        game.setVisibility(GameVisibility.PRIVATE);
        game.setLeagueId(40L);
        game.setGroupId(50L);

        GameAuthScope scope = GameAuthScope.of(game);

        assertThat(scope.gameId()).isEqualTo(10L);
        assertThat(scope.status()).isEqualTo(GameStatus.COMPLETE);
        assertThat(scope.visibility()).isEqualTo(GameVisibility.PRIVATE);
        assertThat(scope.leagueId()).isEqualTo(40L);
        assertThat(scope.groupId()).isEqualTo(50L);
    }
}
