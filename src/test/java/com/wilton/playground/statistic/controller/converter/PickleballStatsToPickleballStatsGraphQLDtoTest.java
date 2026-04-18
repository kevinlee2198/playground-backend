package com.wilton.playground.statistic.controller.converter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.wilton.playground.core.domain.Game;
import com.wilton.playground.statistic.controller.dto.PickleballStatsGraphQLDto;
import com.wilton.playground.statistic.domain.pickleball.PickleballStats;
import com.wilton.playground.user.domain.PlaygroundUser;
import org.junit.jupiter.api.Test;

class PickleballStatsToPickleballStatsGraphQLDtoTest {

    private final PickleballStatsToPickleballStatsGraphQLDto converter =
            new PickleballStatsToPickleballStatsGraphQLDto();

    @Test
    void convert_mapsAllFieldsCorrectly() {
        PickleballStats entity = new PickleballStats();
        entity.setId(42L);

        PlaygroundUser player = new PlaygroundUser();
        player.setId(10L);
        entity.setUser(player);

        Game game = new Game();
        game.setId(5L);
        entity.setGame(game);

        entity.setAces(8);
        entity.setFaults(3);
        entity.setDoubleFaults(1);
        entity.setPointsWon(25);
        entity.setWinners(12);
        entity.setUnforcedErrors(5);
        entity.setForcedErrors(4);
        entity.setDinks(15);
        entity.setDrives(10);
        entity.setDrops(7);
        entity.setLobs(3);
        entity.setVolleys(9);
        entity.setOverheads(2);

        PickleballStatsGraphQLDto result = converter.convert(entity);

        assertNotNull(result);
        assertEquals(42L, result.getId());
        assertEquals(10L, result.getUserId());
        assertEquals(5L, result.getGameId());
        assertEquals(8, result.getAces());
        assertEquals(3, result.getFaults());
        assertEquals(1, result.getDoubleFaults());
        assertEquals(25, result.getPointsWon());
        assertEquals(12, result.getWinners());
        assertEquals(5, result.getUnforcedErrors());
        assertEquals(4, result.getForcedErrors());
        assertEquals(15, result.getDinks());
        assertEquals(10, result.getDrives());
        assertEquals(7, result.getDrops());
        assertEquals(3, result.getLobs());
        assertEquals(9, result.getVolleys());
        assertEquals(2, result.getOverheads());
    }

    @Test
    void convert_nullStatFields_mapsNullValues() {
        PickleballStats entity = new PickleballStats();
        entity.setId(1L);

        PlaygroundUser player = new PlaygroundUser();
        player.setId(1L);
        entity.setUser(player);

        Game game = new Game();
        game.setId(1L);
        entity.setGame(game);

        PickleballStatsGraphQLDto result = converter.convert(entity);

        assertNotNull(result);
        assertEquals(1L, result.getId());
        assertEquals(null, result.getAces());
        assertEquals(null, result.getFaults());
        assertEquals(null, result.getDoubleFaults());
        assertEquals(null, result.getPointsWon());
        assertEquals(null, result.getWinners());
        assertEquals(null, result.getUnforcedErrors());
        assertEquals(null, result.getForcedErrors());
        assertEquals(null, result.getDinks());
        assertEquals(null, result.getDrives());
        assertEquals(null, result.getDrops());
        assertEquals(null, result.getLobs());
        assertEquals(null, result.getVolleys());
        assertEquals(null, result.getOverheads());
    }
}
