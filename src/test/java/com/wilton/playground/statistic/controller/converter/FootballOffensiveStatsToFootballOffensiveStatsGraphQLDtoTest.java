package com.wilton.playground.statistic.controller.converter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.wilton.playground.core.domain.Game;
import com.wilton.playground.statistic.controller.dto.FootballOffensiveStatsGraphQLDto;
import com.wilton.playground.statistic.domain.football.FootballOffensiveStats;
import com.wilton.playground.user.domain.PlaygroundUser;
import org.junit.jupiter.api.Test;

class FootballOffensiveStatsToFootballOffensiveStatsGraphQLDtoTest {

    private final FootballOffensiveStatsToFootballOffensiveStatsGraphQLDto converter =
            new FootballOffensiveStatsToFootballOffensiveStatsGraphQLDto();

    @Test
    void convert_mapsAllFieldsCorrectly() {
        FootballOffensiveStats entity = new FootballOffensiveStats();
        entity.setId(42L);

        PlaygroundUser player = new PlaygroundUser();
        player.setId(10L);
        entity.setUser(player);

        Game game = new Game();
        game.setId(5L);
        entity.setGame(game);

        entity.setCompletions(22);
        entity.setPassAttempts(35);
        entity.setPassingYards(280);
        entity.setPassingTouchdowns(3);
        entity.setInterceptionsThrown(1);
        entity.setSacksTaken(2);
        entity.setSackYardsLost(14);
        entity.setRushAttempts(8);
        entity.setRushingYards(45);
        entity.setRushingTouchdowns(1);
        entity.setFumbles(1);
        entity.setFumblesLost(0);
        entity.setReceptions(6);
        entity.setTargets(9);
        entity.setReceivingYards(72);
        entity.setReceivingTouchdowns(1);

        FootballOffensiveStatsGraphQLDto result = converter.convert(entity);

        assertNotNull(result);
        assertEquals(42L, result.getId());
        assertEquals(10L, result.getUserId());
        assertEquals(5L, result.getGameId());
        assertEquals(22, result.getCompletions());
        assertEquals(35, result.getPassAttempts());
        assertEquals(280, result.getPassingYards());
        assertEquals(3, result.getPassingTouchdowns());
        assertEquals(1, result.getInterceptionsThrown());
        assertEquals(2, result.getSacksTaken());
        assertEquals(14, result.getSackYardsLost());
        assertEquals(8, result.getRushAttempts());
        assertEquals(45, result.getRushingYards());
        assertEquals(1, result.getRushingTouchdowns());
        assertEquals(1, result.getFumbles());
        assertEquals(0, result.getFumblesLost());
        assertEquals(6, result.getReceptions());
        assertEquals(9, result.getTargets());
        assertEquals(72, result.getReceivingYards());
        assertEquals(1, result.getReceivingTouchdowns());
    }

    @Test
    void convert_nullStatFields_mapsNullValues() {
        FootballOffensiveStats entity = new FootballOffensiveStats();
        entity.setId(1L);

        PlaygroundUser player = new PlaygroundUser();
        player.setId(1L);
        entity.setUser(player);

        Game game = new Game();
        game.setId(1L);
        entity.setGame(game);

        FootballOffensiveStatsGraphQLDto result = converter.convert(entity);

        assertNotNull(result);
        assertEquals(1L, result.getId());
        assertEquals(null, result.getCompletions());
        assertEquals(null, result.getPassAttempts());
        assertEquals(null, result.getPassingYards());
        assertEquals(null, result.getPassingTouchdowns());
        assertEquals(null, result.getInterceptionsThrown());
        assertEquals(null, result.getSacksTaken());
        assertEquals(null, result.getSackYardsLost());
        assertEquals(null, result.getRushAttempts());
        assertEquals(null, result.getRushingYards());
        assertEquals(null, result.getRushingTouchdowns());
        assertEquals(null, result.getFumbles());
        assertEquals(null, result.getFumblesLost());
        assertEquals(null, result.getReceptions());
        assertEquals(null, result.getTargets());
        assertEquals(null, result.getReceivingYards());
        assertEquals(null, result.getReceivingTouchdowns());
    }
}
