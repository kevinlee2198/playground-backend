package com.wilton.playground.core.service.impl;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.repository.GameAuthRow;
import java.time.Instant;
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

    @Test
    void ofGameAuthRow_mapsEveryFieldToItsOwnAccessor() {
        GameAuthRow row = new AuthRow(10L, GameStatus.COMPLETE, GameVisibility.PRIVATE, 40L, 50L, null);

        GameAuthScope scope = GameAuthScope.of(row);

        assertThat(scope.gameId()).isEqualTo(10L);
        assertThat(scope.status()).isEqualTo(GameStatus.COMPLETE);
        assertThat(scope.visibility()).isEqualTo(GameVisibility.PRIVATE);
        assertThat(scope.leagueId()).isEqualTo(40L);
        assertThat(scope.groupId()).isEqualTo(50L);
    }

    @Test
    void ofGame_andOfRow_agreeOnRecorded() {
        Instant recordedAt = Instant.parse("2026-12-01T18:00:00Z");
        Game planned = new Game();
        planned.setId(10L);
        Game recorded = new Game();
        recorded.setId(11L);
        recorded.setResultRecordedAt(recordedAt);

        assertThat(GameAuthScope.of(planned).recorded()).isFalse();
        assertThat(GameAuthScope.of(recorded).recorded()).isTrue();
        assertThat(GameAuthScope.of(new AuthRow(10L, GameStatus.COMPLETE, GameVisibility.PRIVATE, null, null, null))
                        .recorded())
                .isFalse();
        assertThat(GameAuthScope.of(
                                new AuthRow(11L, GameStatus.COMPLETE, GameVisibility.PRIVATE, null, null, recordedAt))
                        .recorded())
                .isTrue();
    }

    @Test
    void standalone_trueOnlyWithoutLeagueAndGroup() {
        assertThat(scope(null, null).standalone()).isTrue();
        assertThat(scope(40L, null).standalone()).isFalse();
        assertThat(scope(null, 50L).standalone()).isFalse();
        assertThat(scope(40L, 50L).standalone()).isFalse();
    }

    private static GameAuthScope scope(Long leagueId, Long groupId) {
        return GameAuthScope.of(new AuthRow(10L, GameStatus.SCHEDULED, GameVisibility.PUBLIC, leagueId, groupId, null));
    }

    private record AuthRow(
            Long getId,
            GameStatus getGameStatus,
            GameVisibility getVisibility,
            Long getLeagueId,
            Long getGroupId,
            Instant getResultRecordedAt)
            implements GameAuthRow {}
}
