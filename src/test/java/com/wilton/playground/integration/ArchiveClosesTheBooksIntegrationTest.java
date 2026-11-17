package com.wilton.playground.integration;

import static com.wilton.playground.integration.CalendarFeedUrls.leagueFeedPath;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.league.competition.service.LeagueGameReminderService;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import reactor.test.StepVerifier;

/**
 * Archiving a League closes its books, through the real controllers, services and Cerbos. The archive cancels every
 * upcoming game, reported or not, with no message per game; open game pages, calendar feeds and reminders follow the
 * cancelled rows. Games in progress, played, already cancelled and past unstarted games are left as they are, and
 * unconfirmed results stay unconfirmed and out of the standings. Archiving a Group cancels its upcoming games the same
 * way, and tells nobody.
 */
class ArchiveClosesTheBooksIntegrationTest extends AbstractIntegrationTest {

    private static final String ADMIN_SUB = "acb-admin";

    private static final Duration VERIFY_TIMEOUT = Duration.ofSeconds(10);

    /** The timezone {@link GroupTestFixtures#createGroup} gives every group. */
    private static final ZoneId GROUP_ZONE = ZoneId.of("America/New_York");

    /** Time for the WebSocket handshake, connection_init and subscription registration to complete. */
    private static final long SUBSCRIPTION_SETUP_MILLIS = 500;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private LeagueGameReminderService reminderService;

    private HttpGraphQlTester admin;
    private HttpGraphQlTester homeCaptain;
    private HttpGraphQlTester awayCaptain;
    private HttpGraphQlTester member;
    private HttpGraphQlTester stranger;
    private Long homeCaptainId;
    private Long awayCaptainId;
    private Long memberId;
    private LeagueTestFixtures leagues;

    @BeforeEach
    void provisionCallers() {
        admin = provisionedTester(ADMIN_SUB);
        homeCaptain = provisionedTester("acb-home-captain");
        awayCaptain = provisionedTester("acb-away-captain");
        member = provisionedTester("acb-member");
        stranger = provisionedTester("acb-stranger");
        homeCaptainId = getCurrentUserId(homeCaptain);
        awayCaptainId = getCurrentUserId(awayCaptain);
        memberId = getCurrentUserId(member);
        leagues = new LeagueTestFixtures(admin);
    }

    // ============================================================================
    // What the archive cancels, and what it leaves
    // ============================================================================

    @Test
    void archive_cancelsEveryUpcomingGame_reportedOrNot() {
        Books books = books();

        assertThat(archive(books.leagueId())).isEqualTo(2);

        assertThat(statuses(books))
                .containsExactly(
                        Map.entry("upcoming", "CANCELLED"),
                        Map.entry("upcomingReported", "CANCELLED"),
                        Map.entry("upcomingConfirmed", "FINALIZED"),
                        Map.entry("pastUnreported", "SCHEDULED"),
                        Map.entry("pastReported", "SCHEDULED"),
                        Map.entry("cancelledBefore", "CANCELLED"));
    }

    /** The sweep writes no game_result: the early report stays on the cancelled game, unconfirmed (PD-1). */
    @Test
    void archive_leavesTheEarlyReportOnTheCancelledGame_unconfirmed() {
        Books books = books();

        archive(books.leagueId());

        assertThat(gameStatus(books.upcomingReported())).isEqualTo("CANCELLED");
        Map<String, Object> result = resultRow(books.upcomingReported());
        assertThat(result.get("reported_at")).isNotNull();
        assertThat(result.get("confirmed_at")).isNull();
    }

    @Test
    void archive_unconfirmedResultsStayUnconfirmed() {
        Books books = books();

        assertThat(archive(books.leagueId())).isEqualTo(2);

        assertThat(resultRow(books.pastReported()).get("confirmed_at")).isNull();
        assertThat(gameStatus(books.pastReported())).isEqualTo("SCHEDULED");
    }

    @Test
    void archive_twice_secondCancelsNothing() {
        Books books = books();
        assertThat(archive(books.leagueId())).isEqualTo(2);
        Map<String, String> afterFirst = statuses(books);

        assertThat(archive(books.leagueId())).isZero();

        assertThat(statuses(books)).isEqualTo(afterFirst);
    }

    // ============================================================================
    // Who hears of the cancels
    // ============================================================================

