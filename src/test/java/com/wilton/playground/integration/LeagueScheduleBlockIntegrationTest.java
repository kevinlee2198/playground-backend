package com.wilton.playground.integration;

import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

/**
 * Guard: league scheduling snapshots a team's roster onto the game as a system path, so a block between a rostered
 * player and the scheduling admin never stops the game being scheduled or the player being put on it. Only
 * user-initiated direct adds refuse blocked accounts.
 */
class LeagueScheduleBlockIntegrationTest extends AbstractIntegrationTest {

    @Test
    void scheduleGame_succeeds_whenARosteredPlayerBlockedTheScheduler() {
        HttpGraphQlTester leagueOwner = provisionedTester("lsb-league-owner");
        Long leagueOwnerId = getCurrentUserId(leagueOwner);
        HttpGraphQlTester player = provisionedTester("lsb-player");
        Long playerId = getCurrentUserId(player);
        LeagueTestFixtures fixtures = new LeagueTestFixtures(leagueOwner);
        String orgId = fixtures.createOrganization("Block Schedule Org");
        String leagueId = fixtures.createLeague(orgId, "Block Schedule League", "PUBLIC");
        String seasonId = fixtures.createSeason(leagueId);
        String redsId = fixtures.createTeam(seasonId, "Reds");
        String bluesId = fixtures.createTeam(seasonId, "Blues");
        fixtures.addMember(leagueId, player, playerId);
        fixtures.rosterAndCaptain(redsId, fixtures.leaguePlayerId(leagueId, playerId), null);

        player.document("mutation { blockUser(input: { userId: %d }) { __typename } }".formatted(leagueOwnerId))
                .execute()
                .path("blockUser.__typename")
                .entity(String.class)
                .isEqualTo("BlockUserResponse");

        String gameId = fixtures.scheduleGame(leagueId, seasonId, redsId, bluesId, "PUBLIC");

        String redsInstanceId = fixtures.teamInstanceId(gameId, "Reds");
        leagueOwner
                .document("""
                        query { game(id: "%s") { participants(first: 10) { edges { node {
                          id ... on TeamInstance { roster { id } }
                        } } } } }
                        """.formatted(gameId))
                .execute()
                .path("game.participants.edges[?(@.node.id == '%s')].node.roster[*].id".formatted(redsInstanceId))
                .entityList(String.class)
                .containsExactly(playerId.toString());
    }

    private HttpGraphQlTester provisionedTester(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return tester;
    }
}
