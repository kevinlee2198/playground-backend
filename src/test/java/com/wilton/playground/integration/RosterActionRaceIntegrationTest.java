package com.wilton.playground.integration;

import static com.wilton.playground.integration.ArchiveRaceSupport.waiterBehind;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.core.repository.TeamInstanceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

class RosterActionRaceIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private TeamInstanceRepository teamInstanceRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbc;

    private HttpGraphQlTester member;
    private Long memberId;
    private String gameId;
    private Long teamInstanceId;

    @BeforeEach
    void setUp() {
        HttpGraphQlTester admin = authenticatedTester("roster-race-admin");
        provisionUser(admin);
        LeagueTestFixtures leagues = new LeagueTestFixtures(admin);
        String leagueId = leagues.createLeague(leagues.createOrganization("Roster Org"), "Roster League", "PUBLIC");
        String seasonId = leagues.createSeason(leagueId);
        String homeTeamId = leagues.createTeam(seasonId, "Home");
        member = authenticatedTester("roster-race-member");
        memberId = getCurrentUserId(member);
        leagues.addMember(leagueId, member, memberId);
        leagues.addPlayerToTeam(homeTeamId, leagues.leaguePlayerId(leagueId, memberId));
        gameId = leagues.scheduleGame(leagueId, seasonId, homeTeamId, leagues.createTeam(seasonId, "Away"), "PUBLIC");
        teamInstanceId = Long.valueOf(leagues.teamInstanceId(gameId, "Home"));
    }

    @RepeatedTest(3)
    void aMemberTakenOffTheTeamWhileTheirOwnLeaveWaits_isRefused_andNothingIsPublished() throws Exception {
        long before = gameRevision(member, gameId);

        String answer = waiterBehind(
                transactionManager,
                jdbc,
                "team instance",
                () -> {
                    teamInstanceRepository.findWithLockById(teamInstanceId).orElseThrow();
                    teamInstanceRepository.removeUserFromTeamInstance(teamInstanceId, memberId);
                },
                "from team_instance",
                this::leave);

        assertThat(answer).isEqualTo("FORBIDDEN");
        assertThat(gameRevision(member, gameId)).isEqualTo(before);
    }

    private String leave() {
        var response = member.document("""
                        mutation { removeUserFromTeamInstance(input: { teamInstanceId: %d, userId: %d }) { __typename } }
                        """.formatted(teamInstanceId, memberId))
                .execute()
                .returnResponse();
        return response.getErrors().isEmpty()
                ? response.field("removeUserFromTeamInstance.__typename").getValue()
                : response.getErrors().getFirst().getErrorType().toString();
    }
}
