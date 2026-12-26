package com.wilton.playground.integration;

import static com.wilton.playground.integration.ArchiveRaceSupport.WAITER_SECONDS;
import static com.wilton.playground.integration.ArchiveRaceSupport.typename;
import static com.wilton.playground.integration.ArchiveRaceSupport.withoutWaiting;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

import com.wilton.playground.core.repository.GameLockSql;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.integration.AbstractGameRecordingIntegrationTest.Sides;
import com.wilton.playground.integration.ArchiveRaceSupport.Caller;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;

class RosterAndScoreRaceIntegrationTest extends AbstractIntegrationTest {

    private static final String REFUSED = "RefusedError";
    private static final String SCORE_SAVED = "SaveGameScoreResponse";

    @MockitoSpyBean
    private GameParticipantService gameParticipantService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbc;

    private Caller admin;
    private Caller member;

    @BeforeEach
    void setUp() {
        admin = caller("roster-score-admin");
        member = caller("roster-score-member");
    }

    @ParameterizedTest
    @EnumSource(names = {"TENNIS", "PICKLEBALL"})
    void twoScoresOfOnePlayer_leaveOnlyTheSecond(Sport sport) throws Exception {
        GroupGame game = groupGame(sport);
        String first = scoreCall(sport, game, 6, 4);
        String second = scoreCall(sport, game, 3, 7);

        List<String> answers = inOrder(game.id(), () -> answer(admin, first), () -> answer(admin, second));

        assertThat(answers).containsExactly(SCORE_SAVED, SCORE_SAVED);
        assertThat(storedScores(sport)).containsExactlyInAnyOrder(3, 7);
    }

    @ParameterizedTest
    @EnumSource(names = "REMOVED_FROM_GROUP", mode = EnumSource.Mode.EXCLUDE)
    void scoringAPlayerWhoIsGoing_isRefused_andSavesNothing(Going going) throws Exception {
        GroupGame game = groupGame(Sport.TENNIS);
        String score = scoreCall(Sport.TENNIS, game, 6, 4);

        List<String> answers = inOrder(game.id(), () -> gone(going, game), () -> answer(admin, score));

        assertThat(answers).containsExactly(going.done, REFUSED);
        assertThat(storedScores(Sport.TENNIS)).isEmpty();
        assertMemberIsGone(game);
    }

    @ParameterizedTest
    @EnumSource
    void aPlayerWhoGoesWhileTheirScoreIsSaved_goes(Going going) throws Exception {
        GroupGame game = groupGame(Sport.TENNIS);
        String score = scoreCall(Sport.TENNIS, game, 6, 4);

        List<String> answers = inOrder(game.id(), () -> answer(admin, score), () -> gone(going, game));

        assertThat(answers).containsExactly(SCORE_SAVED, going.done);
        assertThat(storedScores(Sport.TENNIS)).doesNotContain(4);
        assertMemberIsGone(game);
    }

    @ParameterizedTest
    @EnumSource
    void aCallerWithoutRights_isRefused_withoutWaitingForTheGame(ManagerWrite write) throws Exception {
        GroupGame game = groupGame(Sport.BASKETBALL);
        Long target = teamWithTheMember(game);
        long before = gameRevision(admin.tester(), game.id().toString());
        Caller stranger = caller("roster-score-stranger");

        try (ExecutorService pool = Executors.newSingleThreadExecutor();
                GameRowLockGate gate = holdingTheGame(game.id())) {
            gate.hold();

            assertThat(withoutWaiting(pool.submit(() -> answer(stranger, write.call.formatted(target))), "the write"))
                    .isEqualTo(REFUSED);
        }
        assertThat(gameRevision(admin.tester(), game.id().toString())).isEqualTo(before);
    }

