package com.wilton.playground.core.service.impl;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.core.domain.AudienceOfGame;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.LeagueOfGame;
import com.wilton.playground.core.repository.GameAuthRow;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class GameAuthScopeTest {

    @Test
    void ofGame_mapsEveryFieldToItsOwnAccessor() {
        Game game = new Game();
        game.setId(10L);
        game.setGameStatus(GameStatus.COMPLETE);
        game.setVisibility(GameVisibility.PUBLIC);
        AudienceOfGame.setAudience(game, GameVisibility.PRIVATE);
        LeagueOfGame.setLeagueId(game, 40L);
        game.setGroupId(50L);

        GameAuthScope scope = GameAuthScope.of(game);

        assertThat(scope.gameId()).isEqualTo(10L);
        assertThat(scope.status()).isEqualTo(GameStatus.COMPLETE);
        assertThat(scope.audience()).isEqualTo(GameVisibility.PRIVATE);
        assertThat(scope.leagueId()).isEqualTo(40L);
        assertThat(scope.groupId()).isEqualTo(50L);
    }

    @Test
    void ofGameAuthRow_mapsEveryFieldToItsOwnAccessor() {
        GameAuthRow row = new AuthRow(10L, GameStatus.COMPLETE, GameVisibility.PRIVATE, 40L, 50L, null, null);

        GameAuthScope scope = GameAuthScope.of(row, null);

        assertThat(scope.gameId()).isEqualTo(10L);
        assertThat(scope.status()).isEqualTo(GameStatus.COMPLETE);
        assertThat(scope.audience()).isEqualTo(GameVisibility.PRIVATE);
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
        assertThat(GameAuthScope.of(rowOf(null, null), null).recorded()).isFalse();
        assertThat(GameAuthScope.of(rowOf(recordedAt, null), null).recorded()).isTrue();
    }

    @Test
    void ofGame_andOfRow_haveLinkAccess_onlyWithTheGamesOwnToken() {
        Game game = new Game();
        game.setVisibility(GameVisibility.LINK);
        GameAuthRow row = rowOf(null, game.getShareToken());

        assertThat(GameAuthScope.of(game, game.getShareToken()).linkAccess()).isTrue();
        assertThat(GameAuthScope.of(row, game.getShareToken()).linkAccess()).isTrue();
        assertThat(GameAuthScope.of(game).linkAccess()).isFalse();
        assertThat(GameAuthScope.of(row, null).linkAccess()).isFalse();
        assertThat(GameAuthScope.of(game, "another").linkAccess()).isFalse();
        assertThat(GameAuthScope.of(row, "another").linkAccess()).isFalse();
    }

    private static GameAuthRow rowOf(Instant resultRecordedAt, String shareToken) {
        return new AuthRow(10L, GameStatus.COMPLETE, GameVisibility.PRIVATE, null, null, resultRecordedAt, shareToken);
    }

    private record AuthRow(
            Long getId,
            GameStatus getGameStatus,
            GameVisibility getAudience,
            Long getLeagueId,
            Long getGroupId,
            Instant getResultRecordedAt,
            String getShareToken)
            implements GameAuthRow {}
}