    /** The captains are on both rosters; their one GameCancelledNotification is for the game cancelled by hand. */
    @Test
    void archive_sendsNoGameCancelledNotificationForTheGamesItCancels() {
        Books books = books();

        assertThat(archive(books.leagueId())).isEqualTo(2);
        awaitNoIncompletePublications();

        for (HttpGraphQlTester captain : List.of(homeCaptain, awayCaptain)) {
            assertThat(cancelledNotificationGameIds(captain))
                    .containsExactly(books.cancelledBefore().toString());
        }
    }

    /**
     * Current members only, minus the archiving admin (PD-2): a user who joined and left is not told. Members can still
     * read the archived league through real Cerbos, so the notification's league link resolves.
     */
    @Test
    void archive_everyMemberButTheArchiverGetsOneLeagueArchivedNotification() {
        Books books = books();
        HttpGraphQlTester departed = provisionedTester("acb-departed");
        leagues.addMember(books.leagueId().toString(), departed, getCurrentUserId(departed));
        departed.document("mutation { leaveLeague(leagueId: \"%d\") { __typename } }".formatted(books.leagueId()))
                .execute()
                .path("leaveLeague.__typename")
                .entity(String.class)
                .isEqualTo("LeaveLeagueResponse");

        assertThat(archive(books.leagueId())).isEqualTo(2);
        awaitNoIncompletePublications();

        Map<String, Object> expected = Map.of(
                "__typename",
                "LeagueArchivedNotification",
                "league",
                Map.of("id", books.leagueId().toString()),
                "leagueName",
                "Books",
                "cancelledGameCount",
                2,
                "archivedBy",
                Map.of("id", getCurrentUserId(admin).toString()));
        for (HttpGraphQlTester recipient : List.of(member, homeCaptain, awayCaptain)) {
            assertThat(leagueArchivedNotifications(recipient)).containsExactly(expected);
        }
        for (HttpGraphQlTester notTold : List.of(admin, departed)) {
            assertThat(notificationTypenames(notTold)).doesNotContain("LeagueArchivedNotification");
        }
    }

    /** The home captain reported the cancelled upcomingReported and the frozen pastReported: told once, nothing more. */
    @Test
    void archive_frozenResultCaptain_getsNothingElse() {
        Books books = books();
        awaitNoIncompletePublications();
        List<String> expected = new ArrayList<>(notificationTypenames(homeCaptain));
        expected.add("LeagueArchivedNotification");

        assertThat(archive(books.leagueId())).isEqualTo(2);
        awaitNoIncompletePublications();

        assertThat(notificationTypenames(homeCaptain)).containsExactlyInAnyOrderElementsOf(expected);
    }

    /** A second archive returns early and publishes nothing, so nobody is told twice. */
    @Test
    void archive_twice_secondNotifiesNobody() {
        Books books = books();
        assertThat(archive(books.leagueId())).isEqualTo(2);
        awaitNoIncompletePublications();

        assertThat(archive(books.leagueId())).isZero();
        awaitNoIncompletePublications();

        assertThat(notificationTypenames(member)).containsOnlyOnce("LeagueArchivedNotification");
    }

    @Test
    void archive_openGamePageReceivesGameCancelledEvent() throws InterruptedException {
        Books books = books();
        StepVerifier verifier = StepVerifier.create(authenticatedWsTester(ADMIN_SUB)
                        .document("""
                                subscription {
                                  gameEvents(gameId: %d) { __typename occurredAt game { gameStatus } }
                                }
                                """.formatted(books.upcoming()))
                        .executeSubscription()
                        .toFlux())
                .assertNext(response -> response.path("gameEvents.__typename")
                        .entity(String.class)
                        .isEqualTo("GameCancelledEvent")
                        .path("gameEvents.occurredAt")
                        .hasValue()
                        .path("gameEvents.game.gameStatus")
                        .entity(String.class)
                        .isEqualTo("CANCELLED"))
                .thenCancel()
                .verifyLater();

        Thread.sleep(SUBSCRIPTION_SETUP_MILLIS);

        archive(books.leagueId());

        verifier.verify(VERIFY_TIMEOUT);
    }

    @Test
    void archive_calendarFeedShowsTheGameCancelled() {
        Books books = books();
        String feedPath = leagueFeedPath(admin, books.leagueId().toString());

        archive(books.leagueId());

        assertThat(vevent(http("GET", feedPath).body(), gameUid(books.upcoming())))
                .contains("\r\nSTATUS:CANCELLED\r\n")
                .contains("\r\nSUMMARY:Cancelled: Home vs Away — Basketball\r\n");
    }

