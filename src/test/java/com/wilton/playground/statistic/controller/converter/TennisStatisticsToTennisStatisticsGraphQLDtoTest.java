package com.wilton.playground.statistic.controller.converter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.Player;
import com.wilton.playground.statistic.controller.dto.TennisStatisticsGraphQLDto;
import com.wilton.playground.statistic.domain.tennis.TennisStatistics;
import org.junit.jupiter.api.Test;

class TennisStatisticsToTennisStatisticsGraphQLDtoTest {

    private final TennisStatisticsToTennisStatisticsGraphQLDto converter =
            new TennisStatisticsToTennisStatisticsGraphQLDto();

    @Test
    void convert_mapsAllFieldsCorrectly() {
        TennisStatistics entity = new TennisStatistics();
        entity.setId(42L);

        Player player = new Player();
        player.setId(10L);
        entity.setPlayer(player);

        Game game = new Game();
        game.setId(5L);
        entity.setGame(game);

        entity.setAces(12);
        entity.setDoubleFaults(3);
        entity.setFirstServesIn(45);
        entity.setFirstServeAttempts(60);
        entity.setFirstServePointsWon(35);
        entity.setFirstServePointsPlayed(45);
        entity.setSecondServePointsWon(8);
        entity.setSecondServePointsPlayed(15);
        entity.setBreakPointsConverted(4);
        entity.setBreakPointsFaced(7);
        entity.setReturnPointsWon(25);
        entity.setReturnPointsPlayed(55);
        entity.setWinners(30);
        entity.setUnforcedErrors(18);
        entity.setTotalPointsWon(68);

        TennisStatisticsGraphQLDto result = converter.convert(entity);

        assertNotNull(result);
        assertEquals(42L, result.getId());
        assertEquals(10L, result.getPlayerId());
        assertEquals(5L, result.getGameId());
        assertEquals(12, result.getAces());
        assertEquals(3, result.getDoubleFaults());
        assertEquals(45, result.getFirstServesIn());
        assertEquals(60, result.getFirstServeAttempts());
        assertEquals(35, result.getFirstServePointsWon());
        assertEquals(45, result.getFirstServePointsPlayed());
        assertEquals(8, result.getSecondServePointsWon());
        assertEquals(15, result.getSecondServePointsPlayed());
        assertEquals(4, result.getBreakPointsConverted());
        assertEquals(7, result.getBreakPointsFaced());
        assertEquals(25, result.getReturnPointsWon());
        assertEquals(55, result.getReturnPointsPlayed());
        assertEquals(30, result.getWinners());
        assertEquals(18, result.getUnforcedErrors());
        assertEquals(68, result.getTotalPointsWon());
    }

    @Test
    void convert_nullStatFields_mapsNullValues() {
        TennisStatistics entity = new TennisStatistics();
        entity.setId(1L);

        Player player = new Player();
        player.setId(1L);
        entity.setPlayer(player);

        Game game = new Game();
        game.setId(1L);
        entity.setGame(game);

        TennisStatisticsGraphQLDto result = converter.convert(entity);

        assertNotNull(result);
        assertEquals(1L, result.getId());
        assertEquals(null, result.getAces());
        assertEquals(null, result.getDoubleFaults());
        assertEquals(null, result.getFirstServesIn());
        assertEquals(null, result.getFirstServeAttempts());
        assertEquals(null, result.getFirstServePointsWon());
        assertEquals(null, result.getFirstServePointsPlayed());
        assertEquals(null, result.getSecondServePointsWon());
        assertEquals(null, result.getSecondServePointsPlayed());
        assertEquals(null, result.getBreakPointsConverted());
        assertEquals(null, result.getBreakPointsFaced());
        assertEquals(null, result.getReturnPointsWon());
        assertEquals(null, result.getReturnPointsPlayed());
        assertEquals(null, result.getWinners());
        assertEquals(null, result.getUnforcedErrors());
        assertEquals(null, result.getTotalPointsWon());
    }
}
