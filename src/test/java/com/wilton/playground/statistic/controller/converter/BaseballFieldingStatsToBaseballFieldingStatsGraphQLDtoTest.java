package com.wilton.playground.statistic.controller.converter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.Player;
import com.wilton.playground.statistic.controller.dto.BaseballFieldingStatsGraphQLDto;
import com.wilton.playground.statistic.domain.baseball.BaseballFieldingStats;
import org.junit.jupiter.api.Test;

class BaseballFieldingStatsToBaseballFieldingStatsGraphQLDtoTest {

    private final BaseballFieldingStatsToBaseballFieldingStatsGraphQLDto converter =
            new BaseballFieldingStatsToBaseballFieldingStatsGraphQLDto();

    @Test
    void convert_mapsAllFieldsCorrectly() {
        BaseballFieldingStats entity = new BaseballFieldingStats();
        entity.setId(77L);

        Player player = new Player();
        player.setId(15L);
        entity.setPlayer(player);

        Game game = new Game();
        game.setId(3L);
        entity.setGame(game);

        entity.setPutouts(8);
        entity.setAssists(3);
        entity.setErrors(1);
        entity.setFieldingPercentage(0.917f);

        BaseballFieldingStatsGraphQLDto result = converter.convert(entity);

        assertNotNull(result);
        assertEquals(77L, result.getId());
        assertEquals(15L, result.getPlayerId());
        assertEquals(3L, result.getGameId());
        assertEquals(8, result.getPutouts());
        assertEquals(3, result.getAssists());
        assertEquals(1, result.getErrors());
        assertEquals(0.917f, result.getFieldingPercentage());
    }

    @Test
    void convert_nullStatFields_mapsNullValues() {
        BaseballFieldingStats entity = new BaseballFieldingStats();
        entity.setId(1L);

        Player player = new Player();
        player.setId(1L);
        entity.setPlayer(player);

        Game game = new Game();
        game.setId(1L);
        entity.setGame(game);

        BaseballFieldingStatsGraphQLDto result = converter.convert(entity);

        assertNotNull(result);
        assertEquals(1L, result.getId());
        assertNull(result.getPutouts());
        assertNull(result.getAssists());
        assertNull(result.getErrors());
        assertNull(result.getFieldingPercentage());
    }
}