    @Test
    void archive_cancelledGameIsNotReminded() {
        Books books = books();
        Long soon = scheduleGame(books, Instant.now().plus(1, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS));
        assertThat(reminderService.findDueGameIds(Instant.now())).contains(soon);

        archive(books.leagueId());

        assertThat(reminderService.findDueGameIds(Instant.now())).doesNotContain(soon);
    }

    // ============================================================================
    // Seasons
    // ============================================================================

    /**
     * Seasons have no draft state, so one that has not started yet is ACTIVE too, and the archive completes it with
     * the running one (PD-3). Otherwise it would stay the league's current season for ever.
     */
    @Test
    void archive_completesEveryActiveSeason_andNobodyGetsASeasonNotification() {
        Books books = books();
        Long nextSeason = createSeasonStarting(books.leagueId(), LocalDate.now().plusMonths(1));
        currentSeason(books.leagueId())
                .path("league.currentSeason.id")
                .entity(String.class)
                .isEqualTo(nextSeason.toString());

        archive(books.leagueId());

        assertThat(seasonStatus(books.seasonId())).isEqualTo("COMPLETED");
        assertThat(seasonStatus(nextSeason)).isEqualTo("COMPLETED");
        currentSeason(books.leagueId()).path("league.currentSeason").valueIsNull();
        awaitNoIncompletePublications();
        for (HttpGraphQlTester recipient : List.of(admin, homeCaptain, awayCaptain, member)) {
            assertThat(notificationTypenames(recipient)).doesNotContain("SeasonStatusChangedNotification");
        }
    }

    // ============================================================================
    // Standings
    // ============================================================================

    /**
     * Guard (R8): standings count only confirmed results, so the archive changes nothing. Home won the confirmed
     * upcoming game and Away the confirmed past one; the cancelled reported game and the unconfirmed past one, both
     * won by Home, are in neither table.
     */
    @Test
    void archive_standingsAreUnchanged_cancelledAndUnconfirmedGamesDoNotCount() {
        Books books = books();
        Long pastConfirmed =
                scheduleGame(books, Instant.now().minus(2, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS));
        reportAndConfirm(pastConfirmed, 1, 3);
        List<Map<String, Object>> before = standings(books);

        // The extra game is past and FINALIZED, so the archive cancels only the books' two upcoming games.
        assertThat(archive(books.leagueId())).isEqualTo(2);

        List<Map<String, Object>> after = standings(books);
        assertThat(after).containsExactlyInAnyOrderElementsOf(before);
        assertThat(after)
                .containsExactlyInAnyOrder(
                        Map.of("team", Map.of("name", "Home"), "wins", 1, "losses", 1, "gamesPlayed", 2),
                        Map.of("team", Map.of("name", "Away"), "wins", 1, "losses", 1, "gamesPlayed", 2));
    }

    // ============================================================================
    // The preview
    // ============================================================================

    /**
     * R5 parity: the preview counts the games the archive then cancels. In PO-A2b2-7's flip set: flipped, the counts
     * are 1, 2, 1, 1.
     */
    @Test
    void archivePreview_admin_reportsWhatTheArchiveThenDoes() {
        Books books = books();

        Map<String, Object> preview = archivePreview(admin, books.leagueId())
                .path("league.archivePreview")
                .entity(new ParameterizedTypeReference<Map<String, Object>>() {})
                .get();

        assertThat(preview).isEqualTo(BOOKS_PREVIEW);
        assertThat(archive(books.leagueId())).isEqualTo(preview.get("gamesToCancelCount"));
    }

    @Test
    void archivePreview_orgAdminWhoIsNotAMember_seesIt() {
        Books books = books();
        HttpGraphQlTester orgAdmin = provisionedTester("acb-org-admin");
        String orgId = jdbcTemplate.queryForObject(
                "select organization_id from league where id = ?", String.class, books.leagueId());
        leagues.addOrgAdmin(orgId, getCurrentUserId(orgAdmin));

        archivePreview(orgAdmin, books.leagueId())
                .path("league.archivePreview")
                .entity(new ParameterizedTypeReference<Map<String, Object>>() {})
                .isEqualTo(BOOKS_PREVIEW);
    }

