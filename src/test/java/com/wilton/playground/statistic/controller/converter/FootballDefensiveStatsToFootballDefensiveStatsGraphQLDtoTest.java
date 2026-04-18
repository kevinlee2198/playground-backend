package com.wilton.playground.statistic.controller.converter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.wilton.playground.core.domain.Game;
import com.wilton.playground.statistic.controller.dto.FootballDefensiveStatsGraphQLDto;
import com.wilton.playground.statistic.domain.football.FootballDefensiveStats;
import com.wilton.playground.user.domain.PlaygroundUser;
import org.junit.jupiter.api.Test;

class FootballDefensiveStatsToFootballDefensiveStatsGraphQLDtoTest {

    private final FootballDefensiveStatsToFootballDefensiveStatsGraphQLDto converter =
            new FootballDefensiveStatsToFootballDefensiveStatsGraphQLDto();

    @Test
    void convert_mapsAllFieldsCorrectly() {
        FootballDefensiveStats entity = new FootballDefensiveStats();
        entity.setId(55L);

        PlaygroundUser player = new PlaygroundUser();
        player.setId(20L);
        entity.setUser(player);

        Game game = new Game();
        game.setId(7L);
        entity.setGame(game);

        entity.setSoloTackles(6);
        entity.setAssistedTackles(3);
        entity.setSacks(2);
        entity.setTacklesForLoss(4);
        entity.setPassesDefended(2);
        entity.setInterceptions(1);
        entity.setInterceptionReturnYards(18);
        entity.setInterceptionReturnTouchdowns(0);
        entity.setForcedFumbles(1);
        entity.setFumbleRecoveries(1);
        entity.setFumbleReturnYards(5);
        entity.setFumbleReturnTouchdowns(0);
        entity.setSafeties(1);

        FootballDefensiveStatsGraphQLDto result = converter.convert(entity);

        assertNotNull(result);
        assertEquals(55L, result.getId());
        assertEquals(20L, result.getUserId());
        assertEquals(7L, result.getGameId());
        assertEquals(6, result.getSoloTackles());
        assertEquals(3, result.getAssistedTackles());
        assertEquals(2, result.getSacks());
        assertEquals(4, result.getTacklesForLoss());
        assertEquals(2, result.getPassesDefended());
        assertEquals(1, result.getInterceptions());
        assertEquals(18, result.getInterceptionReturnYards());
        assertEquals(0, result.getInterceptionReturnTouchdowns());
        assertEquals(1, result.getForcedFumbles());
        assertEquals(1, result.getFumbleRecoveries());
        assertEquals(5, result.getFumbleReturnYards());
        assertEquals(0, result.getFumbleReturnTouchdowns());
        assertEquals(1, result.getSafeties());
    }

    @Test
    void convert_nullStatFields_mapsNullValues() {
        FootballDefensiveStats entity = new FootballDefensiveStats();
        entity.setId(1L);

        PlaygroundUser player = new PlaygroundUser();
        player.setId(1L);
        entity.setUser(player);

        Game game = new Game();
        game.setId(1L);
        entity.setGame(game);

        FootballDefensiveStatsGraphQLDto result = converter.convert(entity);

        assertNotNull(result);
        assertEquals(1L, result.getId());
        assertEquals(null, result.getSoloTackles());
        assertEquals(null, result.getAssistedTackles());
        assertEquals(null, result.getSacks());
        assertEquals(null, result.getTacklesForLoss());
        assertEquals(null, result.getPassesDefended());
        assertEquals(null, result.getInterceptions());
        assertEquals(null, result.getInterceptionReturnYards());
        assertEquals(null, result.getInterceptionReturnTouchdowns());
        assertEquals(null, result.getForcedFumbles());
        assertEquals(null, result.getFumbleRecoveries());
        assertEquals(null, result.getFumbleReturnYards());
        assertEquals(null, result.getFumbleReturnTouchdowns());
        assertEquals(null, result.getSafeties());
    }
}
