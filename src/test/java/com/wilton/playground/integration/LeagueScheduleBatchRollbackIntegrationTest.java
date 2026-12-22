package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doThrow;

import com.wilton.playground.core.service.GameParticipantService;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

class LeagueScheduleBatchRollbackIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoSpyBean
    private GameParticipantService gameParticipantService;

    @Test
    void createScheduledGames_rowFailsAfterItsGameIsInserted_rollsBackThatRowOnly() {
        HttpGraphQlTester admin = provisionedTester("lsbr-admin");
        LeagueTestFixtures fixtures = new LeagueTestFixtures(admin);
        String leagueId =
                fixtures.createLeague(fixtures.createOrganization("Rollback Org"), "Rollback League", "PUBLIC");
        String seasonId = fixtures.createSeason(leagueId);
        String homeTeamId = fixtures.createTeam(seasonId, "Home");
        String awayTeamId = fixtures.createTeam(seasonId, "Away");
        String brokenTeamId = fixtures.createTeam(seasonId, "Broken");
        HttpGraphQlTester homePlayer = rosteredMember(fixtures, leagueId, homeTeamId, "lsbr-home-player");
        HttpGraphQlTester brokenPlayer = rosteredMember(fixtures, leagueId, brokenTeamId, "lsbr-broken-player");
        doThrow(new IllegalStateException("team instance insert failed"))
                .when(gameParticipantService)
                .createTeamInstance(
                        argThat(request -> Long.valueOf(brokenTeamId).equals(request.getSourceTeamId())), any());

        GraphQlTester.Response response = admin.document("""
                        mutation { createScheduledGames(input: { games: [%s, %s, %s] }) {
                          ... on CreateScheduledGamesBatchResponse {
                            results { rowIndex result {
                              __typename
                              ... on CreateScheduledGameResponse { game { id } }
                            } }
                          }
                        } }""".formatted(
                                row(leagueId, seasonId, homeTeamId, awayTeamId, 3),
                                row(leagueId, seasonId, homeTeamId, brokenTeamId, 4),
                                row(leagueId, seasonId, awayTeamId, homeTeamId, 5)))
                .execute();

        response.path("createScheduledGames.results[1].result.__typename")
                .entity(String.class)
                .isEqualTo("InvalidScheduleInputError");
        String firstGameId = response.path("createScheduledGames.results[0].result.game.id")
                .entity(String.class)
                .get();
        String thirdGameId = response.path("createScheduledGames.results[2].result.game.id")
                .entity(String.class)
                .get();

        assertThat(gameIdsInLeague(leagueId)).containsExactlyInAnyOrder(firstGameId, thirdGameId);
        assertThat(sourceTeamIds(firstGameId)).containsExactlyInAnyOrder(homeTeamId, awayTeamId);
        assertThat(sourceTeamIds(thirdGameId)).containsExactlyInAnyOrder(awayTeamId, homeTeamId);
        assertThat(jdbcTemplate.queryForObject("select count(*) from team_instance", Integer.class))
                .isEqualTo(4);

        awaitEventPublicationsDrained();
        assertThat(scheduledGameNotifications(homePlayer)).containsExactlyInAnyOrder(firstGameId, thirdGameId);
        assertThat(scheduledGameNotifications(brokenPlayer)).isEmpty();
    }

    private HttpGraphQlTester provisionedTester(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return tester;
    }

    private HttpGraphQlTester rosteredMember(
            LeagueTestFixtures fixtures, String leagueId, String teamId, String keycloakSub) {
        HttpGraphQlTester member = provisionedTester(keycloakSub);
        Long userId = getCurrentUserId(member);
        fixtures.addMember(leagueId, member, userId);
        fixtures.addPlayerToTeam(teamId, fixtures.leaguePlayerId(leagueId, userId));
        return member;
    }

    private static String row(String leagueId, String seasonId, String homeTeamId, String awayTeamId, int daysAhead) {
        return """
                { leagueId: "%s", seasonId: "%s", homeTeamId: "%s", awayTeamId: "%s", startDate: "%s" }""".formatted(
                        leagueId,
                        seasonId,
                        homeTeamId,
                        awayTeamId,
                        Instant.now().plus(daysAhead, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS));
    }

    private List<String> gameIdsInLeague(String leagueId) {
        return jdbcTemplate.queryForList(
                "select id::text from game where league_id = ?", String.class, Long.parseLong(leagueId));
    }

    private List<String> sourceTeamIds(String gameId) {
        return jdbcTemplate.queryForList(
                "select source_team_id::text from team_instance where game_id = ?",
                String.class,
                Long.parseLong(gameId));
    }

    private static List<String> scheduledGameNotifications(HttpGraphQlTester tester) {
        return tester
                .document("""
                        query { notifications(first: 50) { edges { node {
                          __typename ... on GameScheduledNotification { game { id } }
                        } } } }""")
                .execute()
                .path("notifications.edges[*].node")
                .entityList(new ParameterizedTypeReference<Map<String, Object>>() {})
                .get()
                .stream()
                .filter(node -> "GameScheduledNotification".equals(node.get("__typename")))
                .map(node -> (String) ((Map<?, ?>) node.get("game")).get("id"))
                .toList();
    }
}