    /**
     * The stranger and an anonymous viewer are asked on a PUBLIC league, which they can read, so the null is the
     * preview's own.
     */
    @Test
    void archivePreview_memberCaptainAndStranger_null() {
        Books books = books();
        Long publicLeagueId =
                Long.parseLong(leagues.createLeague(leagues.createOrganization("Open Org"), "Open", "PUBLIC"));

        assertNoArchivePreview(member, books.leagueId());
        assertNoArchivePreview(homeCaptain, books.leagueId());
        assertNoArchivePreview(stranger, publicLeagueId);
        assertNoArchivePreview(graphQlTester, publicLeagueId);
    }

    @Test
    void archivePreview_afterArchive_null() {
        Books books = books();

        archive(books.leagueId());

        assertNoArchivePreview(admin, books.leagueId());
    }

    // ============================================================================
    // Groups: archiving a group cancels its upcoming games, and tells nobody
    // ============================================================================

    @Test
    void archiveGroup_cancelsItsMaterializedUpcomingGame() {
        GroupGame groupGame = groupGame();

        archiveGroup(groupGame.groupId());

        assertThat(gameStatus(groupGame.gameId())).isEqualTo("CANCELLED");
    }

    /** Core does not re-check the owner of a game it cancels, so the id query's group scope is the only guard. */
    @Test
    void archiveGroup_leavesAnotherGroupsUpcomingGameScheduled() {
        GroupGame archived = groupGame();
        GroupGame other = groupGame();

        archiveGroup(archived.groupId());

        assertThat(gameStatus(archived.gameId())).isEqualTo("CANCELLED");
        assertThat(gameStatus(other.gameId())).isEqualTo("SCHEDULED");
    }

    /** The cancelled game is no longer SCHEDULED, so a withdraw is refused (plan-A2b1 Later 9, for future games). */
    @Test
    void archiveGroup_afterwardsWithdrawIsRefusedAsNotScheduled() {
        GroupGame groupGame = groupGame();

        archiveGroup(groupGame.groupId());

        member.document("""
                        mutation { withdrawFromOccurrence(input: { seriesId: %d, occurrenceDate: "%s" }) {
                          __typename
                        } }
                        """.formatted(groupGame.seriesId(), groupGame.occurrenceDate()))
                .execute()
                .path("withdrawFromOccurrence.__typename")
                .entity(String.class)
                .isEqualTo("GameNotScheduledError");
    }

    /** Guard: a casual cancel never notifies, and the group archive adds no notification of its own. */
    @Test
    void archiveGroup_noOneIsNotified() {
        GroupGame groupGame = groupGame();
        awaitNoIncompletePublications();
        List<String> adminBefore = notificationTypenames(admin);
        List<String> memberBefore = notificationTypenames(member);

        archiveGroup(groupGame.groupId());
        awaitNoIncompletePublications();

        assertThat(notificationTypenames(admin))
                .doesNotContain("GameCancelledNotification")
                .containsExactlyInAnyOrderElementsOf(adminBefore);
        assertThat(notificationTypenames(member))
                .doesNotContain("GameCancelledNotification")
                .containsExactlyInAnyOrderElementsOf(memberBefore);
        // Not vacuous: the archive did cancel the member's game.
        assertThat(gameStatus(groupGame.gameId())).isEqualTo("CANCELLED");
    }

    /** The ids of {@link #groupGame()}: a group, its series, the first occurrence's date and the game made from it. */
    private record GroupGame(Long groupId, Long seriesId, LocalDate occurrenceDate, Long gameId) {}

    /**
     * A group created by {@code admin}, with {@code member} added and a weekly series starting tomorrow. {@code member}
     * answers YES for the first occurrence and then materializes it, so the game is SCHEDULED and starts tomorrow.
     */
    private GroupGame groupGame() {
        GroupTestFixtures groups = new GroupTestFixtures(admin);
        String groupId = groups.createGroup("Pickup");
        String seriesId = groups.createGameSeries(groupId);
        groups.addGroupMember(groupId, memberId);
        LocalDate occurrenceDate = jdbcTemplate
                .queryForObject(
                        "select dtstart from game_series where id = ?", Timestamp.class, Long.parseLong(seriesId))
                .toInstant()
                .atZone(GROUP_ZONE)
                .toLocalDate();
        member.document("""
                        mutation { upsertOccurrenceRsvp(input: { seriesId: %s, occurrenceDate: "%s", answer: YES }) {
                          ... on UpsertOccurrenceRsvpResponse { rsvp { status } }
                        } }
                        """.formatted(seriesId, occurrenceDate))
                .execute()
                .path("upsertOccurrenceRsvp.rsvp.status")
                .entity(String.class)
                .isEqualTo("YES");
        String gameId = member.document("""
                        mutation { createGameFromSeriesOccurrence(input: { seriesId: %s, occurrenceDate: "%s" }) {
                          ... on CreateGameFromSeriesOccurrenceResponse { game { id } }
                        } }
                        """.formatted(seriesId, occurrenceDate))
                .execute()
                .path("createGameFromSeriesOccurrence.game.id")
                .entity(String.class)
                .get();
        assertThat(gameStatus(Long.parseLong(gameId))).isEqualTo("SCHEDULED");
        return new GroupGame(Long.parseLong(groupId), Long.parseLong(seriesId), occurrenceDate, Long.parseLong(gameId));
    }

