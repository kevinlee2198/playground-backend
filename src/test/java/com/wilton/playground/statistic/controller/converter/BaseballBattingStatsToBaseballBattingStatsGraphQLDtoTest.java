package com.wilton.playground.statistic.controller.converter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.wilton.playground.core.domain.Game;
import com.wilton.playground.statistic.controller.dto.BaseballBattingStatsGraphQLDto;
import com.wilton.playground.statistic.domain.baseball.BaseballBattingStats;
import com.wilton.playground.user.domain.PlaygroundUser;
import org.junit.jupiter.api.Test;

class BaseballBattingStatsToBaseballBattingStatsGraphQLDtoTest {

    private final BaseballBattingStatsToBaseballBattingStatsGraphQLDto converter =
            new BaseballBattingStatsToBaseballBattingStatsGraphQLDto();

    @Test
    void convert_mapsAllFieldsCorrectly() {
        BaseballBattingStats entity = new BaseballBattingStats();
        entity.setId(42L);

        PlaygroundUser player = new PlaygroundUser();
        player.setId(10L);
        entity.setUser(player);

        Game game = new Game();
        game.setId(5L);
        entity.setGame(game);

        entity.setAtBats(4);
        entity.setRuns(1);
        entity.setHits(2);
        entity.setDoubles(1);
        entity.setTriples(0);
        entity.setHomeRuns(1);
        entity.setRbi(3);
        entity.setWalks(2);
        entity.setStrikeouts(1);
        entity.setStolenBases(1);
        entity.setCaughtStealing(0);
        entity.setHitByPitch(0);
        entity.setSacrifices(0);
        entity.setBattingAverage(0.5f);

        BaseballBattingStatsGraphQLDto result = converter.convert(entity);

        assertNotNull(result);
        assertEquals(42L, result.getId());
        assertEquals(10L, result.getUserId());
        assertEquals(5L, result.getGameId());
        assertEquals(4, result.getAtBats());
        assertEquals(1, result.getRuns());
        assertEquals(2, result.getHits());
        assertEquals(1, result.getDoubles());
        assertEquals(0, result.getTriples());
        assertEquals(1, result.getHomeRuns());
        assertEquals(3, result.getRbi());
        assertEquals(2, result.getWalks());
        assertEquals(1, result.getStrikeouts());
        assertEquals(1, result.getStolenBases());
        assertEquals(0, result.getCaughtStealing());
        assertEquals(0, result.getHitByPitch());
        assertEquals(0, result.getSacrifices());
        assertEquals(0.5f, result.getBattingAverage());
    }

    @Test
    void convert_nullStatFields_mapsNullValues() {
        BaseballBattingStats entity = new BaseballBattingStats();
        entity.setId(1L);

        PlaygroundUser player = new PlaygroundUser();
        player.setId(1L);
        entity.setUser(player);

        Game game = new Game();
        game.setId(1L);
        entity.setGame(game);

        BaseballBattingStatsGraphQLDto result = converter.convert(entity);

        assertNotNull(result);
        assertEquals(1L, result.getId());
        assertNull(result.getAtBats());
        assertNull(result.getRuns());
        assertNull(result.getHits());
        assertNull(result.getDoubles());
        assertNull(result.getTriples());
        assertNull(result.getHomeRuns());
        assertNull(result.getRbi());
        assertNull(result.getWalks());
        assertNull(result.getStrikeouts());
        assertNull(result.getStolenBases());
        assertNull(result.getCaughtStealing());
        assertNull(result.getHitByPitch());
        assertNull(result.getSacrifices());
        assertNull(result.getBattingAverage());
    }
}
