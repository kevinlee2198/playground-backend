package com.wilton.playground.statistic.controller.converter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.wilton.playground.core.domain.Game;
import com.wilton.playground.statistic.controller.dto.BaseballPitchingStatsGraphQLDto;
import com.wilton.playground.statistic.domain.baseball.BaseballPitchingStats;
import com.wilton.playground.user.domain.PlaygroundUser;
import org.junit.jupiter.api.Test;

class BaseballPitchingStatsToBaseballPitchingStatsGraphQLDtoTest {

    private final BaseballPitchingStatsToBaseballPitchingStatsGraphQLDto converter =
            new BaseballPitchingStatsToBaseballPitchingStatsGraphQLDto();

    @Test
    void convert_mapsAllFieldsCorrectly() {
        BaseballPitchingStats entity = new BaseballPitchingStats();
        entity.setId(55L);

        PlaygroundUser player = new PlaygroundUser();
        player.setId(20L);
        entity.setUser(player);

        Game game = new Game();
        game.setId(7L);
        entity.setGame(game);

        // 19 thirds = 6 whole innings + 1 third = 6.1f in baseball notation
        entity.setInningsPitchedThirds(19);
        entity.setHitsAllowed(5);
        entity.setRunsAllowed(2);
        entity.setEarnedRuns(2);
        entity.setWalks(1);
        entity.setStrikeouts(8);
        entity.setHomeRunsAllowed(0);
        entity.setHitBatsmen(1);
        entity.setWildPitches(0);
        entity.setPitchCount(95);
        entity.setWin(true);
        entity.setLoss(false);
        entity.setCreditedSave(false);
        entity.setEra(2.84f);

        BaseballPitchingStatsGraphQLDto result = converter.convert(entity);

        assertNotNull(result);
        assertEquals(55L, result.getId());
        assertEquals(20L, result.getUserId());
        assertEquals(7L, result.getGameId());
        // 19 thirds → 6.1f
        assertEquals(6.1f, result.getInningsPitched());
        assertEquals(5, result.getHitsAllowed());
        assertEquals(2, result.getRunsAllowed());
        assertEquals(2, result.getEarnedRuns());
        assertEquals(1, result.getWalks());
        assertEquals(8, result.getStrikeouts());
        assertEquals(0, result.getHomeRunsAllowed());
        assertEquals(1, result.getHitBatsmen());
        assertEquals(0, result.getWildPitches());
        assertEquals(95, result.getPitchCount());
        assertEquals(true, result.getWin());
        assertEquals(false, result.getLoss());
        assertEquals(false, result.getCreditedSave());
        assertEquals(2.84f, result.getEra());
    }

    @Test
    void convert_inningsPitchedThirds_20_maps_to_6_2() {
        BaseballPitchingStats entity = new BaseballPitchingStats();
        entity.setId(1L);

        PlaygroundUser player = new PlaygroundUser();
        player.setId(1L);
        entity.setUser(player);

        Game game = new Game();
        game.setId(1L);
        entity.setGame(game);

        // 20 thirds = 6 whole innings + 2 thirds = 6.2f in baseball notation
        entity.setInningsPitchedThirds(20);

        BaseballPitchingStatsGraphQLDto result = converter.convert(entity);

        assertNotNull(result);
        assertEquals(6.2f, result.getInningsPitched());
    }

    @Test
    void convert_nullStatFields_mapsNullValues() {
        BaseballPitchingStats entity = new BaseballPitchingStats();
        entity.setId(1L);

        PlaygroundUser player = new PlaygroundUser();
        player.setId(1L);
        entity.setUser(player);

        Game game = new Game();
        game.setId(1L);
        entity.setGame(game);

        BaseballPitchingStatsGraphQLDto result = converter.convert(entity);

        assertNotNull(result);
        assertEquals(1L, result.getId());
        assertNull(result.getInningsPitched());
        assertNull(result.getHitsAllowed());
        assertNull(result.getRunsAllowed());
        assertNull(result.getEarnedRuns());
        assertNull(result.getWalks());
        assertNull(result.getStrikeouts());
        assertNull(result.getHomeRunsAllowed());
        assertNull(result.getHitBatsmen());
        assertNull(result.getWildPitches());
        assertNull(result.getPitchCount());
        assertNull(result.getWin());
        assertNull(result.getLoss());
        assertNull(result.getCreditedSave());
        assertNull(result.getEra());
    }
}