    private void archiveGroup(Long groupId) {
        admin.document("mutation { archiveGroup(groupId: \"%d\") { __typename } }".formatted(groupId))
                .execute()
                .path("archiveGroup.__typename")
                .entity(String.class)
                .isEqualTo("ArchiveGroupResponse");
    }

    // ============================================================================
    // Fixture
    // ============================================================================

    /**
     * The archive preview of {@link #books()}: it cancels {@code upcoming} and {@code upcomingReported}; the
     * unconfirmed result is {@code pastReported}'s, the unreported past game {@code pastUnreported}, and the one
     * season is ACTIVE. {@code upcomingConfirmed} (FINALIZED, confirmed) and {@code cancelledBefore} are in no count.
     */
    private static final Map<String, Object> BOOKS_PREVIEW = Map.of(
            "gamesToCancelCount", 2,
            "unconfirmedResultCount", 1,
            "unreportedPastGameCount", 1,
            "activeSeasonCount", 1);

    /**
     * The ids of {@link #books()}: a league, its season, teams Home and Away, and six PUBLIC games between them. The
     * archive cancels {@code upcoming} and {@code upcomingReported}.
     */
    private record Books(
            Long leagueId,
            Long seasonId,
            Long homeTeamId,
            Long awayTeamId,
            Long upcoming,
            Long upcomingReported,
            Long upcomingConfirmed,
            Long pastUnreported,
            Long pastReported,
            Long cancelledBefore) {}

    /**
     * An UNLISTED league with one season and teams Home and Away, each rostered and captained by its captain, and
     * {@code member} added with no role. Its six games: {@code upcoming} (in 3 days); {@code upcomingReported} (in 3
     * days, reported by the home captain, unconfirmed); {@code upcomingConfirmed} (in 3 days, reported, then
     * confirmed by the away captain, so FINALIZED); {@code pastUnreported} (a day ago); {@code pastReported} (a day
     * ago, reported, unconfirmed); {@code cancelledBefore} (in 3 days, cancelled through {@code cancelGame}). Every
     * report is Home 3, Away 1.
     */
    private Books books() {
        String leagueId = leagues.createLeague(leagues.createOrganization("Books Org"), "Books", "UNLISTED");
        String seasonId = leagues.createSeason(leagueId);
        String homeTeamId = leagues.createTeam(seasonId, "Home");
        String awayTeamId = leagues.createTeam(seasonId, "Away");
        leagues.addMember(leagueId, homeCaptain, homeCaptainId);
        leagues.rosterAndCaptain(homeTeamId, leagues.leaguePlayerId(leagueId, homeCaptainId), homeCaptainId);
        leagues.addMember(leagueId, awayCaptain, awayCaptainId);
        leagues.rosterAndCaptain(awayTeamId, leagues.leaguePlayerId(leagueId, awayCaptainId), awayCaptainId);
        leagues.addMember(leagueId, member, memberId);
        Instant upcomingStart = Instant.now().plus(3, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
        Instant pastStart = Instant.now().minus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);

        Long upcoming = scheduleGame(leagueId, seasonId, homeTeamId, awayTeamId, upcomingStart);
        Long upcomingReported = scheduleGame(leagueId, seasonId, homeTeamId, awayTeamId, upcomingStart);
        report(upcomingReported, 3, 1);
        Long upcomingConfirmed = scheduleGame(leagueId, seasonId, homeTeamId, awayTeamId, upcomingStart);
        reportAndConfirm(upcomingConfirmed, 3, 1);
        Long pastUnreported = scheduleGame(leagueId, seasonId, homeTeamId, awayTeamId, pastStart);
        Long pastReported = scheduleGame(leagueId, seasonId, homeTeamId, awayTeamId, pastStart);
        report(pastReported, 3, 1);
        Long cancelledBefore = scheduleGame(leagueId, seasonId, homeTeamId, awayTeamId, upcomingStart);
        admin.document("mutation { cancelGame(input: { gameId: \"%d\" }) { __typename } }".formatted(cancelledBefore))
                .execute()
                .path("cancelGame.__typename")
                .entity(String.class)
                .isEqualTo("CancelGameResponse");
        return new Books(
                Long.parseLong(leagueId),
                Long.parseLong(seasonId),
                Long.parseLong(homeTeamId),
                Long.parseLong(awayTeamId),
                upcoming,
                upcomingReported,
                upcomingConfirmed,
                pastUnreported,
                pastReported,
                cancelledBefore);
    }

