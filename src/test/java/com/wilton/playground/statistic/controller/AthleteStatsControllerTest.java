package com.wilton.playground.statistic.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.statistic.controller.dto.AbstractStatisticGraphQLDto;
import com.wilton.playground.statistic.controller.dto.BasketballStatsGraphQLDto;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;

class AthleteStatsControllerTest {

    private static final PlaygroundPrincipal VIEWER = TestConstants.principal(1L);

    private final GameService gameService = mock(GameService.class);
    private final GameGraphQLDtoFactory gameGraphQLDtoFactory = mock(GameGraphQLDtoFactory.class);
    private final AthleteStatsController controller = new AthleteStatsController(gameService, gameGraphQLDtoFactory);

    @Test
    void everyRowOfAGame_getsThatGame() {
        GameGraphQLDto game = visibleGame();
        AbstractStatisticGraphQLDto one = rowOf(10L);
        AbstractStatisticGraphQLDto another = rowOf(10L);

        assertThat(controller.game(List.of(one, another), VIEWER)).isEqualTo(Map.of(one, game, another, game));
    }

    @Test
    void aGameThatTheViewerMayNotSee_isLeftOut() {
        visibleGame();
        AbstractStatisticGraphQLDto visible = rowOf(10L);
        AbstractStatisticGraphQLDto notVisible = rowOf(99L);

        assertThat(controller.game(List.of(visible, notVisible), VIEWER)).containsOnlyKeys(visible);
    }

    private GameGraphQLDto visibleGame() {
        Game game = new Game();
        game.setId(10L);
        GameGraphQLDto dto = new GameGraphQLDto();
        dto.setId(10L);
        when(gameService.getGames(any(), any(), eq(VIEWER), eq(Set.of())))
                .thenReturn(Window.from(List.of(game), _ -> ScrollPosition.offset(), false));
        when(gameGraphQLDtoFactory.createMap(List.of(game))).thenReturn(Map.of(10L, dto));
        return dto;
    }

    private static AbstractStatisticGraphQLDto rowOf(Long gameId) {
        AbstractStatisticGraphQLDto row = new BasketballStatsGraphQLDto();
        row.setGameId(gameId);
        return row;
    }
}
