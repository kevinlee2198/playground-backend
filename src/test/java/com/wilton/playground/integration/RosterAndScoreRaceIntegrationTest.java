package com.wilton.playground.integration;

import static com.wilton.playground.integration.ArchiveRaceSupport.WAITER_SECONDS;
import static com.wilton.playground.integration.ArchiveRaceSupport.typename;
import static com.wilton.playground.integration.ArchiveRaceSupport.withoutWaiting;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import com.wilton.playground.core.repository.GameLockSql;
import com.wilton.playground.integration.AbstractGameRecordingIntegrationTest.Sides;
import com.wilton.playground.integration.ArchiveRaceSupport.Caller;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

class RosterAndScoreRaceIntegrationTest extends AbstractIntegrationTest {

    private static final String REFUSED = "RefusedError";
    private static final String SCORE_SAVED = "SaveGameScoreResponse";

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
    @EnumSource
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

            assertThat(withoutWaiting(pool.submit(() -> answer(stranger, write.on(game.id(), target))), "the write"))
                    .isEqualTo(REFUSED);
        }
        assertThat(gameRevision(admin.tester(), game.id().toString())).isEqualTo(before);
    }

    @ParameterizedTest
    @EnumSource
    void aCallerWhoStopsBeingAnEditorWhileWaiting_isRefused(ManagerWrite write) throws Exception {
        GroupGame game = groupGame(Sport.BASKETBALL);
        Long target = teamWith(playerWhere(write, Parent.GROUP), game);
        String removeEditor = makeTheMemberAnEditor(game);
        long before = gameRevision(admin.tester(), game.id().toString());

        List<String> answers = inOrder(
                game.id(), () -> answer(admin, removeEditor), () -> answer(member, write.on(game.id(), target)));

        assertThat(answers).containsExactly("RemoveGameEditorResponse", REFUSED);
        assertThat(gameRevision(admin.tester(), game.id().toString())).isEqualTo(before + 1);
        assertThat(rosters.guestNames()).isEmpty();
    }

    @Test
    void aPlayerWhoStopsBeingAnEditorWhileTheirGuestWaits_bringsTheGuestAsTheirOwn() throws Exception {
        GroupGame game = groupGame(Sport.BASKETBALL);
        Long target = teamWithTheMember(game);
        String removeEditor = makeTheMemberAnEditor(game);

        List<String> answers = inOrder(
                game.id(),
                () -> answer(admin, removeEditor),
                () -> answer(member, ManagerWrite.GUEST.on(game.id(), target)));

        assertThat(answers).containsExactly("RemoveGameEditorResponse", RosterMutations.ATHLETE_ADDED);
        assertThat(rosters.guestNamesOnTeam(target)).containsExactly("Guest");
        assertThat(answer(member, RosterMutations.sayCannot(game.id()))).isEqualTo(RosterMutations.ANSWERED);
        assertThat(rosters.guestIdsIn(game.id())).isEmpty();
    }

    @Test
    void aPlayerWhoStopsBeingAnEditorWhileTheirThirdGuestWaits_isRefused() throws Exception {
        GroupGame game = groupGame(Sport.BASKETBALL);
        Long target = teamWithTheMember(game);
        for (String name : List.of("Dave", "Eve")) {
            assertThat(answer(member, RosterMutations.addGuestToTeam(game.id(), target, name)))
                    .isEqualTo(RosterMutations.ATHLETE_ADDED);
        }
        String removeEditor = makeTheMemberAnEditor(game);

        List<String> answers = inOrder(
                game.id(),
                () -> answer(admin, removeEditor),
                () -> answer(member, ManagerWrite.GUEST.on(game.id(), target)));

        assertThat(answers).containsExactly("RemoveGameEditorResponse", REFUSED);
        assertThat(rosters.guestNames()).containsExactly("Dave", "Eve");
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
        Caller player = playerWhere(write, role.parent);
        Team team = teamWith(player, role.parent);
        Long ownerId = role == AdminRole.ORGANIZATION
                ? jdbc.queryForObject("SELECT organization_id FROM league WHERE id = ?", Long.class, team.parentId())
                : team.parentId();
        String revokeCall;
        if (role == AdminRole.ORGANIZATION) {
            MemberTestFixtures.join(admin.tester(), "organizationId", ownerId.toString(), member.tester(), member.id());
            revokeCall = MemberTestFixtures.remove(
                    MemberTestFixtures.memberId(admin.tester(), role.community, ownerId.toString(), member.id()));
        } else {
            String memberId =
                    MemberTestFixtures.memberId(admin.tester(), role.community, ownerId.toString(), member.id());
            MemberTestFixtures.does(admin.tester(), MemberTestFixtures.changeRole(memberId, "ADMIN"));
            revokeCall = MemberTestFixtures.changeRole(memberId, "MEMBER");
        }
        long before = gameRevision(admin.tester(), team.gameId().toString());

        Callable<String> revoke = () -> answer(admin, revokeCall);
        Callable<String> refused = () -> answer(member, write.on(team.gameId(), team.id()));

        List<String> answers;
        if (role == AdminRole.ORGANIZATION) {
            try (GameRowLockGate gate = holdingTheGame(team.gameId())) {
                answers = gate.runSecondWhileFirstWaits(refused, revoke).reversed();
            }
        } else {
            try (GameRowLockGate gate = GameRowLockGate.holdingCommunity(transactionManager, jdbc, ownerId)) {
                answers = gate.runInQueueOrder(revoke, refused);
            }
        }

        assertThat(answers).containsExactly(role.revoked, REFUSED);
        assertThat(gameRevision(admin.tester(), team.gameId().toString())).isEqualTo(before);
        assertThat(roster(team.id())).containsExactly(player.id());
        assertThat(rosters.guestNames()).isEmpty();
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
                () -> answer(admin, RosterMutations.addToTeam(team.gameId(), team.id(), member.id())));

        assertThat(answers).containsExactly(RosterMutations.ATHLETES_REMOVED, REFUSED);
        assertThat(roster(team.id())).isEmpty();
    }

    @ParameterizedTest
    @EnumSource
    void addingToATeam_waitsForTheGame_beforeItLocksTheTeam(Parent parent) throws Exception {
        Team team = teamWithTheMember(parent);

        try (ExecutorService pool = Executors.newSingleThreadExecutor();
                GameRowLockGate gate = holdingTheGame(team.gameId())) {
            gate.hold();
            Future<String> add =
                    pool.submit(() -> answer(admin, RosterMutations.addToTeam(team.gameId(), team.id(), admin.id())));
            gate.awaitWaiterOn(GameLockSql.SINGLE_GAME);
            assertThatCode(() -> rosters.lockTeamOrFail(team.id()))
                    .as("team not locked by the waiting add")
                    .doesNotThrowAnyException();
            assertThat(roster(team.id())).containsExactly(member.id());
            gate.release();

            assertThat(add.get(WAITER_SECONDS, TimeUnit.SECONDS)).isEqualTo(RosterMutations.ATHLETE_ADDED);
        }
        assertThat(roster(team.id())).containsExactlyInAnyOrder(member.id(), admin.id());
    }

    private String makeTheMemberAnEditor(GroupGame game) {
        String editor = "GameEditor(input: { gameId: %d, userId: %d })".formatted(game.id(), member.id());
        assertThat(typename(admin, "add" + editor)).isEqualTo("AddGameEditorResponse");
        return "remove" + editor;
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
            case PLAYER_DELETED -> answer(admin, rosters.takeOff(playerId(game, member), member.id()));
        };
    }

    private String takenOffTheTeam(Caller caller, Long teamId) {
        return answer(caller, rosters.takeOff(teamId, member.id()));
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
        assertThat(rosters.accountOrNullOnEachSinglesSide(game.id())).doesNotContain(member.id());
    }

    private List<Integer> storedScores(Sport sport) {
        return jdbc.queryForList(sport.storedScores, Integer.class);
    }

    private List<Long> roster(Long teamId) {
        return rosters.membersOfTeam(teamId);
    }

    private Long playerId(GroupGame game, Caller caller) {
        return rosters.sideOrNull(caller.id(), game.id());
    }

    private Caller caller(String sub) {
        HttpGraphQlTester tester = authenticatedTester(sub);
        return new Caller(tester, getCurrentUserId(tester), sub);
    }

    private GroupGame groupGame(Sport sport) {
        GroupTestFixtures groups = new GroupTestFixtures(admin.tester());
        String groupId = groups.createGroup("Race Group");
        groups.addMember(groupId, member.tester(), member.id());
        Long seriesId = Long.valueOf(groups.createSeries(groupId, "Weekly", sport.defaults));
        LocalDate date =
                jdbc.queryForObject("SELECT dtstart::date FROM game_series WHERE id = ?", LocalDate.class, seriesId);
        Long gameId = admin.tester()
                .document("""
                        mutation { createGameFromSeriesOccurrence(input: { seriesId: %d, occurrenceDate: "%s" }) {
                          ... on CreateGameFromSeriesOccurrenceResponse { game { id } }
                        } }
                        """.formatted(seriesId, date))
                .execute()
                .path("createGameFromSeriesOccurrence.game.id")
                .entity(Long.class)
                .get();
        if (sport == Sport.BASKETBALL) {
            MemberTestFixtures.does(admin.tester(), RosterMutations.sayIn(gameId));
        } else {
            rosters.letTheStartPass(gameId.toString());
            for (Caller caller : List.of(admin, member)) {
                assertThat(answer(admin, RosterMutations.addToSingles(gameId, caller.id())))
                        .isEqualTo(RosterMutations.ATHLETE_ADDED);
            }
        }
        return new GroupGame(gameId, groupId);
    }

    private Caller playerWhere(ManagerWrite write, Parent parent) {
        boolean playersMayDoIt = write == ManagerWrite.GUEST && parent == Parent.GROUP;
        return playersMayDoIt ? admin : member;
    }

    private Team teamWithTheMember(Parent parent) {
        return teamWith(member, parent);
    }

    private Team teamWith(Caller player, Parent parent) {
        return switch (parent) {
            case LEAGUE -> leagueTeamWith(player);
            case GROUP -> {
                GroupGame game = groupGame(Sport.BASKETBALL);
                yield new Team(game.id(), teamWith(player, game), Long.valueOf(game.groupId()));
            }
        };
    }

    private Long teamWithTheMember(GroupGame game) {
        return teamWith(member, game);
    }

    private Long teamWith(Caller player, GroupGame game) {
        return Long.valueOf(
                RosterMutations.sideFrom(admin.tester(), RosterMutations.addSide(game.id(), "Home", player.id())));
    }

    private Team leagueTeamWith(Caller player) {
        LeagueTestFixtures leagues = new LeagueTestFixtures(admin.tester());
        String leagueId = leagues.createLeague(leagues.createOrganization("Race Org"), "Race League", "PUBLIC");
        String seasonId = leagues.createSeason(leagueId);
        String homeTeamId = leagues.createTeam(seasonId, "Home");
        leagues.addMember(leagueId, member.tester(), member.id());
        leagues.addPlayerToTeam(homeTeamId, leagues.memberId(leagueId, player.id()));
        String gameId = leagues.scheduleGame(seasonId, homeTeamId, leagues.createTeam(seasonId, "Away"), "PUBLIC");
        return new Team(Long.valueOf(gameId), Long.valueOf(leagues.sideId(gameId, "Home")), Long.valueOf(leagueId));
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
        GUEST,
        TEAM_REMOVAL;

        private String on(Long gameId, Long teamId) {
            return switch (this) {
                case GUEST -> RosterMutations.addGuestToTeam(gameId, teamId, "Guest");
                case TEAM_REMOVAL -> RosterMutations.removeSide(teamId);
            };
        }
    }

    private enum AdminRole {
        GROUP(Parent.GROUP, MemberTestFixtures.GROUP, "ChangeMemberRoleResponse"),
        LEAGUE(Parent.LEAGUE, MemberTestFixtures.LEAGUE, "ChangeMemberRoleResponse"),
        ORGANIZATION(Parent.LEAGUE, MemberTestFixtures.ORGANIZATION, "RemoveMemberResponse");

        private final Parent parent;
        private final String community;
        private final String revoked;

        AdminRole(Parent parent, String community, String revoked) {
            this.parent = parent;
            this.community = community;
            this.revoked = revoked;
        }
    }

    private enum Going {
        GAME_DELETED("DeleteGameResponse"),
        PLAYER_DELETED(RosterMutations.ATHLETES_REMOVED);

        private final String done;

        Going(String done) {
            this.done = done;
        }
    }

    private record GroupGame(Long id, String groupId) {}

    private record Team(Long gameId, Long id, Long parentId) {}
}