    /** Another PUBLIC game between Home and Away in the books' league and season. */
    private Long scheduleGame(Books books, Instant start) {
        return scheduleGame(
                books.leagueId().toString(),
                books.seasonId().toString(),
                books.homeTeamId().toString(),
                books.awayTeamId().toString(),
                start);
    }

    private Long scheduleGame(String leagueId, String seasonId, String homeTeamId, String awayTeamId, Instant start) {
        return Long.parseLong(leagues.scheduleGame(leagueId, seasonId, homeTeamId, awayTeamId, "PUBLIC", start));
    }

    /** Reports Home {@code home}, Away {@code away} as the home captain. */
    private void report(Long gameId, int home, int away) {
        String game = gameId.toString();
        leagues.reportWithScore(
                homeCaptain,
                game,
                leagues.teamInstanceId(game, "Home"),
                home,
                leagues.teamInstanceId(game, "Away"),
                away);
    }

    /** Reports as the home captain, then confirms as the away captain, which finalizes the game. */
    private void reportAndConfirm(Long gameId, int home, int away) {
        report(gameId, home, away);
        awayCaptain
                .document("mutation { confirmGameResult(input: { gameId: \"%d\" }) { __typename } }".formatted(gameId))
                .execute()
                .path("confirmGameResult.__typename")
                .entity(String.class)
                .isEqualTo("ConfirmGameResultResponse");
    }

    /** Archives the league as {@code admin} and returns {@code cancelledGameCount}. */
    private int archive(Long leagueId) {
        return admin.document("""
                        mutation { archiveLeague(leagueId: "%d") {
                          __typename ... on ArchiveLeagueResponse { cancelledGameCount }
                        } }
                        """.formatted(leagueId))
                .execute()
                .path("archiveLeague.__typename")
                .entity(String.class)
                .isEqualTo("ArchiveLeagueResponse")
                .path("archiveLeague.cancelledGameCount")
                .entity(Integer.class)
                .get();
    }

    // ============================================================================
    // Helpers
    // ============================================================================

    /** Each of the books' six games by fixture name, in fixture order, with its status. */
    private Map<String, String> statuses(Books books) {
        Map<String, String> statuses = new LinkedHashMap<>();
        statuses.put("upcoming", gameStatus(books.upcoming()));
        statuses.put("upcomingReported", gameStatus(books.upcomingReported()));
        statuses.put("upcomingConfirmed", gameStatus(books.upcomingConfirmed()));
        statuses.put("pastUnreported", gameStatus(books.pastUnreported()));
        statuses.put("pastReported", gameStatus(books.pastReported()));
        statuses.put("cancelledBefore", gameStatus(books.cancelledBefore()));
        return statuses;
    }

    private String gameStatus(Long gameId) {
        return jdbcTemplate.queryForObject("select game_status from game where id = ?", String.class, gameId);
    }

    /** The game's result row; fails when it has none. */
    private Map<String, Object> resultRow(Long gameId) {
        return jdbcTemplate.queryForMap("select reported_at, confirmed_at from game_result where id = ?", gameId);
    }

    private List<Map<String, Object>> standings(Books books) {
        return admin.document("""
                        query { league(idOrSlug: "%d") { season(id: "%d") {
                          standings { team { name } wins losses gamesPlayed }
                        } } }
                        """.formatted(books.leagueId(), books.seasonId()))
                .execute()
                .path("league.season.standings")
                .entity(new ParameterizedTypeReference<List<Map<String, Object>>>() {})
                .get();
    }

