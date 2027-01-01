package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.util.TimeZones;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

class StartedGamesInListsIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private enum GameList {
        HOME(
                "games(input: { startAfter: \"%2$s\", startBefore: \"%3$s\" }, sort: [{ field: START_DATE, direction: DESC }], %4$s)"),
        CURRENT_AND_RECENT(
                "games(input: { activeAfter: \"%2$s\" }, sort: [{ field: START_DATE, direction: DESC }], %4$s)"),
        PROFILE("games(input: { userId: %1$d }, sort: [{ field: START_DATE, direction: DESC }], %4$s)"),
        ACTIVITY_FEED("followingActivityFeed(%4$s)");

        private final String query;

        GameList(String query) {
            this.query = query;
        }

        private String field() {
            return query.substring(0, query.indexOf('('));
        }
    }

    private enum ClosedByTheLeague {
        CONFIRMED,
        FORFEITED
    }

    private record Page(List<String> ids, String endCursor, boolean hasNextPage) {}

    private static final Duration HOUR = Duration.ofHours(1);
    private static final Duration DAY = Duration.ofDays(1);

    private final Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);

    private Account owner;

    @BeforeEach
    void createOwner() {
        owner = account("started-games-owner");
    }

    @ParameterizedTest
    @EnumSource(GameList.class)
    void aGamePlayedADayBeforeItsPlannedDay_isListedBelowTheGamesThatStartedAfterIt(GameList list) {
        String playedEarly = planned(now.plus(DAY));
        start(playedEarly, now.minus(HOUR.multipliedBy(5)));
        end(playedEarly, now.minus(HOUR.multipliedBy(4)));
        String live = planned(now.minus(HOUR.multipliedBy(3)));
        start(live, now.minus(HOUR.multipliedBy(2)));
        String upcoming = planned(now.plus(HOUR));

        assertThat(page(list, "first: 10").ids()).containsExactly(upcoming, live, playedEarly);
    }

    @ParameterizedTest
    @ValueSource(ints = {-8, 31})
    void aLiveGamePlannedOutsideTheDaysAsked_isListed_becauseItRunsNow(int plannedInDays) {
        String live = planned(now.plus(DAY.multipliedBy(plannedInDays)));
        start(live, now.minus(HOUR));

        assertThat(page(GameList.HOME, "first: 10").ids()).containsExactly(live);
        assertThat(windowed("IN_PROGRESS", now.minus(DAY.multipliedBy(7)), now.plus(DAY.multipliedBy(30))))
                .containsExactly(live);
    }

    @Test
    void liveGamesAskedForByStatusAlone_includeOneThatHasRunForWeeks() {
        String forgotten = planned(now.minus(DAY.multipliedBy(40)));
        start(forgotten, now.minus(DAY.multipliedBy(40)));
        planned(now.plus(HOUR));

        assertThat(ids("games(input: { gameStatuses: [IN_PROGRESS] }, first: 10)"))
                .containsExactly(forgotten);
    }

    @Test
    void aGamePlayedToday_plannedMoreThanAMonthAgo_isAmongTheCompletedOfTheLastThirtyDays() {
        String playedToday = planned(now.minus(DAY.multipliedBy(31)));
        start(playedToday, now.minus(HOUR.multipliedBy(3)));
        end(playedToday, now.minus(HOUR));

        assertThat(windowed("COMPLETE", now.minus(DAY.multipliedBy(30)), now.plus(DAY.multipliedBy(30))))
                .containsExactly(playedToday);
    }

    @Test
    void aGameIsNotListedAtItsPlan_onceItWasPlayedOnAnotherDay() {
        String played = planned(now.minus(DAY.multipliedBy(10)));
        start(played, now.minus(DAY.multipliedBy(2)));

        Instant plannedDay = now.minus(DAY.multipliedBy(11));
        assertThat(windowed("IN_PROGRESS", plannedDay, plannedDay.plus(DAY.multipliedBy(2))))
                .isEmpty();
    }

    @Test
    void currentAndRecentGames_areTheLiveOnes_theOnesOverSinceThen_andThePlannedOnesFromThenOn() {
        Instant since = now.minus(DAY.multipliedBy(7));
        Instant longAgo = now.minus(DAY.multipliedBy(30));
        Instant justBefore = since.minusSeconds(1);

        String live = planned(longAgo);
        start(live, longAgo);
        String endedToday = played(longAgo, now.minus(HOUR));
        String endedAtThatMoment = played(longAgo, since);
        played(longAgo, justBefore);
        String finalizedToday = played(longAgo, now.minus(HOUR));
        String finalizedBefore = played(longAgo, justBefore);
        for (String gameId : List.of(finalizedToday, finalizedBefore)) {
            change("finalizeGameResults(input: { id: %s })".formatted(gameId));
        }
        String cancelled = planned(now.plus(DAY));
        String cancelledBefore = planned(justBefore);
        for (String gameId : List.of(cancelled, cancelledBefore)) {
            change("cancelGame(input: { gameId: %s })".formatted(gameId));
        }
        String forfeited = forfeited(since);
        forfeited(justBefore);
        String planned = planned(since);
        planned(justBefore);

        assertThat(ids("games(input: { activeAfter: \"%s\" }, first: 20)".formatted(since)))
                .containsExactlyInAnyOrder(
                        live, endedToday, endedAtThatMoment, finalizedToday, cancelled, forfeited, planned);
        assertThat(ids("games(input: { activeAfter: \"%s\", gameStatuses: [COMPLETE] }, first: 20)".formatted(since)))
                .containsExactlyInAnyOrder(endedToday, endedAtThatMoment, finalizedToday, forfeited);
    }

    @ParameterizedTest
    @EnumSource(ClosedByTheLeague.class)
    void aLeagueGameClosedByItsLeague_hasARealEndAndIsRecent_onlyWhenItWasReallyStarted(ClosedByTheLeague how) {
        LeagueTestFixtures leagues = new LeagueTestFixtures(owner.tester());
        String leagueId = leagues.createLeague(leagues.createOrganization("Recent"), "Recent", "PUBLIC");
        String seasonId = leagues.createSeason(leagueId);
        String home = leagues.createTeam(seasonId, "Home");
        String away = leagues.createTeam(seasonId, "Away");
        Instant tenDaysAgo = now.minus(DAY.multipliedBy(10));
        String played = leagues.scheduleGame(seasonId, home, away, "PUBLIC", tenDaysAgo);
        String neverStarted = leagues.scheduleGame(seasonId, home, away, "PUBLIC", tenDaysAgo);
        start(played, tenDaysAgo);

        for (String gameId : List.of(played, neverStarted)) {
            String homeSide = leagues.sideId(gameId, "Home");
            if (how == ClosedByTheLeague.CONFIRMED) {
                leagues.reportWithScore(owner.tester(), gameId, homeSide, 3, leagues.sideId(gameId, "Away"), 1);
            } else {
                change("forfeitGame(input: { gameId: %s, winnerSideId: %s })".formatted(gameId, homeSide));
            }
        }

        assertThat(ids("games(input: { activeAfter: \"%s\" }, first: 10)".formatted(now.minus(DAY.multipliedBy(7)))))
                .containsExactly(played);
        assertThat(endOf(played)).isNotNull();
        assertThat(endOf(neverStarted)).isNull();
    }

    @ParameterizedTest
    @EnumSource(GameList.class)
    void pagesOfStartedAndPlannedGames_haveNoGapAndNoRepeat(GameList list) {
        Instant shared = now.minus(DAY.multipliedBy(3));
        String notStarted = planned(shared.plus(HOUR));
        String startedEarly = planned(now.plus(DAY));
        start(startedEarly, shared);
        String plannedForThatMoment = planned(shared);
        String startedLate = planned(shared.minus(DAY));
        start(startedLate, shared);
        String oldest = planned(shared.minus(HOUR));
        List<String> atThatMoment = List.of(startedEarly, plannedForThatMoment, startedLate);

        List<String> walked = new ArrayList<>();
        Page page = page(list, "first: 2");
        walked.addAll(page.ids());
        while (page.hasNextPage() && walked.size() < 10) {
            page = page(list, "first: 2, after: \"%s\"".formatted(page.endCursor()));
            walked.addAll(page.ids());
        }

        List<String> expected = new ArrayList<>(List.of(notStarted));
        expected.addAll(list == GameList.ACTIVITY_FEED ? atThatMoment.reversed() : atThatMoment);
        expected.add(oldest);
        assertThat(walked).containsExactlyElementsOf(expected);
    }

    @Test
    void aCursorOfAnotherOrder_isRefused() {
        planned(now.plus(HOUR));
        String unsorted = "games(input: { userId: %d }, first: 1".formatted(owner.id());
        String cursor = read("games", unsorted + ")").endCursor();

        assertThat(errorClassifications(
                        owner,
                        "query { %s, sort: [{ field: START_DATE, direction: DESC }], after: \"%s\") { edges { node { id } } } }"
                                .formatted(unsorted, cursor)))
                .containsExactly("BAD_REQUEST");
    }

    private String planned(Instant start) {
        Map<String, Object> created = mutation(
                owner,
                "createGame(input: { sport: { tennis: { format: SINGLES } }, requestId: \"%s\", localStart: \"%s\", timeZone: \"UTC\", visibility: PUBLIC })"
                        .formatted(UUID.randomUUID(), TimeZones.clockTimeOf(start, "UTC")),
                "... on CreateGameResponse { game { id } }");
        String gameId = (String) map(created.get("game")).get("id");
        change(RosterMutations.addToSingles(gameId, owner.id()));
        return gameId;
    }

    private String played(Instant start, Instant end) {
        String gameId = planned(start);
        start(gameId, start);
        end(gameId, end);
        return gameId;
    }

    private String forfeited(Instant start) {
        String gameId = planned(start);
        jdbcTemplate.update("UPDATE game SET game_status = 'COMPLETE' WHERE id = ?", Long.valueOf(gameId));
        jdbcTemplate.update(
                "INSERT INTO game_result (id, confirmed_at, stated) VALUES (?, NOW(), 'FORFEIT')",
                Long.valueOf(gameId));
        return gameId;
    }

    private Object endOf(String gameId) {
        return owner.tester()
                .document("query { game(id: %s) { endedAt } }".formatted(gameId))
                .execute()
                .path("game")
                .entity(MAP)
                .get()
                .get("endedAt");
    }

    private void start(String gameId, Instant moment) {
        change("startGame(input: { id: %s, startedAt: \"%s\" })".formatted(gameId, moment));
    }

    private void end(String gameId, Instant moment) {
        change("endGame(input: { id: %s, endedAt: \"%s\" })".formatted(gameId, moment));
    }

    private void change(String call) {
        assertThat(mutationTypename(owner, call)).endsWith("Response");
    }

    private List<String> windowed(String status, Instant after, Instant before) {
        return ids("games(input: { gameStatuses: [%s], startAfter: \"%s\", startBefore: \"%s\" }, first: 10)"
                .formatted(status, after, before));
    }

    private Page page(GameList list, String paging) {
        return read(
                list.field(),
                list.query.formatted(
                        owner.id(), now.minus(DAY.multipliedBy(7)), now.plus(DAY.multipliedBy(30)), paging));
    }

    private List<String> ids(String query) {
        return read("games", query).ids();
    }

    private Page read(String field, String query) {
        Map<String, Object> games = owner.tester()
                .document("query { %s { edges { node { id } } pageInfo { endCursor hasNextPage } } }".formatted(query))
                .execute()
                .path(field)
                .entity(MAP)
                .get();
        Map<String, Object> pageInfo = map(games.get("pageInfo"));
        List<String> ids = ((List<?>) games.get("edges"))
                .stream()
                        .map(edge -> (String) map(map(edge).get("node")).get("id"))
                        .toList();
        return new Page(ids, (String) pageInfo.get("endCursor"), (boolean) pageInfo.get("hasNextPage"));
    }
}
