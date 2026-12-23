package com.wilton.playground.integration;

import static com.wilton.playground.integration.ArchiveRaceSupport.DONE;
import static com.wilton.playground.integration.ArchiveRaceSupport.outcome;
import static com.wilton.playground.integration.ArchiveRaceSupport.principal;
import static com.wilton.playground.integration.ArchiveRaceSupport.typename;
import static com.wilton.playground.integration.ArchiveRaceSupport.waiterBehind;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.integration.ArchiveRaceSupport.Caller;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

class TeamInstanceDeletionRaceIntegrationTest extends AbstractIntegrationTest {

    private static final int ROUNDS = 3;

    @Autowired
    private GameParticipantService gameParticipantService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbc;

    private Caller adminCaller;
    private PlaygroundPrincipal admin;
    private Caller streamer;
    private String gameId;
    private Long homeId;
    private Long awayId;
    private Long mediaId;

    @BeforeEach
    void setUp() {
        HttpGraphQlTester adminTester = authenticatedTester("team-delete-admin");
        adminCaller = new Caller(adminTester, getCurrentUserId(adminTester), "team-delete-admin");
        admin = principal(adminCaller);
        LeagueTestFixtures leagues = new LeagueTestFixtures(adminTester);
        String leagueId = leagues.createLeague(leagues.createOrganization("Delete Org"), "Delete League", "PUBLIC");
        String seasonId = leagues.createSeason(leagueId);
        String homeTeamId = leagues.createTeam(seasonId, "Home");
        HttpGraphQlTester streamerTester = authenticatedTester("team-delete-streamer");
        streamer = new Caller(streamerTester, getCurrentUserId(streamerTester), "team-delete-streamer");
        leagues.addMember(leagueId, streamerTester, streamer.id());
        leagues.addPlayerToTeam(homeTeamId, leagues.leaguePlayerId(leagueId, streamer.id()));
        gameId = leagues.scheduleGame(leagueId, seasonId, homeTeamId, leagues.createTeam(seasonId, "Away"), "PUBLIC");
        homeId = Long.valueOf(leagues.teamInstanceId(gameId, "Home"));
        awayId = Long.valueOf(leagues.teamInstanceId(gameId, "Away"));
        mediaId = jdbc.queryForObject(
                "INSERT INTO game_media (game_id, user_id, media_type, media_source, url, last_heartbeat_at)"
                        + " VALUES (?, ?, 'LIVESTREAM', 'YOUTUBE', 'https://example.test/live', now()) RETURNING id",
                Long.class,
                Long.valueOf(gameId),
                streamer.id());
    }

    @RepeatedTest(ROUNDS)
    void deletingATeamWhileItsStreamerIsRemoved_doesNotDeadlock() throws Exception {
        assertNoDeadlock(() -> gameParticipantService.deleteTeamInstance(homeId, admin));
    }

    @RepeatedTest(ROUNDS)
    void deletingSeveralTeamsWhileAStreamerIsRemoved_doesNotDeadlock() throws Exception {
        assertNoDeadlock(() -> gameParticipantService.deleteTeamInstances(Set.of(homeId, awayId), admin));
    }

    @ParameterizedTest
    @ValueSource(strings = {"name: \"Renamed\"", "userIds: []"})
    void editingATeamWhileItIsDeleted_answersNotFound(String edit) throws Exception {
        List<String> outcomes = behindTheMediaRow(
                () -> gameParticipantService.deleteTeamInstance(homeId, admin),
                () -> typename(
                        adminCaller,
                        "updateGameParticipant(input: { teamInstance: { id: %d, %s } })".formatted(homeId, edit)));

        assertThat(outcomes).containsExactly(DONE, "ParticipantNotFoundError");
    }

    @ParameterizedTest
    @ValueSource(strings = {"name: \"Renamed\"", "userIds: []"})
    void editingSeveralTeamsAfterOneIsDeleted_editsNone(String edit) throws Exception {
        long before = gameRevision(adminCaller.tester(), gameId);

        List<String> outcomes = behindTheMediaRow(
                () -> gameParticipantService.deleteTeamInstance(homeId, admin), () -> editBothTeams(homeId, edit));

        assertThat(outcomes).containsExactly(DONE, "ParticipantNotFoundError");
        assertThat(teamNames()).containsExactly("Away");
        assertThat(gameRevision(adminCaller.tester(), gameId)).isEqualTo(before + 1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"name: \"Renamed\"", "userIds: []"})
    void editingSeveralTeamsBeforeOneIsDeleted_editsAll(String edit) throws Exception {
        long before = gameRevision(adminCaller.tester(), gameId);

        List<String> outcomes;
        try (GameRowLockGate gate = GameRowLockGate.holding(
                transactionManager,
                jdbc,
                "team",
                () -> jdbc.queryForObject(
                        "SELECT id FROM team_instance WHERE id = ? FOR UPDATE", Long.class, homeId))) {
            outcomes = gate.runInQueueOrder(
                    () -> editBothTeams(homeId, edit),
                    () -> outcome(() -> gameParticipantService.deleteTeamInstance(homeId, admin)));
        }

        assertThat(outcomes).containsExactly("UpdateGameParticipantsResponse", DONE);
        assertThat(teamNames()).containsExactly("Kept");
        assertThat(gameRevision(adminCaller.tester(), gameId)).isEqualTo(before + 2);
    }

