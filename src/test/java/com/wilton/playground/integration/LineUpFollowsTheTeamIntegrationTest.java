package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.core.service.GameCommands;
import com.wilton.playground.integration.StatementCounter.Statement;
import com.wilton.playground.user.repository.PersonRepository;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class LineUpFollowsTheTeamIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String SCORE = "{ points: 3 }";
    private static final String STARTED = "StartGameResponse";

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private GameCommands gameCommands;

    @Autowired
    private PersonRepository personRepository;

    private Account admin;
    private Account player;
    private LeagueTestFixtures leagues;
    private String leagueId;
    private String seasonId;
    private String homeTeamId;
    private String awayTeamId;

    enum Played {
        A_RESULT,
        A_DISPUTED_RESULT,
        A_SCORE,
        A_NUMBER
    }

    @BeforeEach
    void aLeagueWithTwoTeams() {
        admin = account("line-up-admin");
        leagues = new LeagueTestFixtures(admin.tester());
        leagueId = leagues.createLeague(leagues.createOrganization("Line-up Org"), "Line-up League", "PUBLIC");
        seasonId = leagues.createSeason(leagueId);
        homeTeamId = leagues.createTeam(seasonId, "Home");
        awayTeamId = leagues.createTeam(seasonId, "Away");
        player = member("line-up-player");
    }

    @Test
    void whoJoinsInWeekThree_playsInEveryGameAhead_andInNoneBefore() {
        Sides played = game();
        rosters.letTheStartPass(played.gameId());
        Sides next = game();
        Sides last = game();

        join(homeTeamId, player);

        assertThat(sideIn(next, player)).isEqualTo(next.first());
        assertThat(sideIn(last, player)).isEqualTo(last.first());
        assertThat(sideIn(played, player)).isNull();
    }

    @Test
    void whoLeaves_isInNoGameAhead_andStaysInTheOnesBefore() {
        Sides played = game();
        Sides next = game();
        String place = join(homeTeamId, player);
        rosters.letTheStartPass(played.gameId());

        leagues.removeTeamPlayer(place);

        assertThat(sideIn(next, player)).isNull();
        assertThat(sideIn(played, player)).isEqualTo(played.first());
    }

    @Test
    void whoPlaysForBothTeams_andLeavesHome_changesToAway_withTheirPlace() {
        Sides sides = game();
        String atHome = join(homeTeamId, player);
        join(awayTeamId, player);
        assertThat(sideIn(sides, player)).isEqualTo(sides.first());
        Long place = rosters.placeOf(sides.gameId(), player.id());

        leagues.removeTeamPlayer(atHome);

        assertThat(sideIn(sides, player)).isEqualTo(sides.second());
        assertThat(rosters.placeOf(sides.gameId(), player.id())).isEqualTo(place);
    }

    @Test
    void whoIsMovedToTheOtherTeam_changesSides_inTheGamesOfBoth() {
        String thirdTeamId = leagues.createTeam(seasonId, "Third");
        Sides between = game();
        Sides ofHome = sidesOf(leagues.scheduleGame(seasonId, homeTeamId, thirdTeamId, "PUBLIC"));
        Sides ofAway = sidesOf(leagues.scheduleGame(seasonId, thirdTeamId, awayTeamId, "PUBLIC"));
        String atHome = join(homeTeamId, player);

        assertThat(mutationTypename(
                        admin, "moveTeamPlayer(teamPlayerId: %s, teamId: %s)".formatted(atHome, awayTeamId)))
                .isEqualTo("MoveTeamPlayerResponse");

        assertThat(sideIn(between, player)).isEqualTo(between.second());
        assertThat(sideIn(ofHome, player)).isNull();
        assertThat(sideIn(ofAway, player)).isEqualTo(ofAway.second());
    }

    @Test
    void whatAnOrganizerChangedForOneGame_stays_whenSomebodyElseJoinsAndLeaves() {
        Sides sides = game();
        Account standIn = member("line-up-stand-in");
        assertThat(mutationTypename(admin, rosters.addToTeam(sides.first(), standIn.id())))
                .isEqualTo(RosterMutations.ATHLETE_ADDED);
        Account notThisTime = member("line-up-not-this-time");
        join(homeTeamId, notThisTime);
        assertThat(mutationTypename(admin, rosters.takeOff(sides.first(), notThisTime.id())))
                .isEqualTo(RosterMutations.ATHLETES_REMOVED);

        String place = join(homeTeamId, player);
        assertThat(answersOf(sides.gameId()).get(player.id())).isNull();
        leagues.removeTeamPlayer(place);

        assertThat(sideIn(sides, standIn)).isEqualTo(sides.first());
        assertThat(answersOf(sides.gameId())).containsOnlyKeys(standIn.id(), notThisTime.id());
        assertThat(answersOf(sides.gameId())).containsEntry(notThisTime.id(), "OUT");
    }

    @Test
    void whoLeavesTheLeague_isInNoneOfItsGames_alsoNotAsAStandIn() {
        Sides theirs = game();
        Sides asAStandIn =
                sidesOf(leagues.scheduleGame(seasonId, awayTeamId, leagues.createTeam(seasonId, "Third"), "PUBLIC"));
        join(homeTeamId, player);
        assertThat(mutationTypename(admin, rosters.addToTeam(asAStandIn.first(), player.id())))
                .isEqualTo(RosterMutations.ATHLETE_ADDED);

        leagues.removeMember(leagueId, player.id());

        assertThat(answersOf(theirs.gameId())).isEmpty();
        assertThat(answersOf(asAStandIn.gameId())).isEmpty();
    }

    @Test
    void aCancelledGame_changesWithTheTeam_andIsRightWhenItIsOnAgain() {
        Account leaving = member("line-up-leaving");
        String place = join(homeTeamId, leaving);
        Sides sides = game();
        assertThat(mutationTypename(admin, "cancelGame(input: { gameId: %s })".formatted(sides.gameId())))
                .isEqualTo("CancelGameResponse");

        leagues.removeTeamPlayer(place);
        join(homeTeamId, player);

        assertThat(mutationTypename(admin, "resumeGame(input: { gameId: %s })".formatted(sides.gameId())))
                .isEqualTo("ResumeGameResponse");
        assertThat(rosters.membersOfTeam(sides.first())).containsExactly(player.id());
    }

    @ParameterizedTest
    @EnumSource(Played.class)
    void aGameThatWasPlayedBeforeItsTime_keepsWhoLeaves_andGetsNobodyNew(Played played) {
        String place = join(homeTeamId, player);
        Sides sides = game();
        nowHas(played, sides);

        leagues.removeTeamPlayer(place);
        join(homeTeamId, member("line-up-too-late"));

        assertThat(rosters.membersOfTeam(sides.first())).containsExactly(player.id());
    }

    @Test
    void whoHadANumberThatWasClearedAgain_leavesTheGameWithTheTeam() {
        String place = join(homeTeamId, player);
        Sides sides = game();
        rosters.enterAssists(rosters.placeOf(sides.gameId(), player.id()), 1);
        jdbcTemplate.update("UPDATE basketball_stats SET assists = NULL");

        leagues.removeTeamPlayer(place);

        assertThat(sideIn(sides, player)).isNull();
    }

    @Test
    void aForfeitTakenBackBeforeTheStart_catchesUpWithTheTeam() {
        String place = join(homeTeamId, player);
        Sides sides = game();
        assertThat(mutationTypename(admin, LeagueTestFixtures.forfeit(sides.gameId(), sides.first())))
                .isEqualTo("ForfeitGameResponse");
        Account newcomer = member("line-up-newcomer");
        leagues.removeTeamPlayer(place);
        join(homeTeamId, newcomer);
        assertThat(rosters.membersOfTeam(sides.first())).containsExactly(player.id());

        assertThat(mutationTypename(admin, LeagueTestFixtures.reopen(sides.gameId())))
                .isEqualTo("ReopenGameResultResponse");

        assertThat(rosters.membersOfTeam(sides.first())).containsExactly(newcomer.id());
    }

    @Test
    void aForfeitTakenBackBeforeTheStart_leavesTheLineUpOfAGameWithNumbers() {
        String place = join(homeTeamId, player);
        Sides sides = game();
        rosters.enterAssists(rosters.placeOf(sides.gameId(), player.id()), 2);
        assertThat(mutationTypename(admin, LeagueTestFixtures.forfeit(sides.gameId(), sides.first())))
                .isEqualTo("ForfeitGameResponse");
        leagues.removeTeamPlayer(place);

        assertThat(mutationTypename(admin, LeagueTestFixtures.reopen(sides.gameId())))
                .isEqualTo("ReopenGameResultResponse");

        assertThat(rosters.membersOfTeam(sides.first())).containsExactly(player.id());
    }

    private void nowHas(Played played, Sides sides) {
        switch (played) {
            case A_SCORE -> {
                assertThat(start(sides)).isEqualTo(STARTED);
                assertThat(mutationTypename(admin, saveGameScore(sides, SCORE, SCORE)))
                        .isEqualTo("SaveGameScoreResponse");
            }
            case A_NUMBER -> rosters.enterAssists(rosters.placeOf(sides.gameId(), player.id()), 2);
            case A_RESULT -> report(sides);
            case A_DISPUTED_RESULT -> {
                Account opponent = member("line-up-opponent");
                join(awayTeamId, opponent);
                report(sides);
                assertThat(mutationTypename(opponent, LeagueTestFixtures.dispute(sides.gameId())))
                        .isEqualTo("DisputeGameResultResponse");
            }
        }
    }

    private void report(Sides sides) {
        assertThat(start(sides)).isEqualTo(STARTED);
        assertThat(mutationTypename(
                        player, LeagueTestFixtures.report(sides.gameId(), sides.first(), 3, sides.second(), 1)))
                .isEqualTo("ReportGameResultResponse");
    }

    private String start(Sides sides) {
        return mutationTypename(admin, "startGame(input: { id: %s })".formatted(sides.gameId()));
    }

    @Test
    void aTypedName_playsInTheGamesOfTheTeam_thoseAheadAndNewOnes() {
        Sides before = game();
        leagues.addPlayerToTeam(awayTeamId, leagues.addTypedName(leagueId, "Sam"));
        Sides after = game();

        Long sam = rosters.guestNamed("Sam");
        assertThat(rosters.guestIdsIn(Long.valueOf(before.gameId()))).containsExactly(sam);
        assertThat(rosters.guestIdsIn(Long.valueOf(after.gameId()))).containsExactly(sam);
        assertThat(rosters.placesOn(after.second())).hasSize(1);
    }

    @Test
    void whoComesByTheTeamsLink_playsInItsGames() {
        Sides sides = game();
        Account newcomer = account("line-up-newcomer");

        assertThat(mutationTypename(
                        newcomer, MemberTestFixtures.joinByLink(leagues.shareInviteLink("teamId", homeTeamId))))
                .isEqualTo("JoinByLinkResponse");

        assertThat(sideIn(sides, newcomer)).isEqualTo(sides.first());
    }

    @Test
    void aRenamedTeam_hasItsNewNameInAllItsGames_andTheirPagesHear() {
        Sides sides = game();
        try (GameEventFeed feed = GameEventFeed.listening(
                authenticatedWsTester("line-up-watcher"),
                sides.gameId(),
                "... on GameChangedEvent { game { sides { name } } }")) {
            assertThat(mutationTypename(
                            admin, "updateLeagueTeam(input: { teamId: %s, name: \"Scarlets\" })".formatted(homeTeamId)))
                    .isEqualTo("UpdateLeagueTeamResponse");

            assertThat(listOf(map(feed.next().get("game")).get("sides")))
                    .extracting(side -> side.get("name"))
                    .containsExactly("Scarlets", "Away");
        }
        assertThat(rosters.teamNamesOf(Long.valueOf(sides.gameId()))).containsExactly("Scarlets", "Away");
    }

    @Test
    void joining_changesEachGameOnce_andIsToldOnce() {
        List<Sides> games = List.of(game(), game(), game());
        String gameId = games.getFirst().gameId();
        try (GameEventFeed feed = GameEventFeed.listening(
                authenticatedWsTester("line-up-watcher"),
                gameId,
                "... on GameChangedEvent { game { description sides { athletes { id } } } }")) {
            join(homeTeamId, player);
            Map<String, Object> joined = map(feed.next().get("game"));
            assertThat(joined.get("description")).isNull();
            assertThat(listOf(listOf(joined.get("sides")).getFirst().get("athletes")))
                    .hasSize(1);

            assertThat(mutationTypename(
                            admin, "updateGame(input: { id: %s, description: \"Bring water\" })".formatted(gameId)))
                    .isEqualTo("UpdateGameResponse");
            assertThat(map(feed.next().get("game")).get("description")).isEqualTo("Bring water");
        }

        assertThat(toldWith("TEAM_PLAYER_JOINED")).containsExactly(player.id());
        assertThat(jdbcTemplate.queryForList(
                        "SELECT template FROM notification WHERE user_id = ? AND template LIKE 'GAME%'",
                        String.class, player.id()))
                .isEmpty();
    }

    @Test
    void aNameThatTurnsOutToBeAnAccount_passesItsPlacesOn_butNotInAGameThatWasPlayed() {
        leagues.addPlayerToTeam(homeTeamId, leagues.addTypedName(leagueId, "Cy"));
        Sides played = game();
        rosters.letTheStartPass(played.gameId());
        Sides coming = game();
        Sides both = game();
        rosters.putOnTeam(player.id(), both.second());
        Sides cancelled = game();
        assertThat(mutationTypename(admin, "cancelGame(input: { gameId: %s })".formatted(cancelled.gameId())))
                .isEqualTo("CancelGameResponse");
        rosters.letTheStartPass(cancelled.gameId());
        Long cy = rosters.guestNamed("Cy");

        new TransactionTemplate(transactionManager)
                .executeWithoutResult(_ -> gameCommands.sameAccount(
                        personRepository.findById(cy).orElseThrow(),
                        personRepository
                                .findByUserIdInAndSourceIsNull(List.of(player.id()))
                                .getFirst()));

        assertThat(rosters.guestIdsIn(Long.valueOf(played.gameId()))).containsExactly(cy);
        assertThat(rosters.membersOfTeam(played.first())).isEmpty();
        assertThat(rosters.membersOfTeam(coming.first())).containsExactly(player.id());
        assertThat(rosters.membersOfTeam(cancelled.first())).containsExactly(player.id());
        assertThat(rosters.placesOn(both.first())).isEmpty();
        assertThat(rosters.membersOfTeam(both.second())).containsExactly(player.id());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void aGameIsScheduledWhileSomebodyJoins_theyPlayInItOnce(boolean theyAreFirst) throws Exception {
        String memberId = leagues.memberId(leagueId, player.id());
        Callable<String> join = () -> leagues.addPlayerToTeam(homeTeamId, memberId);
        Callable<String> schedule = () -> game().gameId();

        String gameId;
        try (GameRowLockGate gate =
                GameRowLockGate.holdingCommunity(transactionManager, jdbcTemplate, Long.valueOf(leagueId))) {
            gameId = theyAreFirst
                    ? gate.runInQueueOrder(join, schedule).getLast()
                    : gate.runInQueueOrder(schedule, join).getFirst();
        }

        assertThat(rosters.membersOfTeam(sidesOf(gameId).first())).containsExactly(player.id());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void aGameIsPutOffWhileSomebodyJoins_theyPlayInItOnce(boolean theyAreFirst) throws Exception {
        String memberId = leagues.memberId(leagueId, player.id());
        Sides sides = game();
        rosters.letTheStartPass(sides.gameId());
        LocalDate inFiveDays = LocalDate.now().plusDays(5);
        Callable<String> join = () -> leagues.addPlayerToTeam(homeTeamId, memberId);
        Callable<String> putOff = () -> mutationTypename(
                admin, "updateGame(input: { id: %s, localStart: \"%sT18:00\" })".formatted(sides.gameId(), inFiveDays));

        try (GameRowLockGate gate =
                GameRowLockGate.holdingCommunity(transactionManager, jdbcTemplate, Long.valueOf(leagueId))) {
            List<String> answers =
                    theyAreFirst ? gate.runInQueueOrder(join, putOff) : gate.runInQueueOrder(putOff, join);
            assertThat(answers).contains("UpdateGameResponse");
        }

        assertThat(rosters.membersOfTeam(sides.first())).containsExactly(player.id());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void aGameIsStartedWhileSomebodyLeaves_theyStayOnlyIfTheStartWasFirst(boolean theStartIsFirst) throws Exception {
        String place = join(homeTeamId, player);
        Sides sides = game();
        Callable<String> leave =
                () -> mutationTypename(admin, "removeTeamPlayer(teamPlayerId: \"%s\")".formatted(place));
        Callable<String> start = () -> start(sides);

        try (GameRowLockGate gate =
                GameRowLockGate.holdingCommunity(transactionManager, jdbcTemplate, Long.valueOf(leagueId))) {
            if (theStartIsFirst) {
                assertThat(gate.runInQueueOrder(start, leave)).contains(STARTED);
            } else {
                assertThat(gate.runInQueueOrder(leave, start)).contains(STARTED);
            }
        }

        assertThat(rosters.membersOfTeam(sides.first())).hasSize(theStartIsFirst ? 1 : 0);
    }

    @Test
    void tenStartsAndAChangeOfTheTeam_atOnce_allSucceed() throws Exception {
        List<Sides> games = IntStream.range(0, 10).mapToObj(_ -> game()).toList();
        String memberId = leagues.memberId(leagueId, player.id());

        try (ExecutorService pool = Executors.newFixedThreadPool(games.size() + 1)) {
            List<Future<String>> starts = new ArrayList<>();
            for (Sides sides : games) {
                starts.add(pool.submit(() -> start(sides)));
            }
            Future<String> join = pool.submit(() -> leagues.addPlayerToTeam(homeTeamId, memberId));
            for (Future<String> start : starts) {
                assertThat(start.get()).isEqualTo(STARTED);
            }
            assertThat(join.get()).isNotNull();
        }
    }

    @Test
    void joiningATeam_asksForAllItsGamesInOneGo_howeverManyPlayInThem() {
        Sides one = game();
        long ofOneEmptyGame = statementsToJoin("line-up-first");
        for (int i = 0; i < 4; i++) {
            join(homeTeamId, member("line-up-home-" + i));
            join(awayTeamId, member("line-up-away-" + i));
        }
        long ofOneFullGame = statementsToJoin("line-up-second");
        for (int i = 1; i < 30; i++) {
            game();
        }
        long ofThirtyFullGames = statementsToJoin("line-up-third");

        assertThat(rosters.membersOfTeam(one.first())).hasSize(7);
        assertThat(ofOneFullGame).isEqualTo(ofOneEmptyGame);
        assertThat(ofThirtyFullGames - ofOneFullGame)
                .as("one new place in each of the 29 other games")
                .isEqualTo(29);
    }

    @Test
    void leavingATeam_asksForAllItsGamesInOneGo_howeverManyPlayInThem() {
        game();
        String first = join(homeTeamId, member("line-up-first"));
        String second = join(homeTeamId, member("line-up-second"));
        String third = join(homeTeamId, member("line-up-third"));
        long ofOneGame = statementsToLeave(first);
        for (int i = 0; i < 4; i++) {
            join(homeTeamId, member("line-up-home-" + i));
            join(awayTeamId, member("line-up-away-" + i));
        }
        long ofOneFullGame = statementsToLeave(second);
        for (int i = 1; i < 30; i++) {
            game();
        }
        long ofThirtyFullGames = statementsToLeave(third);

        assertThat(ofOneFullGame).isEqualTo(ofOneGame);
        assertThat(ofThirtyFullGames - ofOneFullGame)
                .as("one place taken back in each of the 29 other games")
                .isEqualTo(29);
    }

    private long statementsToJoin(String sub) {
        String memberId = leagues.memberId(leagueId, member(sub).id());
        return statementsOf(() -> leagues.addPlayerToTeam(homeTeamId, memberId), "insert into league_team_player");
    }

    private long statementsToLeave(String place) {
        return statementsOf(() -> leagues.removeTeamPlayer(place), "update league_team_player");
    }

    private static long statementsOf(Runnable change, String itsOwnStatement) {
        List<Statement> statements = StatementCounter.preparedStatements(change).statements();
        String changingThread = statements.stream()
                .filter(statement -> statement.sql().startsWith(itsOwnStatement))
                .findFirst()
                .orElseThrow()
                .thread();
        return statements.stream()
                .filter(statement -> statement.thread().equals(changingThread))
                .count();
    }

    private Sides game() {
        return sidesOf(leagues.scheduleGame(
                seasonId,
                homeTeamId,
                awayTeamId,
                "PUBLIC",
                Instant.now().plus(3, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS)));
    }

    private Account member(String sub) {
        Account account = account(sub);
        leagues.addMember(leagueId, account.tester(), account.id());
        return account;
    }

    private String join(String teamId, Account member) {
        return leagues.addPlayerToTeam(teamId, leagues.memberId(leagueId, member.id()));
    }

    private Long sideIn(Sides sides, Account account) {
        return rosters.sideOrNull(account.id(), Long.valueOf(sides.gameId()));
    }
}