    @ParameterizedTest
    @EnumSource
    void aCallerWhoStopsBeingAnEditorWhileWaiting_isRefused(ManagerWrite write) throws Exception {
        GroupGame game = groupGame(Sport.BASKETBALL);
        Long target = teamWithTheMember(game);
        String editor = "GameEditor(input: { gameId: %d, userId: %d })".formatted(game.id(), member.id());
        assertThat(typename(admin, "add" + editor)).isEqualTo("AddGameEditorResponse");
        long before = gameRevision(admin.tester(), game.id().toString());

        List<String> answers = inOrder(
                game.id(), () -> answer(admin, "remove" + editor), () -> answer(member, write.call.formatted(target)));

        assertThat(answers).containsExactly("RemoveGameEditorResponse", REFUSED);
        assertThat(gameRevision(admin.tester(), game.id().toString())).isEqualTo(before + 1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM guest_participant", Integer.class))
                .isZero();
    }

    @ParameterizedTest
    @CsvSource({
        "GUEST,GROUP",
        "TEAM_REMOVAL,GROUP",
        "GUEST,LEAGUE",
        "TEAM_REMOVAL,LEAGUE",
        "GUEST,ORGANIZATION",
        "TEAM_REMOVAL,ORGANIZATION"
    })
    void aCallerWhoStopsBeingAnAdminWhileWaiting_isRefused(ManagerWrite write, AdminRole role) throws Exception {
        Team team = teamWithTheMember(role.parent);
        Long ownerId = role == AdminRole.ORGANIZATION
                ? jdbc.queryForObject("SELECT organization_id FROM league WHERE id = ?", Long.class, team.parentId())
                : team.parentId();
        assertThat(answer(admin, role.grant.formatted(ownerId, member.id()))).isEqualTo(role.granted);
        long before = gameRevision(admin.tester(), team.gameId().toString());

        try (ExecutorService pool = Executors.newSingleThreadExecutor();
                GameRowLockGate gate = holdingTheGame(team.gameId())) {
            gate.hold();
            Future<String> refused = pool.submit(() -> answer(member, write.call.formatted(team.id())));
            gate.awaitWaiters(1);
            assertThat(answer(admin, role.revoke.formatted(ownerId, member.id())))
                    .isEqualTo(role.revoked);
            gate.release();

            assertThat(refused.get(WAITER_SECONDS, TimeUnit.SECONDS)).isEqualTo(REFUSED);
        }
        assertThat(gameRevision(admin.tester(), team.gameId().toString())).isEqualTo(before);
        assertThat(roster(team.id())).containsExactly(member.id());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM guest_participant", Integer.class))
                .isZero();
    }

    @ParameterizedTest
    @CsvSource({
        "game_status = 'CANCELLED',LEFT_GROUP",
        "game_status = 'CANCELLED',REMOVED_FROM_GROUP",
        "start_date = now() - interval '1 minute',LEFT_GROUP",
        "start_date = now() - interval '1 minute',REMOVED_FROM_GROUP"
    })
    void aDepartedMember_isNoPlayer_whenTheirGameIsDeletedAndMadeAgain(String closed, Going going) {
        GroupGame game = groupGame(Sport.TENNIS);
        jdbc.update("UPDATE game SET " + closed + " WHERE id = ?", game.id());
        assertThat(gone(going, game)).isEqualTo(going.done);
        assertThat(memberAnswers()).containsExactly("YES");
        assertThat(gone(Going.GAME_DELETED, game)).isEqualTo(Going.GAME_DELETED.done);

        GroupGame again = gameOn(game.occurrence(), game.groupId());

        assertMemberIsGone(again);
        assertThat(playerId(again, admin)).isNotNull();
        assertThat(memberAnswers()).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(names = {"LEFT_GROUP", "REMOVED_FROM_GROUP"})
    void goingFromAGroup_takesTheMemberOffTheFutureGamesOfEndedSeries(Going going) {
        GroupGame game = groupGame(Sport.TENNIS);
        Long seriesId = jdbc.queryForObject("SELECT source_series_id FROM game WHERE id = ?", Long.class, game.id());
        assertThat(answer(admin, "endGameSeries(seriesId: %d)".formatted(seriesId)))
                .isEqualTo("EndGameSeriesResponse");

        assertThat(gone(going, game)).isEqualTo(going.done);

        assertMemberIsGone(game);
        assertThat(memberAnswers()).containsExactly("NO");
    }

    @ParameterizedTest
    @CsvSource({"LEFT_GROUP,true", "LEFT_GROUP,false", "REMOVED_FROM_GROUP,true", "REMOVED_FROM_GROUP,false"})
    void goingFromAGroupWhileAGameIsMadeFromItsSeries_leavesNoPlayer(Going going, boolean goesFirst) throws Exception {
        GroupGame deleted = groupGame(Sport.TENNIS);
        Long seriesId = jdbc.queryForObject("SELECT source_series_id FROM game WHERE id = ?", Long.class, deleted.id());
        assertThat(gone(Going.GAME_DELETED, deleted)).isEqualTo(Going.GAME_DELETED.done);
        Callable<String> goes = () -> gone(going, deleted);
        Callable<String> made =
                () -> answer(admin, "createGameFromSeriesOccurrence(input: { %s })".formatted(deleted.occurrence()));

        List<String> answers;
        try (GameRowLockGate gate = GameRowLockGate.holding(
                transactionManager,
                jdbc,
                "series",
                () -> jdbc.queryForObject(
                        "SELECT id FROM game_series WHERE id = ? FOR UPDATE", Long.class, seriesId))) {
            answers = gate.runInQueueOrder(goesFirst ? goes : made, goesFirst ? made : goes);
        }

        assertThat(answers).containsExactlyInAnyOrder(going.done, "CreateGameFromSeriesOccurrenceResponse");
        assertThat(jdbc.queryForList("SELECT user_id FROM individual_participant", Long.class))
                .containsExactly(admin.id());
        assertThat(memberAnswers()).isEqualTo(goesFirst ? List.of() : List.of("NO"));
    }

    @ParameterizedTest
    @CsvSource({
        "TENNIS,LEFT_GROUP",
        "TENNIS,REMOVED_FROM_GROUP",
        "BASKETBALL,LEFT_GROUP",
        "BASKETBALL,REMOVED_FROM_GROUP"
    })
    void goingFromAGroupWhileItsGameIsDeleted_takesTheAnswerAway(Sport sport, Going going) throws Exception {
        GroupGame game = groupGame(sport);
        if (sport == Sport.BASKETBALL) {
            teamWithTheMember(game);
        }

        List<String> answers = inOrder(game.id(), () -> gone(Going.GAME_DELETED, game), () -> gone(going, game));

        assertThat(answers).containsExactly(Going.GAME_DELETED.done, going.done);
        assertThat(memberAnswers()).isEmpty();
        assertMemberIsGone(gameOn(game.occurrence(), game.groupId()));
    }

    @Test
    void leavingAGroup_doesNotWaitForAGameThatHasStarted_andKeepsItsAnswer() throws Exception {
        GroupGame game = groupGame(Sport.TENNIS);
        jdbc.update("UPDATE game SET start_date = now() - interval '1 minute' WHERE id = ?", game.id());

        try (GameRowLockGate gate = holdingTheGame(game.id())) {
            gate.hold();
            assertThat(gone(Going.LEFT_GROUP, game)).isEqualTo(Going.LEFT_GROUP.done);
        }

        assertThat(memberAnswers()).containsExactly("YES");
    }

    @ParameterizedTest
    @EnumSource(names = {"WITHDRAWN", "LEFT_GROUP", "REMOVED_FROM_GROUP"})
    void goingWhileTheTeamIsDeleted_isDone(Going going) throws Exception {
        GroupGame game = groupGame(Sport.BASKETBALL);
        Long teamId = teamWithTheMember(game);

        List<String> answers = inOrder(
                game.id(),
                () -> answer(admin, "removeGameParticipant(input: { teamInstance: { id: %d } })".formatted(teamId)),
                () -> gone(going, game));

        assertThat(answers).containsExactly("RemoveGameParticipantResponse", going.done);
        assertThat(memberAnswers()).containsExactly("NO");
    }

    @Test
    void withdrawing_isDone_evenWhenARemovalStartsAfterTheRosterWasRead() throws Exception {
        GroupGame game = groupGame(Sport.BASKETBALL);
        Long teamId = teamWithTheMember(game);

        try (ExecutorService pool = Executors.newSingleThreadExecutor()) {
            AtomicReference<Future<String>> removal = new AtomicReference<>();
            doAnswer(rosterRead -> {
                        Object rosters = rosterRead.callRealMethod();
                        if (removal.get() == null) {
                            removal.set(pool.submit(() -> takenOffTheTeam(admin, teamId)));
                            await().until(() -> removal.get().isDone() || sessionsWaitingForALock() > 0);
                        }
                        return rosters;
                    })
                    .when(gameParticipantService)
                    .getRosterInTeamInstances(any(), any());

            assertThat(gone(Going.WITHDRAWN, game)).isEqualTo(Going.WITHDRAWN.done);
            assertThat(removal.get().get(10, TimeUnit.SECONDS)).isEqualTo("RemoveUserFromTeamInstanceResponse");
        }
        assertThat(memberAnswers()).containsExactly("NO");
        assertThat(roster(teamId)).isEmpty();
    }

    private int sessionsWaitingForALock() {
        return jdbc.queryForObject(
                "SELECT count(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock'", Integer.class);
    }

    @ParameterizedTest
    @EnumSource
    void addingAMemberWhoBlockedTheCallerAndIsLeavingTheTeam_isRefused(Parent parent) throws Exception {
        Team team = teamWithTheMember(parent);
        assertThat(typename(member, "blockUser(input: { userId: %d })".formatted(admin.id())))
                .isEqualTo("BlockUserResponse");

        List<String> answers = inOrder(
                team.gameId(),
                () -> takenOffTheTeam(member, team.id()),
                () -> answer(
                        admin,
                        "addUserToTeamInstance(input: { teamInstanceId: %d, userId: %d })"
                                .formatted(team.id(), member.id())));

        assertThat(answers).containsExactly("RemoveUserFromTeamInstanceResponse", REFUSED);
        assertThat(roster(team.id())).isEmpty();
    }

    @ParameterizedTest
    @EnumSource
    void addingToATeam_waitsForTheGame_beforeItLocksTheTeam(Parent parent) throws Exception {
        Team team = teamWithTheMember(parent);

        try (ExecutorService pool = Executors.newSingleThreadExecutor();
                GameRowLockGate gate = holdingTheGame(team.gameId())) {
            gate.hold();
            Future<String> add = pool.submit(() -> answer(
                    admin,
                    "addUserToTeamInstance(input: { teamInstanceId: %d, userId: %d })"
                            .formatted(team.id(), admin.id())));
            gate.awaitWaiterOn(GameLockSql.SINGLE_GAME);
            assertThat(jdbc.queryForList(
                            "SELECT id FROM team_instance WHERE id = ? FOR UPDATE SKIP LOCKED", Long.class, team.id()))
                    .as("team not locked by the waiting add")
                    .containsExactly(team.id());
            assertThat(roster(team.id())).containsExactly(member.id());
            gate.release();

            assertThat(add.get(WAITER_SECONDS, TimeUnit.SECONDS)).endsWith("TeamInstanceResponse");
        }
        assertThat(roster(team.id())).containsExactlyInAnyOrder(member.id(), admin.id());
    }

    private GameRowLockGate holdingTheGame(Long gameId) {
        return GameRowLockGate.holding(
                transactionManager,
                jdbc,
                "game",
                () -> jdbc.queryForObject("SELECT id FROM game WHERE id = ? FOR UPDATE", Long.class, gameId));
    }

    private List<String> inOrder(Long gameId, Callable<String> first, Callable<String> second) throws Exception {
        try (GameRowLockGate gate = GameRowLockGate.holding(
                transactionManager,
                jdbc,
                "game revision",
                () -> jdbc.queryForObject(
                        "SELECT game_id FROM game_revision WHERE game_id = ? FOR UPDATE", Long.class, gameId))) {
            return gate.runInQueueOrder(first, second);
        }
    }

    private String gone(Going going, GroupGame game) {
        return switch (going) {
            case GAME_DELETED -> answer(admin, "deleteGame(input: { id: %d })".formatted(game.id()));
            case PLAYER_DELETED ->
                answer(
                        admin,
                        "removeGameParticipant(input: { individual: { id: %d } })".formatted(playerId(game, member)));
            case WITHDRAWN -> answer(member, "withdrawFromOccurrence(input: { %s })".formatted(game.occurrence()));
            case LEFT_GROUP -> answer(member, "leaveGroup(groupId: %s)".formatted(game.groupId()));
            case REMOVED_FROM_GROUP ->
                answer(
                        admin,
                        "removeGroupMember(input: { groupId: %s, userId: %d })".formatted(game.groupId(), member.id()));
        };
    }

    private String takenOffTheTeam(Caller caller, Long teamId) {
        return answer(
                caller,
                "removeUserFromTeamInstance(input: { teamInstanceId: %d, userId: %d })".formatted(teamId, member.id()));
    }

    private String scoreCall(Sport sport, GroupGame game, int admins, int members) {
        Sides sides = new Sides(game.id().toString(), playerId(game, admin), playerId(game, member));
        return AbstractGameRecordingIntegrationTest.saveGameScore(
                sides, sport.score.formatted(admins), sport.score.formatted(members));
    }

    private static String answer(Caller caller, String call) {
        var response = caller.tester()
                .document("mutation { " + call + " { __typename } }")
                .execute()
                .returnResponse();
        return response.getErrors().isEmpty()
                ? response.field(call.substring(0, call.indexOf('(')) + ".__typename")
                        .getValue()
                : response.getErrors().getFirst().getErrorType().toString();
    }

    private void assertMemberIsGone(GroupGame game) {
        assertThat(jdbc.queryForList(
                        "SELECT user_id FROM individual_participant WHERE game_id = ?", Long.class, game.id()))
                .doesNotContain(member.id());
    }

    private List<Integer> storedScores(Sport sport) {
        return jdbc.queryForList(sport.storedScores, Integer.class);
    }

    private List<String> memberAnswers() {
        return jdbc.queryForList("SELECT status FROM occurrence_rsvp WHERE user_id = ?", String.class, member.id());
    }

    private List<Long> roster(Long teamId) {
        return jdbc.queryForList(
                "SELECT user_id FROM team_instance_members WHERE team_instance_id = ?", Long.class, teamId);
    }

    private Long playerId(GroupGame game, Caller caller) {
        return jdbc.queryForObject(
                "SELECT id FROM individual_participant WHERE game_id = ? AND user_id = ?",
                Long.class,
                game.id(),
                caller.id());
    }

    private Caller caller(String sub) {
        HttpGraphQlTester tester = authenticatedTester(sub);
        return new Caller(tester, getCurrentUserId(tester), sub);
    }

    private GroupGame groupGame(Sport sport) {
        GroupTestFixtures groups = new GroupTestFixtures(admin.tester());
        String groupId = groups.createGroup("Race Group");
        groups.addGroupMember(groupId, member.id());
        Long seriesId = Long.valueOf(groups.createSeries(groupId, "Weekly", sport.name(), sport.defaults));
        LocalDate date = jdbc.queryForObject("SELECT dtstart FROM game_series WHERE id = ?", Timestamp.class, seriesId)
                .toInstant()
                .atZone(ZoneId.of("America/New_York"))
                .toLocalDate();
        String occurrence = "seriesId: %d, occurrenceDate: \"%s\"".formatted(seriesId, date);
        for (Caller caller : List.of(admin, member)) {
            assertThat(typename(caller, "upsertOccurrenceRsvp(input: { %s, answer: YES })".formatted(occurrence)))
                    .isEqualTo("UpsertOccurrenceRsvpResponse");
        }
        return gameOn(occurrence, groupId);
    }

    private GroupGame gameOn(String occurrence, String groupId) {
        Long gameId = admin.tester()
                .document("""
                        mutation { createGameFromSeriesOccurrence(input: { %s }) {
                          ... on CreateGameFromSeriesOccurrenceResponse { game { id } }
                        } }
                        """.formatted(occurrence))
                .execute()
                .path("createGameFromSeriesOccurrence.game.id")
                .entity(Long.class)
                .get();
        return new GroupGame(gameId, groupId, occurrence);
    }

    private Team teamWithTheMember(Parent parent) {
        return switch (parent) {
            case LEAGUE -> leagueTeamWithTheMember();
            case GROUP -> {
                GroupGame game = groupGame(Sport.BASKETBALL);
                yield new Team(game.id(), teamWithTheMember(game), Long.valueOf(game.groupId()));
            }
        };
    }

    private Long teamWithTheMember(GroupGame game) {
        return admin.tester()
                .document("""
                        mutation { addGameParticipant(input: {
                          teamInstance: { requestId: "%s", gameId: %d, name: "Home", userIds: [%d] }
                        }) { ... on AddGameParticipantResponse { participant { ... on TeamInstance { id } } } } }
                        """.formatted(UUID.randomUUID(), game.id(), member.id()))
                .execute()
                .path("addGameParticipant.participant.id")
                .entity(Long.class)
                .get();
    }

    private Team leagueTeamWithTheMember() {
        LeagueTestFixtures leagues = new LeagueTestFixtures(admin.tester());
        String leagueId = leagues.createLeague(leagues.createOrganization("Race Org"), "Race League", "PUBLIC");
        String seasonId = leagues.createSeason(leagueId);
        String homeTeamId = leagues.createTeam(seasonId, "Home");
        leagues.addMember(leagueId, member.tester(), member.id());
        leagues.addPlayerToTeam(homeTeamId, leagues.leaguePlayerId(leagueId, member.id()));
        String gameId =
                leagues.scheduleGame(leagueId, seasonId, homeTeamId, leagues.createTeam(seasonId, "Away"), "PUBLIC");
        return new Team(
                Long.valueOf(gameId), Long.valueOf(leagues.teamInstanceId(gameId, "Home")), Long.valueOf(leagueId));
    }

    private enum Parent {
        LEAGUE,
        GROUP
    }

    private enum Sport {
        TENNIS(
                "tennis: { format: SINGLES, bestOf: 3 }",
                "{ tennisSets: [{ games: %d }] }",
                "SELECT games FROM tennis_score_set"),
        PICKLEBALL(
                "pickleball: { format: SINGLES }", "{ sets: [{ points: %d }] }", "SELECT points FROM sets_score_set"),
        BASKETBALL("basketball: { format: FIVE_ON_FIVE, periods: 4 }", null, null);

        private final String defaults;
        private final String score;
        private final String storedScores;

        Sport(String defaults, String score, String storedScores) {
            this.defaults = defaults;
            this.score = score;
            this.storedScores = storedScores;
        }
    }

    private enum ManagerWrite {
        GUEST("addGuestToTeamInstance(input: { teamInstanceId: %d, displayName: \"Guest\" })"),
        TEAM_REMOVAL("removeGameParticipant(input: { teamInstance: { id: %d } })");

        private final String call;

        ManagerWrite(String call) {
            this.call = call;
        }
    }

    private enum AdminRole {
        GROUP(
                Parent.GROUP,
                "promoteToGroupAdmin(input: { groupId: %d, userId: %d })",
                "PromoteToGroupAdminResponse",
                "demoteFromGroupAdmin(input: { groupId: %d, userId: %d })",
                "DemoteFromGroupAdminResponse"),
        LEAGUE(
                Parent.LEAGUE,
                "promoteToLeagueAdmin(input: { leagueId: %d, userId: %d })",
                "PromoteToLeagueAdminResponse",
                "demoteFromLeagueAdmin(input: { leagueId: %d, userId: %d })",
                "DemoteFromLeagueAdminResponse"),
        ORGANIZATION(
                Parent.LEAGUE,
                "addOrganizationAdmin(input: { organizationId: %d, recipient: { userId: %d } })",
                "AddOrganizationAdminResponse",
                "removeOrganizationAdmin(input: { organizationId: %d, userId: %d })",
                "RemoveOrganizationAdminResponse");

        private final Parent parent;
        private final String grant;
        private final String granted;
        private final String revoke;
        private final String revoked;

        AdminRole(Parent parent, String grant, String granted, String revoke, String revoked) {
            this.parent = parent;
            this.grant = grant;
            this.granted = granted;
            this.revoke = revoke;
            this.revoked = revoked;
        }
    }

    private enum Going {
        GAME_DELETED("DeleteGameResponse"),
        PLAYER_DELETED("RemoveGameParticipantResponse"),
        WITHDRAWN("WithdrawFromOccurrenceResponse"),
        LEFT_GROUP("LeaveGroupResponse"),
        REMOVED_FROM_GROUP("RemoveGroupMemberResponse");

        private final String done;

        Going(String done) {
            this.done = done;
        }
    }

    private record GroupGame(Long id, String groupId, String occurrence) {}

    private record Team(Long gameId, Long id, Long parentId) {}
}
