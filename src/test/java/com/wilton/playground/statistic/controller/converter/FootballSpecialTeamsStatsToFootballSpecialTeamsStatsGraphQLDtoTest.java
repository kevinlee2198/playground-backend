package com.wilton.playground.statistic.controller.converter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.wilton.playground.core.domain.Game;
import com.wilton.playground.statistic.controller.dto.FootballSpecialTeamsStatsGraphQLDto;
import com.wilton.playground.statistic.domain.football.FootballSpecialTeamsStats;
import com.wilton.playground.user.domain.PlaygroundUser;
import org.junit.jupiter.api.Test;

class FootballSpecialTeamsStatsToFootballSpecialTeamsStatsGraphQLDtoTest {

    private final FootballSpecialTeamsStatsToFootballSpecialTeamsStatsGraphQLDto converter =
            new FootballSpecialTeamsStatsToFootballSpecialTeamsStatsGraphQLDto();

    @Test
    void convert_mapsAllFieldsCorrectly() {
        FootballSpecialTeamsStats entity = new FootballSpecialTeamsStats();
        entity.setId(77L);

        PlaygroundUser player = new PlaygroundUser();
        player.setId(30L);
        entity.setUser(player);

        Game game = new Game();
        game.setId(9L);
        entity.setGame(game);

        entity.setFieldGoalsMade(3);
        entity.setFieldGoalsAttempted(4);
        entity.setLongestFieldGoal(52);
        entity.setExtraPointsMade(4);
        entity.setExtraPointsAttempted(4);
        entity.setPunts(5);
        entity.setPuntYards(220);
        entity.setLongestPunt(48);
        entity.setPuntReturns(2);
        entity.setPuntReturnYards(18);
        entity.setPuntReturnTouchdowns(0);
        entity.setKickReturns(3);
        entity.setKickReturnYards(67);
        entity.setKickReturnTouchdowns(1);

        FootballSpecialTeamsStatsGraphQLDto result = converter.convert(entity);

        assertNotNull(result);
        assertEquals(77L, result.getId());
        assertEquals(30L, result.getUserId());
        assertEquals(9L, result.getGameId());
        assertEquals(3, result.getFieldGoalsMade());
        assertEquals(4, result.getFieldGoalsAttempted());
        assertEquals(52, result.getLongestFieldGoal());
        assertEquals(4, result.getExtraPointsMade());
        assertEquals(4, result.getExtraPointsAttempted());
        assertEquals(5, result.getPunts());
        assertEquals(220, result.getPuntYards());
        assertEquals(48, result.getLongestPunt());
        assertEquals(2, result.getPuntReturns());
        assertEquals(18, result.getPuntReturnYards());
        assertEquals(0, result.getPuntReturnTouchdowns());
        assertEquals(3, result.getKickReturns());
        assertEquals(67, result.getKickReturnYards());
        assertEquals(1, result.getKickReturnTouchdowns());
    }

    @Test
    void convert_nullStatFields_mapsNullValues() {
        FootballSpecialTeamsStats entity = new FootballSpecialTeamsStats();
        entity.setId(1L);

        PlaygroundUser player = new PlaygroundUser();
        player.setId(1L);
        entity.setUser(player);

        Game game = new Game();
        game.setId(1L);
        entity.setGame(game);

        FootballSpecialTeamsStatsGraphQLDto result = converter.convert(entity);

        assertNotNull(result);
        assertEquals(1L, result.getId());
        assertEquals(null, result.getFieldGoalsMade());
        assertEquals(null, result.getFieldGoalsAttempted());
        assertEquals(null, result.getLongestFieldGoal());
        assertEquals(null, result.getExtraPointsMade());
        assertEquals(null, result.getExtraPointsAttempted());
        assertEquals(null, result.getPunts());
        assertEquals(null, result.getPuntYards());
        assertEquals(null, result.getLongestPunt());
        assertEquals(null, result.getPuntReturns());
        assertEquals(null, result.getPuntReturnYards());
        assertEquals(null, result.getPuntReturnTouchdowns());
        assertEquals(null, result.getKickReturns());
        assertEquals(null, result.getKickReturnYards());
        assertEquals(null, result.getKickReturnTouchdowns());
    }
}
