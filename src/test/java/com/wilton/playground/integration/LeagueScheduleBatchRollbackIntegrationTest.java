package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doThrow;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.league.competition.service.LeagueScheduleService;
import com.wilton.playground.league.competition.service.dto.CreateScheduledGameRequest;
import com.wilton.playground.league.competition.service.dto.CreateScheduledGamesServiceResult;
import com.wilton.playground.league.competition.service.dto.CreateScheduledGamesServiceResult.Item.Failure;
import com.wilton.playground.league.competition.service.dto.CreateScheduledGamesServiceResult.Item.Success;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class LeagueScheduleBatchRollbackIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private LeagueScheduleService leagueScheduleService;

    @MockitoSpyBean
    private GameParticipantService gameParticipantService;

    @Test
    void createScheduledGames_rowFailsAfterItsGameIsInserted_rollsBackThatRowOnly() {
        ScheduleSetup setup = leagueWithFailingAwayTeam("lsbr");

        GraphQlTester.Response response = setup.admin()
                .document("""
                        mutation { createScheduledGames(input: { games: [%s, %s, %s] }) {
                          ... on CreateScheduledGamesBatchResponse {
                            results { rowIndex result {
                              __typename
                              ... on CreateScheduledGameResponse { game { id } }
                            } }
                          }
                        } }""".formatted(
                                row(setup, setup.homeTeamId(), setup.awayTeamId(), 3),
                                row(setup, setup.homeTeamId(), setup.brokenTeamId(), 4),
                                row(setup, setup.awayTeamId(), setup.homeTeamId(), 5)))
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

        assertOnlySucceededRowsSaved(setup, firstGameId, thirdGameId);
    }

    @Test
    void createScheduledGames_insideCallersTransaction_eachRowStillCommitsOrRollsBackOnItsOwn() {
        ScheduleSetup setup = leagueWithFailingAwayTeam("lsbr-tx");
        PlaygroundPrincipal principal = ArchiveRaceSupport.principal(
                new ArchiveRaceSupport.Caller(setup.admin(), getCurrentUserId(setup.admin()), "lsbr-tx-admin"));
        List<CreateScheduledGameRequest> rows = List.of(
                request(setup, setup.homeTeamId(), setup.awayTeamId(), 3),
                request(setup, setup.homeTeamId(), setup.brokenTeamId(), 4),
                request(setup, setup.awayTeamId(), setup.homeTeamId(), 5));

        CreateScheduledGamesServiceResult result = new TransactionTemplate(transactionManager)
                .execute(_ -> leagueScheduleService.createScheduledGames(rows, principal));

        assertThat(result.results()).hasSize(3);
        assertThat(result.results().get(1))
                .isInstanceOfSatisfying(
                        Failure.class,
                        failure -> assertThat(failure.error())
                                .isInstanceOf(IllegalStateException.class)
                                .hasMessage("team instance insert failed"));
        Success first = (Success) result.results().get(0);
        Success third = (Success) result.results().get(2);
        assertOnlySucceededRowsSaved(
                setup, first.game().getId().toString(), third.game().getId().toString());
    }

    private void assertOnlySucceededRowsSaved(ScheduleSetup setup, String firstGameId, String thirdGameId) {
        assertThat(gameIdsInLeague(setup.leagueId())).containsExactlyInAnyOrder(firstGameId, thirdGameId);
        assertThat(sourceTeamIds(firstGameId)).containsExactlyInAnyOrder(setup.homeTeamId(), setup.awayTeamId());
        assertThat(sourceTeamIds(thirdGameId)).containsExactlyInAnyOrder(setup.awayTeamId(), setup.homeTeamId());
        assertThat(rosters.countSides()).isEqualTo(4);

        awaitEventPublicationsDrained();
        assertThat(scheduledGameNotifications(setup.homePlayer())).containsExactlyInAnyOrder(firstGameId, thirdGameId);
    }

    private ScheduleSetup leagueWithFailingAwayTeam(String prefix) {
        HttpGraphQlTester admin = provisionedTester(prefix + "-admin");
        LeagueTestFixtures fixtures = new LeagueTestFixtures(admin);
        String leagueId =
                fixtures.createLeague(fixtures.createOrganization("Rollback Org"), "Rollback League", "PUBLIC");
        String seasonId = fixtures.createSeason(leagueId);
        String homeTeamId = fixtures.createTeam(seasonId, "Home");
        String awayTeamId = fixtures.createTeam(seasonId, "Away");
        String brokenTeamId = fixtures.createTeam(seasonId, "Broken");
        HttpGraphQlTester homePlayer = rosteredMember(fixtures, leagueId, homeTeamId, prefix + "-home-player");
        new TransactionTemplate(transactionManager)
                .executeWithoutResult(_ -> doThrow(new IllegalStateException("team instance insert failed"))
                        .when(gameParticipantService)
                        .createTeamInstance(
                                any(),
                                argThat(request -> Long.valueOf(brokenTeamId).equals(request.getLeagueTeamId())),
                                any()));
        return new ScheduleSetup(admin, leagueId, seasonId, homeTeamId, awayTeamId, brokenTeamId, homePlayer);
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

    private static String row(ScheduleSetup setup, String homeTeamId, String awayTeamId, int daysAhead) {
        return """
                { leagueId: "%s", seasonId: "%s", homeTeamId: "%s", awayTeamId: "%s", localStart: "%s" }""".formatted(
                        setup.leagueId(),
                        setup.seasonId(),
                        homeTeamId,
                        awayTeamId,
                        LocalDateTime.now().plusDays(daysAhead));
    }

    private static CreateScheduledGameRequest request(
            ScheduleSetup setup, String homeTeamId, String awayTeamId, int daysAhead) {
        return new CreateScheduledGameRequest(
                Long.valueOf(setup.leagueId()),
                Long.valueOf(setup.seasonId()),
                Long.valueOf(homeTeamId),
                Long.valueOf(awayTeamId),
                LocalDateTime.now().plusDays(daysAhead),
                null,
                null,
                null);
    }

    private List<String> gameIdsInLeague(String leagueId) {
        return jdbcTemplate.queryForList(
                "select id::text from game where league_id = ?", String.class, Long.parseLong(leagueId));
    }

    private List<String> sourceTeamIds(String gameId) {
        return rosters.leagueTeamsIn(Long.valueOf(gameId)).stream()
                .map(String::valueOf)
                .toList();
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

    private record ScheduleSetup(
            HttpGraphQlTester admin,
            String leagueId,
            String seasonId,
            String homeTeamId,
            String awayTeamId,
            String brokenTeamId,
            HttpGraphQlTester homePlayer) {}
}