    @ParameterizedTest
    @ValueSource(strings = {"name: \"Renamed\"", "userIds: []", "userIds: [1]"})
    void editingSeveralTeamsWithOneMissing_editsNone(String edit) {
        long before = gameRevision(adminCaller.tester(), gameId);

        assertThat(editBothTeams(999_999L, edit)).isEqualTo("ParticipantNotFoundError");

        assertThat(teamNames()).containsExactlyInAnyOrder("Home", "Away");
        assertThat(gameRevision(adminCaller.tester(), gameId)).isEqualTo(before);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "updateGameParticipant(input: { teamInstance: { id: %d, userIds: [%d] } })",
                "updateGameParticipants(input: { teamInstances: { teamInstances: [{ id: %d, userIds: [%d] }] } })",
                "addUserToTeamInstance(input: { teamInstanceId: %d, userId: %d })",
                "addUsersToTeamInstance(input: { teamInstanceId: %d, userIds: [%d] })"
            })
    void changingARosterWhileAMemberWhoBlockedTheCallerIsRemoved_doesNotAddThemAgain(String change) throws Exception {
        assertThat(typename(streamer, "blockUser(input: { userId: %d })".formatted(admin.id())))
                .isEqualTo("BlockUserResponse");

        String answer = waiterBehind(
                transactionManager,
                jdbc,
                "team",
                () -> {
                    jdbc.queryForObject("SELECT id FROM team_instance WHERE id = ? FOR UPDATE", Long.class, homeId);
                    jdbc.update("DELETE FROM team_instance_members WHERE team_instance_id = ?", homeId);
                },
                "team_instance",
                () -> typename(adminCaller, change.formatted(homeId, streamer.id())));

        assertThat(answer).isEqualTo("PlayerNotAddableError");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM team_instance_members", Integer.class))
                .isZero();
    }

    private String editBothTeams(Long firstId, String edit) {
        return typename(
                adminCaller,
                "updateGameParticipants(input: { teamInstances: { teamInstances: [{ id: %d, %s }, { id: %d, name: \"Kept\" }] } })"
                        .formatted(firstId, edit, awayId));
    }

    private List<String> teamNames() {
        return jdbc.queryForList("SELECT name FROM team_instance", String.class);
    }

    @RepeatedTest(ROUNDS)
    void removingAStreamerWhileTheirStreamIsDeleted_removesThem() throws Exception {
        String answer = waiterBehind(
                transactionManager,
                jdbc,
                "game media",
                () -> jdbc.update("DELETE FROM game_media WHERE id = ?", mediaId),
                "game_media",
                () -> outcome(() -> gameParticipantService.removeUserFromTeamInstance(homeId, streamer.id(), admin)));

        assertThat(answer).isEqualTo(DONE);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM team_instance_members", Integer.class))
                .isZero();
    }

    private void assertNoDeadlock(Runnable delete) throws Exception {
        List<String> outcomes = behindTheMediaRow(
                delete,
                () -> outcome(() -> gameParticipantService.removeUserFromTeamInstance(homeId, streamer.id(), admin)));

        assertThat(outcomes).containsExactly(DONE, "ResourceNotFoundException");
        assertThat(jdbc.queryForObject("SELECT media_type FROM game_media WHERE id = ?", String.class, mediaId))
                .isEqualTo("VIDEO");
    }

    private List<String> behindTheMediaRow(Runnable delete, Callable<String> second) throws Exception {
        try (GameRowLockGate gate = GameRowLockGate.holding(
                transactionManager,
                jdbc,
                "game media",
                () -> jdbc.queryForObject("SELECT id FROM game_media WHERE id = ? FOR UPDATE", Long.class, mediaId))) {
            return gate.runInQueueOrder(() -> outcome(delete), second);
        }
    }
}
