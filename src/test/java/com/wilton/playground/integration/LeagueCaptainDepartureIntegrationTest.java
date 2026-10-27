package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.league.competition.event.LeagueTeamCaptainChangedEvent;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.event.EventListener;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

/**
 * A captain who leaves or is removed from a league stops being the captain of their teams there, and
 * is denied the captain-only result mutations. Events are collected by a listener bean rather than
 * {@code @RecordApplicationEvents}: mutations run on server threads, which that holder does not see.
 */
class LeagueCaptainDepartureIntegrationTest extends AbstractIntegrationTest {

    @TestConfiguration
    static class CaptainEventCollector {

        @Bean
        List<LeagueTeamCaptainChangedEvent> capturedCaptainEvents() {
            return new CopyOnWriteArrayList<>();
        }

        @EventListener
        void on(LeagueTeamCaptainChangedEvent event) {
            capturedCaptainEvents().add(event);
        }
    }

    @Autowired
    private List<LeagueTeamCaptainChangedEvent> capturedCaptainEvents;

    private HttpGraphQlTester admin;
    private HttpGraphQlTester homeCaptain;
    private HttpGraphQlTester awayCaptain;
    private Long homeId;
    private LeagueTestFixtures fixtures;
    private String leagueId;
    private String redsId;
    private String bluesId;
    private String reportedGameId;
    private String unreportedGameId;

    @BeforeEach
    void seed() {
        admin = provisionedTester("captain-dep-admin");
        homeCaptain = provisionedTester("captain-dep-home");
        awayCaptain = provisionedTester("captain-dep-away");
        homeId = getCurrentUserId(homeCaptain);
        Long awayId = getCurrentUserId(awayCaptain);
        fixtures = new LeagueTestFixtures(admin);

        String orgId = fixtures.createOrganization("Metro");
        leagueId = fixtures.createLeague(orgId, "Open", "PUBLIC");
        String seasonId = fixtures.createSeason(leagueId);
        redsId = fixtures.createTeam(seasonId, "Reds");
        bluesId = fixtures.createTeam(seasonId, "Blues");
        fixtures.addMember(leagueId, homeCaptain, homeId);
        fixtures.addMember(leagueId, awayCaptain, awayId);
        fixtures.rosterAndCaptain(redsId, fixtures.leaguePlayerId(leagueId, homeId), homeId);
        fixtures.rosterAndCaptain(bluesId, fixtures.leaguePlayerId(leagueId, awayId), awayId);
        reportedGameId = fixtures.scheduleGame(leagueId, seasonId, redsId, bluesId, "PUBLIC");
        unreportedGameId = fixtures.scheduleGame(leagueId, seasonId, redsId, bluesId, "PUBLIC");

        // The away captain reports the first game, leaving it awaiting the home captain's confirmation.
        reportScore(awayCaptain, reportedGameId)
                .path("reportGameResultWithScore.__typename")
                .entity(String.class)
                .isEqualTo("ReportGameResultResponse");

        // Seeding publishes its own captain-assignment events; only departure events matter to the tests.
        capturedCaptainEvents.clear();
    }

    @Test
    void removedCaptain_isDeniedReportConfirmDispute() {
        fixtures.removeMember(leagueId, homeId);

        reportScore(homeCaptain, unreportedGameId)
                .path("reportGameResultWithScore.__typename")
                .entity(String.class)
                .isEqualTo("InsufficientLeagueRoleError");
        homeCaptain
                .document("""
                        mutation { confirmGameResult(input: { gameId: "%s" }) { __typename } }
                        """.formatted(reportedGameId))
                .execute()
                .path("confirmGameResult.__typename")
                .entity(String.class)
                .isEqualTo("InsufficientLeagueRoleError");
        homeCaptain
                .document("""
                        mutation { disputeGameResult(input: { gameId: "%s", note: "wrong" }) { __typename } }
                        """.formatted(reportedGameId))
                .execute()
                .path("disputeGameResult.__typename")
                .entity(String.class)
                .isEqualTo("InsufficientLeagueRoleError");
    }

    @Test
    void captainWhoLeaves_teamCaptainIsCleared() {
        homeCaptain
                .document("""
                        mutation { leaveLeague(leagueId: "%s") { __typename } }
                        """.formatted(leagueId))
                .execute()
                .path("leaveLeague.__typename")
                .entity(String.class)
                .isEqualTo("LeaveLeagueResponse");

        assertThat(captainOf("Reds")).isNull();
        assertThat(captainOf("Blues")).isNotNull();
    }

    @Test
    void removeMember_publishesCaptainChangedPerTeam() {
        fixtures.removeMember(leagueId, homeId);

        assertThat(captainOf("Reds")).isNull();
        List<LeagueTeamCaptainChangedEvent> departures = capturedCaptainEvents.stream()
                .filter(e -> homeId.equals(e.previousCaptainUserId()) && e.newCaptainUserId() == null)
                .toList();
        assertThat(departures).hasSize(1);
        LeagueTeamCaptainChangedEvent event = departures.getFirst();
        assertThat(event.changedById()).isEqualTo(getCurrentUserId(admin));
        assertThat(event.teamId()).isEqualTo(Long.valueOf(redsId));
        assertThat(event.leagueId()).isEqualTo(Long.valueOf(leagueId));
        assertThat(event.previousCaptainUserId()).isEqualTo(homeId);
        assertThat(event.newCaptainUserId()).isNull();
    }

    /** The captain object of the named team in the current season; null when the team has no captain. */
    private Object captainOf(String teamName) {
        List<Map> edges = admin.document("""
                        query { league(idOrSlug: "%s") { currentSeason { teams(first: 10) { edges { node {
                          name captain { id }
                        } } } } } }
                        """.formatted(leagueId))
                .execute()
                .path("league.currentSeason.teams.edges")
                .entityList(Map.class)
                .get();
        Map<?, ?> node = edges.stream()
                .map(edge -> (Map<?, ?>) edge.get("node"))
                .filter(candidate -> teamName.equals(candidate.get("name")))
                .findFirst()
                .orElseThrow();
        return node.get("captain");
    }

    private GraphQlTester.Response reportScore(HttpGraphQlTester reporter, String gameId) {
        return reporter.document("""
                        mutation { reportGameResultWithScore(input: {
                          gameId: "%s",
                          scores: { basketball: { teamScores: [
                            { teamInstanceId: "%s", value: 90 },
                            { teamInstanceId: "%s", value: 80 }
                          ] } }
                        }) { __typename } }
                        """.formatted(
                        gameId, fixtures.teamInstanceId(gameId, "Reds"), fixtures.teamInstanceId(gameId, "Blues")))
                .execute();
    }

    private HttpGraphQlTester provisionedTester(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return tester;
    }
}
