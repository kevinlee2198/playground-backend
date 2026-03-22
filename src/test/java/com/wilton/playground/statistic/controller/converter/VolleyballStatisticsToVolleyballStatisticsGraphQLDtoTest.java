package com.wilton.playground.statistic.controller.converter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.Player;
import com.wilton.playground.statistic.controller.dto.VolleyballStatisticsGraphQLDto;
import com.wilton.playground.statistic.domain.volleyball.VolleyballStatistics;
import org.junit.jupiter.api.Test;

class VolleyballStatisticsToVolleyballStatisticsGraphQLDtoTest {

    private final VolleyballStatisticsToVolleyballStatisticsGraphQLDto converter =
            new VolleyballStatisticsToVolleyballStatisticsGraphQLDto();

    @Test
    void convert_mapsAllFieldsCorrectly() {
        VolleyballStatistics entity = new VolleyballStatistics();
        entity.setId(42L);

        Player player = new Player();
        player.setId(10L);
        entity.setPlayer(player);

        Game game = new Game();
        game.setId(5L);
        entity.setGame(game);

        entity.setKills(12);
        entity.setAttackErrors(3);
        entity.setAttackAttempts(20);
        entity.setAces(5);
        entity.setServiceErrors(2);
        entity.setBlocks(4);
        entity.setBlockErrors(1);
        entity.setDigs(18);
        entity.setReceptionErrors(3);
        entity.setAssists(25);
        entity.setPoints(21);

        VolleyballStatisticsGraphQLDto result = converter.convert(entity);

        assertNotNull(result);
        assertEquals(42L, result.getId());
        assertEquals(10L, result.getPlayerId());
        assertEquals(5L, result.getGameId());
        assertEquals(12, result.getKills());
        assertEquals(3, result.getAttackErrors());
        assertEquals(20, result.getAttackAttempts());
        assertEquals(5, result.getAces());
        assertEquals(2, result.getServiceErrors());
        assertEquals(4, result.getBlocks());
        assertEquals(1, result.getBlockErrors());
        assertEquals(18, result.getDigs());
        assertEquals(3, result.getReceptionErrors());
        assertEquals(25, result.getAssists());
        assertEquals(21, result.getPoints());
    }

    @Test
    void convert_nullStatFields_mapsNullValues() {
        VolleyballStatistics entity = new VolleyballStatistics();
        entity.setId(1L);

        Player player = new Player();
        player.setId(1L);
        entity.setPlayer(player);

        Game game = new Game();
        game.setId(1L);
        entity.setGame(game);

        VolleyballStatisticsGraphQLDto result = converter.convert(entity);

        assertNotNull(result);
        assertEquals(1L, result.getId());
        assertEquals(null, result.getKills());
        assertEquals(null, result.getAttackErrors());
        assertEquals(null, result.getAttackAttempts());
        assertEquals(null, result.getAces());
        assertEquals(null, result.getServiceErrors());
        assertEquals(null, result.getBlocks());
        assertEquals(null, result.getBlockErrors());
        assertEquals(null, result.getDigs());
        assertEquals(null, result.getReceptionErrors());
        assertEquals(null, result.getAssists());
        assertEquals(null, result.getPoints());
    }
}
