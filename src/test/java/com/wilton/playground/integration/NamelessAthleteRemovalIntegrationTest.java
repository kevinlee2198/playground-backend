package com.wilton.playground.integration;

import static com.wilton.playground.integration.ArchiveRaceSupport.WAITER_SECONDS;
import static com.wilton.playground.integration.ArchiveRaceSupport.principal;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.integration.ArchiveRaceSupport.Caller;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.logging.LogLevel;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.transaction.PlatformTransactionManager;

@ExtendWith(OutputCaptureExtension.class)
class NamelessAthleteRemovalIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String REMOVED = RosterMutations.ATHLETES_REMOVED;
    private static final String APP_LOGGER = "com.wilton.playground";

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private GameParticipantService gameParticipantService;

    @Autowired
    private LoggingSystem loggingSystem;

    private Account owner;
    private Account member;

    @BeforeEach
    void provisionAccounts() {
        owner = account("nar-owner");
        member = account("nar-member");
    }

    @Test
    void owner_removesThem_whoeverBlockedWhom() {
        String gameId = createPublicBasketballGameAndGetId(owner.tester());
        String homeId = addTeam(gameId, "Home", member);
        block(member, owner);

        assertRemoved(owner, gameId, homeId, member);

        Account blockedByOwner = account("nar-blocked-by-owner");
        String otherGameId = createPublicBasketballGameAndGetId(owner.tester());
        String otherHomeId = addTeam(otherGameId, "Home", blockedByOwner);
        block(owner, blockedByOwner);

        assertRemoved(owner, otherGameId, otherHomeId, blockedByOwner);
    }

    @Test
    void editorInABlockWithTheMember_removesThem() {
        String gameId = createPublicBasketballGameAndGetId(owner.tester());
        String homeId = addTeam(gameId, "Home", member);
        Account editor = account("nar-editor");
        assertThat(mutationTypename(
                        owner, "addGameEditor(input: { gameId: %s, userId: %s })".formatted(gameId, editor.id())))
                .isEqualTo("AddGameEditorResponse");
        block(editor, member);

        assertRemoved(editor, gameId, homeId, member);
    }

    @Test
    void leagueAdmin_removesARosteredBlocker() {
        LeagueTestFixtures leagues = new LeagueTestFixtures(owner.tester());
        LeagueGame game = leagueGame(leagues, member, Instant.now().plus(3, ChronoUnit.DAYS));
        Account admin = account("nar-league-admin");
        leagues.addMember(game.leagueId(), admin.tester(), admin.id());
        leagues.changeRole(game.leagueId(), admin.id(), "ADMIN");
        block(member, admin);

        assertRemoved(admin, game.gameId(), game.homeId(), member);
    }

    @Test
    void groupAdmin_removesThemFromAGroupGame() {
        Account admin = account("nar-group-admin");
        GroupTestFixtures groups = new GroupTestFixtures(owner.tester());
        String groupId = groups.createGroup("Nameless Pickup");
        String seriesId = groups.createGameSeries(groupId);
        groups.addMember(groupId, admin.tester(), admin.id());
        groups.changeRole(groupId, admin.id(), "ADMIN");
        groups.addMember(groupId, member.tester(), member.id());
        String gameId = gameFromSeries(owner, seriesId);
        String homeId = addTeam(gameId, "Home", member);
        block(member, admin);

        assertRemoved(admin, gameId, homeId, member);
    }

    @Test
    void teammateAndStranger_areRefused_theMemberStays() {
        Account teammate = account("nar-teammate");
        Account stranger = account("nar-stranger");
        String gameId = createPublicBasketballGameAndGetId(owner.tester());
        String homeId = addTeam(gameId, "Home", teammate);
        assertThat(mutationTypename(owner, rosters.addToTeam(homeId, member.id())))
                .isEqualTo(RosterMutations.ATHLETE_ADDED);
        block(member, teammate);
        block(member, stranger);

        for (Account caller : List.of(teammate, stranger)) {
            assertRefused(caller, RosterMutations.removeAthletes(gameId, namelessAthlete(caller, gameId, "Home")));
        }

        assertThat(rosterOf(homeId).contains(member.id())).as("member stays").isTrue();
    }

    @Test
    void unblockedBetweenReadAndRemoval_isStillRemoved() {
        String gameId = createPublicBasketballGameAndGetId(owner.tester());
        String homeId = addTeam(gameId, "Home", member);
        block(member, owner);
        String athleteId = namelessAthlete(owner, gameId, "Home");
        assertThat(mutationTypename(member, "unblockUser(input: { userId: %s })".formatted(owner.id())))
                .isEqualTo("UnblockUserResponse");

        assertRemoved(owner, gameId, homeId, athleteId, member);
    }

    @Test
    void memberLeftWhileTheRemovalWaited_theRemovalIsDone() throws Exception {
        LeagueGame game = leagueGame(
                new LeagueTestFixtures(owner.tester()), member, Instant.now().plus(3, ChronoUnit.DAYS));
        block(member, owner);
        String athleteId = namelessAthlete(owner, game.gameId(), "Home");
        PlaygroundPrincipal leaving = principal(new Caller(member.tester(), member.id(), "nar-leaving"));

        String raced;
        try (ExecutorService pool = Executors.newSingleThreadExecutor();
                GameRowLockGate gate = GameRowLockGate.holding(
                        transactionManager,
                        jdbcTemplate,
                        "member leaves",
                        () -> gameParticipantService.removeAthletes(
                                Long.valueOf(game.gameId()), Set.of(Long.valueOf(athleteId)), leaving))) {
            gate.hold();
            Future<String> removal = pool.submit(
                    () -> mutationTypename(owner, RosterMutations.removeAthletes(game.gameId(), athleteId)));
            gate.awaitWaiters(1);
            gate.release();
            raced = removal.get(WAITER_SECONDS, TimeUnit.SECONDS);
        }

        assertThat(raced).isEqualTo(REMOVED);
        assertThat(rosterOf(game.homeId()).contains(member.id()))
                .as("member gone")
                .isFalse();
    }

    @Test
    void archivedLeague_isRefused_theMemberStays() {
        LeagueGame game = leagueGame(
                new LeagueTestFixtures(owner.tester()), member, Instant.now().minus(1, ChronoUnit.DAYS));
        block(member, owner);
        String athleteId = namelessAthlete(owner, game.gameId(), "Home");
        assertThat(mutationTypename(owner, "archiveLeague(leagueId: \"%s\")".formatted(game.leagueId())))
                .isEqualTo("ArchiveLeagueResponse");

        assertRefused(owner, RosterMutations.removeAthletes(game.gameId(), athleteId));

        assertThat(rosterOf(game.homeId()).contains(member.id()))
                .as("member stays")
                .isTrue();
    }

    @Test
    void loggedGame_removed_isNotRecordedAsLeavingByThemselves() {
        String gameId =
                loggedPublic(owner, BASKETBALL, named("Hoopers", me(), player(member)), named("Rivals", guest("Ann")));
        String hoopersId = new LeagueTestFixtures(owner.tester()).teamInstanceId(gameId, "Hoopers");
        assertThat(tagsOf(gameId, member)).isOne();
        block(member, owner);

        assertRemoved(owner, gameId, hoopersId, namelessAthlete(owner, gameId, "Hoopers"), member);

        assertThat(tagsOf(gameId, member)).as("the member's tag is cleared").isZero();
        assertThat(jdbcTemplate.queryForObject(
                        "SELECT count(*) FROM game_self_removal WHERE game_id = ?", Long.class, Long.parseLong(gameId)))
                .as("an organizer's removal is not a self-removal")
                .isZero();
    }

    @Test
    void answersAndLogLines_doNotSayWhoItWas(CapturedOutput output) {
        Account stranger = account("nar-stranger");
        String gameId = createPublicBasketballGameAndGetId(owner.tester());
        addTeam(gameId, "Home", member);
        block(member, owner);
        block(member, stranger);
        String removal = "mutation { %s { __typename ... on RefusedError { message } } }"
                .formatted(RosterMutations.removeAthletes(gameId, namelessAthlete(owner, gameId, "Home")));
        List<String> names = namesOf(member);

        loggingSystem.setLogLevel(APP_LOGGER, LogLevel.DEBUG);
        int logStart = output.getAll().length();
        try {
            for (Account caller : List.of(stranger, owner, owner)) {
                Map<String, Object> answer = field(body(caller, removal), "removeAthletes");
                assertThat(names.stream().noneMatch(answer.toString()::contains))
                        .as("the answer carries no name")
                        .isTrue();
                assertThat(idPattern(member).matcher(answer.toString()).find())
                        .as("the answer carries no account id")
                        .isFalse();
            }
        } finally {
            loggingSystem.setLogLevel(APP_LOGGER, null);
        }

        String logged = output.getAll().substring(logStart);
        assertThat(names.stream().noneMatch(logged::contains))
                .as("no log line carries the member's name")
                .isTrue();
    }

    private record LeagueGame(String leagueId, String gameId, String homeId) {}

    private LeagueGame leagueGame(LeagueTestFixtures leagues, Account rostered, Instant startDate) {
        String leagueId = leagues.createLeague(leagues.createOrganization("Nameless Org"), "Nameless League", "PUBLIC");
        String seasonId = leagues.createSeason(leagueId);
        String homeTeamId = leagues.createTeam(seasonId, "Home");
        String awayTeamId = leagues.createTeam(seasonId, "Away");
        leagues.addMember(leagueId, rostered.tester(), rostered.id());
        leagues.addPlayerToTeam(homeTeamId, leagues.leaguePlayerId(leagueId, rostered.id()));
        String gameId = leagues.scheduleGame(
                leagueId, seasonId, homeTeamId, awayTeamId, "PUBLIC", startDate.truncatedTo(ChronoUnit.SECONDS));
        return new LeagueGame(leagueId, gameId, leagues.teamInstanceId(gameId, "Home"));
    }

    private void assertRemoved(Account caller, String gameId, String teamId, Account removed) {
        assertRemoved(caller, gameId, teamId, namelessAthlete(caller, gameId, "Home"), removed);
    }

    private void assertRemoved(Account caller, String gameId, String teamId, String athleteId, Account removed) {
        assertThat(mutationTypename(caller, RosterMutations.removeAthletes(gameId, athleteId)))
                .isEqualTo(REMOVED);
        assertThat(rosterOf(teamId).contains(removed.id()))
                .as("removed from the team")
                .isFalse();
    }

    private String addTeam(String gameId, String name, Account player) {
        return RosterMutations.sideFrom(owner.tester(), RosterMutations.addSide(gameId, name, player.id()));
    }

    private long tagsOf(String gameId, Account player) {
        return jdbcTemplate.queryForObject(
                "SELECT count(*) FROM game_tag WHERE game_id = ? AND user_id = ?",
                Long.class,
                Long.parseLong(gameId),
                player.id());
    }
}
