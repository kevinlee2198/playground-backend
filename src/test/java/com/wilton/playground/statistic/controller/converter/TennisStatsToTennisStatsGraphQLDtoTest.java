package com.wilton.playground.statistic.controller.converter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.wilton.playground.core.domain.Game;
import com.wilton.playground.statistic.controller.dto.TennisStatsGraphQLDto;
import com.wilton.playground.statistic.domain.tennis.TennisStats;
import com.wilton.playground.user.domain.PlaygroundUser;
import org.junit.jupiter.api.Test;

class TennisStatsToTennisStatsGraphQLDtoTest {

    private final TennisStatsToTennisStatsGraphQLDto converter = new TennisStatsToTennisStatsGraphQLDto();

    @Test
    void convert_mapsAllFieldsCorrectly() {
        TennisStats entity = new TennisStats();
        entity.setId(42L);

        PlaygroundUser user = new PlaygroundUser();
        user.setId(10L);
        entity.setUser(user);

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
        entity.setBreakPointOpportunities(9);
        entity.setBreakPointsSaved(5);
        entity.setBreakPointsFaced(7);
        entity.setReturnPointsWon(25);
        entity.setReturnPointsPlayed(55);
        entity.setWinners(30);
        entity.setUnforcedErrors(18);
        entity.setTotalPointsWon(68);

        TennisStatsGraphQLDto result = converter.convert(entity);

        assertNotNull(result);
        assertEquals(42L, result.getId());
        assertEquals(10L, result.getUserId());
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
        assertEquals(9, result.getBreakPointOpportunities());
        assertEquals(5, result.getBreakPointsSaved());
        assertEquals(7, result.getBreakPointsFaced());
        assertEquals(25, result.getReturnPointsWon());
        assertEquals(55, result.getReturnPointsPlayed());
        assertEquals(30, result.getWinners());
        assertEquals(18, result.getUnforcedErrors());
        assertEquals(68, result.getTotalPointsWon());
    }

    @Test
    void convert_nullStatFields_mapsNullValues() {
        TennisStats entity = new TennisStats();
        entity.setId(1L);

        PlaygroundUser user = new PlaygroundUser();
        user.setId(1L);
        entity.setUser(user);

        Game game = new Game();
        game.setId(1L);
        entity.setGame(game);

        TennisStatsGraphQLDto result = converter.convert(entity);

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
        assertEquals(null, result.getBreakPointOpportunities());
        assertEquals(null, result.getBreakPointsSaved());
        assertEquals(null, result.getBreakPointsFaced());
        assertEquals(null, result.getReturnPointsWon());
        assertEquals(null, result.getReturnPointsPlayed());
        assertEquals(null, result.getWinners());
        assertEquals(null, result.getUnforcedErrors());
        assertEquals(null, result.getTotalPointsWon());
    }
}
