package com.wilton.playground.integration;

import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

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
        String redsRoster = "game.participants.edges[?(@.node.id == '%s')].node.roster".formatted(redsInstanceId);
        player.document("""
                        query { game(id: "%s") { participants(first: 10) { edges { node {
                          id ... on TeamInstance { roster { ... on User { id } } }
                        } } } } }
                        """.formatted(gameId))
                .execute()
                .path(redsRoster + "[*].id")
                .entityList(String.class)
                .containsExactly(playerId.toString());
        leagueOwner
                .document("""
                        query { game(id: "%s") { participants(first: 10) { edges { node {
                          id ... on TeamInstance { roster { __typename ... on User { id } } }
                        } } } } }
                        """.formatted(gameId))
                .execute()
                .path(redsRoster + "[*].__typename")
                .entityList(String.class)
                .containsExactly("HiddenUser");
    }

    private HttpGraphQlTester provisionedTester(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return tester;
    }
}