    /** The game ids of the recipient's GameCancelledNotifications. */
    private List<String> cancelledNotificationGameIds(HttpGraphQlTester recipient) {
        return recipient
                .document("""
                        query { notifications(first: 50) { edges { node {
                          __typename ... on GameCancelledNotification { game { id } }
                        } } } }
                        """)
                .execute()
                .path("notifications.edges[?(@.node.__typename == 'GameCancelledNotification')].node.game.id")
                .entityList(String.class)
                .get();
    }

    /** The recipient's LeagueArchivedNotifications, each with its league id, leagueName, count and archivedBy id. */
    private List<Map<String, Object>> leagueArchivedNotifications(HttpGraphQlTester recipient) {
        return recipient
                .document("""
                        query { notifications(first: 50) { edges { node {
                          __typename
                          ... on LeagueArchivedNotification {
                            league { id } leagueName cancelledGameCount archivedBy { id }
                          }
                        } } } }
                        """)
                .execute()
                .path("notifications.edges[?(@.node.__typename == 'LeagueArchivedNotification')].node")
                .entityList(new ParameterizedTypeReference<Map<String, Object>>() {})
                .get();
    }

    /** The recipient's notifications' {@code __typename}s. */
    private List<String> notificationTypenames(HttpGraphQlTester recipient) {
        return recipient
                .document("query { notifications(first: 50) { edges { node { __typename } } } }")
                .execute()
                .path("notifications.edges[*].node.__typename")
                .entityList(String.class)
                .get();
    }

    /** A new season, named Autumn, starting on {@code startDate}. */
    private Long createSeasonStarting(Long leagueId, LocalDate startDate) {
        return Long.parseLong(admin.document("""
                        mutation { createSeason(input: { leagueId: %d, name: "Autumn", startDate: "%s" }) {
                          ... on CreateSeasonResponse { season { id } }
                        } }
                        """.formatted(leagueId, startDate))
                .execute()
                .path("createSeason.season.id")
                .entity(String.class)
                .get());
    }

    /** The league's {@code currentSeason { id }}, as the admin sees it. */
    private GraphQlTester.Response currentSeason(Long leagueId) {
        return admin.document("query { league(idOrSlug: \"%d\") { currentSeason { id } } }".formatted(leagueId))
                .execute();
    }

    /** The league's {@code id} and {@code archivePreview}, as {@code viewer} sees them. */
    private GraphQlTester.Response archivePreview(HttpGraphQlTester viewer, Long leagueId) {
        return viewer.document("""
                        query { league(idOrSlug: "%d") { id archivePreview {
                          gamesToCancelCount unconfirmedResultCount unreportedPastGameCount activeSeasonCount
                        } } }
                        """.formatted(leagueId)).execute();
    }

    /** The viewer can read the league, and its archivePreview is null. */
    private void assertNoArchivePreview(HttpGraphQlTester viewer, Long leagueId) {
        archivePreview(viewer, leagueId)
                .path("league.id")
                .entity(String.class)
                .isEqualTo(leagueId.toString())
                .path("league.archivePreview")
                .valueIsNull();
    }

    private String seasonStatus(Long seasonId) {
        return jdbcTemplate.queryForObject("select status from season where id = ?", String.class, seasonId);
    }

    private static String gameUid(Long gameId) {
        return "game-" + gameId + "@sports-playground.fyi";
    }

    /** The VEVENT block (BEGIN through END) carrying {@code uid}; fails when the feed has none. */
    private static String vevent(String feed, String uid) {
        int at = feed.indexOf("\r\nUID:" + uid + "\r\n");
        assertThat(at).as("VEVENT %s in feed:%n%s", uid, feed).isNotNegative();
        int begin = feed.lastIndexOf("BEGIN:VEVENT\r\n", at);
        int end = feed.indexOf("END:VEVENT\r\n", at);
        return feed.substring(begin, end + "END:VEVENT\r\n".length());
    }

    /** Waits until every Spring Modulith event publication, the notification fan-out's included, has completed. */
    private void awaitNoIncompletePublications() {
        Awaitility.await()
                .atMost(Duration.ofSeconds(5))
                .pollInterval(Duration.ofMillis(100))
                .until(() -> jdbcTemplate.queryForObject(
                                "select count(*) from event_publication where completion_date is null", Long.class)
                        == 0L);
    }

    private HttpGraphQlTester provisionedTester(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return tester;
    }
}
