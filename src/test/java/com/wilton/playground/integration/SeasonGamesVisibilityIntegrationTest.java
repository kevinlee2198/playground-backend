package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class SeasonGamesVisibilityIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final Instant FIRST_START =
            Instant.now().plus(3, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);

    private enum Viewer {
        VISITOR(false),
        STRANGER(false),
        BLOCKED_BY_THE_OWNER(false),
        LEAGUE_MEMBER(true),
        PARTICIPANT(true),
        GAME_OWNER(true),
        GAME_EDITOR(true),
        PENDING_INVITEE(true),
        ACCEPTED_INVITEE(true),
        LEAGUE_ADMIN(true),
        ORGANIZATION_ADMIN(true);

        private final boolean readsPrivateGames;

        Viewer(boolean readsPrivateGames) {
            this.readsPrivateGames = readsPrivateGames;
        }
    }

    private Account creator;
    private LeagueTestFixtures leagues;
    private String organizationId;
    private String leagueId;
    private String seasonId;
    private String homeId;
    private String awayId;

    @BeforeEach
    void createSeason() {
        creator = account("season-games-creator");
        leagues = new LeagueTestFixtures(creator.tester());
        organizationId = leagues.createOrganization("Season Games");
        leagueId = leagues.createLeague(organizationId, "Open", "PUBLIC");
        seasonId = leagues.createSeason(leagueId);
        homeId = leagues.createTeam(seasonId, "Home");
        awayId = leagues.createTeam(seasonId, "Away");
    }

    @ParameterizedTest
    @EnumSource(Viewer.class)
    void theList_holdsExactlyTheGamesTheViewerCanOpen(Viewer viewer) {
        Account participant = account("season-games-participant");
        leagues.addMember(leagueId, participant.tester(), participant.id());
        leagues.addPlayerToTeam(homeId, leagues.memberId(leagueId, participant.id()));
        String publicGame = schedule("PUBLIC", 0);
        String privateGame = schedule("PRIVATE", 1);
        List<String> all = List.of(publicGame, privateGame);
        Account owner = account("season-games-owner");
        all.forEach(gameId -> change(
                creator, "transferGameOwnership(input: { gameId: %s, userId: %d })".formatted(gameId, owner.id())));
        HttpGraphQlTester reader = readerFor(viewer, participant, owner, all);

        List<String> listed = page(reader, "first: 10").ids();
        List<String> opened =
                all.stream().filter(gameId -> canOpen(reader, gameId)).toList();

        assertThat(listed.equals(opened)).as("the list equals game(id)").isTrue();
        assertThat(opened.equals(viewer.readsPrivateGames ? all : List.of(publicGame)))
                .as("the games the policy lets the viewer open")
                .isTrue();
    }

    @Test
    void joiningByInvitation_isNoChoiceForALeagueGame() {
        String scheduled =
                "createScheduledGame(input: { seasonId: %s, homeTeamId: %s, awayTeamId: %s, localStart: \"%s\", visibility: %%s })"
                        .formatted(seasonId, homeId, awayId, LeagueTestFixtures.newYorkClockTime(FIRST_START));
        String gameId = schedule("PRIVATE", 0);
        String updated = "updateGame(input: { id: %s, visibility: %%s })".formatted(gameId);

        assertThat(mutationTypename(creator, scheduled.formatted("PROTECTED"))).isEqualTo("InvalidScheduleInputError");
        assertThat(mutationTypename(creator, updated.formatted("PROTECTED"))).isEqualTo("InputError");
        assertThat(page(creator.tester(), "first: 10").ids()).containsExactly(gameId);

        change(creator, scheduled.formatted("PUBLIC"));
        change(creator, updated.formatted("PUBLIC"));
    }

    @Test
    void aGameOfOneLeague_isNotFoundThroughAnother() {
        String gameId = schedule("PUBLIC", 0);
        String otherLeagueId = leagues.createLeague(organizationId, "Other", "PUBLIC");

        assertThat(seasonIn(otherLeagueId, seasonId)).isEqualTo(seasonIn(otherLeagueId, "999999999"));
        assertThat(seasonIn(leagueId, seasonId)).isNotEqualTo(seasonIn(leagueId, "999999999"));
        assertThat(http("GET", CalendarFeedUrls.leagueFeedPath(creator.tester(), otherLeagueId))
                        .body())
                .doesNotContain("/game/");
        assertThat(http("GET", CalendarFeedUrls.leagueFeedPath(creator.tester(), leagueId))
                        .body())
                .contains("/game/" + gameId + "\r\n");
    }

    private Object seasonIn(String throughLeagueId, String askedSeasonId) {
        return field(
                graphQlTester
                        .document(
                                "query { league(idOrSlug: \"%s\") { season(id: %s) { games(first: 10) { edges { node { id } } } } } }"
                                        .formatted(throughLeagueId, askedSeasonId))
                        .execute()
                        .returnResponse()
                        .toMap(),
                "league");
    }

    @ParameterizedTest
    @ValueSource(strings = {"SCHEDULED_AT_ASC", "SCHEDULED_AT_DESC", "CREATED_AT_DESC"})
    void privateGamesInBetween_leaveEveryPageFull_withoutAGapOrARepeat(String sort) {
        Map<String, Instant> startsInCreationOrder = new LinkedHashMap<>();
        String thirdId = leagues.createTeam(seasonId, "Third");
        for (int pair = 0; pair < 5; pair++) {
            schedule("PRIVATE", pair / 2);
            leagues.scheduleGame(seasonId, awayId, thirdId, "PUBLIC", startOn(pair / 2));
            startsInCreationOrder.put(schedule("PUBLIC", pair / 2), startOn(pair / 2));
            schedule("PRIVATE", pair / 2);
        }
        List<String> readable = new ArrayList<>(startsInCreationOrder.keySet());
        if (sort.startsWith("SCHEDULED_AT")) {
            readable.sort(Comparator.<String, Instant>comparing(startsInCreationOrder::get)
                    .thenComparingLong(Long::parseLong));
        }
        if (sort.endsWith("DESC")) {
            readable = readable.reversed();
        }
        HttpGraphQlTester stranger = account("season-games-stranger").tester();
        String sorted = "filter: { statuses: [SCHEDULED], startAfter: \"%s\", leagueTeamId: %s }, sort: %s"
                .formatted(FIRST_START, homeId, sort);

        Page first = page(stranger, sorted + ", first: 2");
        Page second = page(stranger, sorted + ", first: 2, after: \"%s\"".formatted(first.endCursor()));
        Page third = page(stranger, sorted + ", first: 2, after: \"%s\"".formatted(second.endCursor()));
        Page backwards = page(stranger, sorted + ", last: 2, before: \"%s\"".formatted(third.startCursor()));

        assertThat(first.ids().equals(readable.subList(0, 2))).as("first page").isTrue();
        assertThat(second.ids().equals(readable.subList(2, 4)))
                .as("second page")
                .isTrue();
        assertThat(third.ids().equals(readable.subList(4, 5))).as("third page").isTrue();
        assertThat(backwards.ids().equals(second.ids()))
                .as("back to the second")
                .isTrue();
        assertThat(List.of(first.hasNextPage(), second.hasNextPage(), third.hasNextPage()))
                .containsExactly(true, true, false);
    }

    @Test
    void aCursorOfAnotherOrder_isRefused() {
        schedule("PUBLIC", 0);
        String cursor =
                page(creator.tester(), "sort: SCHEDULED_AT_ASC, first: 1").endCursor();

        assertThat(errorClassifications(
                        creator,
                        "query { league(idOrSlug: \"%s\") { season(id: %s) { games(sort: CREATED_AT_DESC, first: 1, after: \"%s\") { edges { node { id } } } } } }"
                                .formatted(leagueId, seasonId, cursor)))
                .containsExactly("BAD_REQUEST");
    }

    @Test
    void aGameStartedBeforeItsPlannedDay_keepsItsPlaceInTheSchedule() {
        String first = schedule("PUBLIC", 0);
        String second = schedule("PUBLIC", 1);
        String startedEarly = schedule("PUBLIC", 2);

        change(
                creator,
                "startGame(input: { id: %s, startedAt: \"%s\" })"
                        .formatted(startedEarly, FIRST_START.minus(4, ChronoUnit.DAYS)));

        assertThat(page(creator.tester(), "sort: SCHEDULED_AT_ASC, first: 10").ids())
                .containsExactly(first, second, startedEarly);
        assertThat(page(creator.tester(), "sort: SCHEDULED_AT_DESC, first: 10").ids())
                .containsExactly(startedEarly, second, first);
    }

    @Test
    void aStatusNoReadableGameHas_isAnEmptyLastPage() {
        schedule("PUBLIC", 0);
        String privateGame = schedule("PRIVATE", 1);
        change(creator, "startGame(input: { id: %s })".formatted(privateGame));

        String inProgress = "filter: { statuses: [IN_PROGRESS] }, first: 1";

        Page page = page(account("season-games-stranger").tester(), inProgress);

        assertThat(page.ids().isEmpty()).isTrue();
        assertThat(page.hasNextPage()).isFalse();
        assertThat(page(creator.tester(), inProgress).ids().equals(List.of(privateGame)))
                .isTrue();
    }

    @Test
    void severalStatuses_listTheGamesInAnyOfThem_andNoStatusListsAll() {
        String planned = schedule("PUBLIC", 0);
        String started = schedule("PUBLIC", 1);
        String cancelled = schedule("PUBLIC", 2);
        change(creator, "startGame(input: { id: %s })".formatted(started));
        change(creator, "cancelGame(input: { gameId: %s })".formatted(cancelled));

        assertThat(filtered("statuses: [CANCELLED, IN_PROGRESS]")).containsExactly(started, cancelled);
        assertThat(filtered("statuses: [SCHEDULED]")).containsExactly(planned);
        assertThat(filtered("statuses: []")).containsExactly(planned, started, cancelled);
        assertThat(filtered("statuses: null")).containsExactly(planned, started, cancelled);
        assertThat(filtered("")).containsExactly(planned, started, cancelled);
    }

    @Test
    void theDates_goByThePlannedStart_andIncludeTheMomentsThemselves() {
        String first = schedule("PUBLIC", 0);
        String second = schedule("PUBLIC", 1);
        String third = schedule("PUBLIC", 2);
        change(
                creator,
                "startGame(input: { id: %s, startedAt: \"%s\" })"
                        .formatted(third, FIRST_START.minus(4, ChronoUnit.DAYS)));

        assertThat(filtered("startAfter: \"%s\"".formatted(startOn(1)))).containsExactly(second, third);
        assertThat(filtered("startAfter: \"%s\"".formatted(startOn(1).plusSeconds(1))))
                .containsExactly(third);
        assertThat(filtered("startBefore: \"%s\"".formatted(startOn(1)))).containsExactly(first, second);
        assertThat(filtered("startBefore: \"%s\"".formatted(startOn(1).minusSeconds(1))))
                .containsExactly(first);
        assertThat(filtered("startAfter: \"%s\", startBefore: \"%s\"".formatted(startOn(1), startOn(1))))
                .containsExactly(second);
    }

    @Test
    void aTeam_listsItsGamesOnEitherSide_withoutThoseTheViewerCannotOpen() {
        String thirdId = leagues.createTeam(seasonId, "Third");
        String atHome = leagues.scheduleGame(seasonId, homeId, awayId, "PUBLIC", startOn(0));
        String away = leagues.scheduleGame(seasonId, thirdId, homeId, "PUBLIC", startOn(1));
        String hidden = leagues.scheduleGame(seasonId, homeId, thirdId, "PRIVATE", startOn(2));
        leagues.scheduleGame(seasonId, thirdId, awayId, "PUBLIC", startOn(3));
        String ofHome = "filter: { leagueTeamId: %s }, first: 10".formatted(homeId);

        assertThat(page(graphQlTester, ofHome).ids()).containsExactly(atHome, away);
        assertThat(page(creator.tester(), ofHome).ids()).containsExactly(atHome, away, hidden);
    }

    @Test
    void aTeamOfAnotherSeason_hasNoGamesHere_likeATeamThatDoesNotExist() {
        String otherSeasonId = leagues.createSeason(leagueId, "Other");
        String otherHomeId = leagues.createTeam(otherSeasonId, "Home");
        leagues.scheduleGame(
                otherSeasonId, otherHomeId, leagues.createTeam(otherSeasonId, "Away"), "PUBLIC", startOn(0));
        String game = schedule("PUBLIC", 0);

        assertThat(filtered("leagueTeamId: " + otherHomeId)).isEmpty();
        assertThat(filtered("leagueTeamId: 999999999")).isEmpty();
        assertThat(filtered("leagueTeamId: " + homeId)).containsExactly(game);
    }

    @Test
    void aTeamsGames_takeAsManyReadsForOneAsForSeveral() {
        schedule("PUBLIC", 0);
        long forOne = readsOfTheHomeTeamsGames(1);
        schedule("PUBLIC", 1);
        schedule("PUBLIC", 2);

        assertThat(readsOfTheHomeTeamsGames(3)).isEqualTo(forOne);
    }

    private long readsOfTheHomeTeamsGames(int expected) {
        return StatementCounter.preparedStatements(
                        () -> assertThat(filtered("leagueTeamId: " + homeId)).hasSize(expected))
                .count();
    }

    private List<String> filtered(String filter) {
        return page(creator.tester(), "filter: { %s }, first: 10".formatted(filter))
                .ids();
    }

    @Test
    void aGamesTeams_areTheSameAsWhenItIsOpened() {
        String gameId = schedule("PUBLIC", 0);
        String teams = RosterQueries.TEAM_NAMES;

        List<Map<String, Object>> listed = graphQlTester
                .document(
                        "query { league(idOrSlug: \"%s\") { season(id: %s) { games(first: 5) { edges { node { %s } } } } } }"
                                .formatted(leagueId, seasonId, teams))
                .execute()
                .path("league.season.games.edges[*].node.sides[*]")
                .entityList(MAP)
                .get();
        List<Map<String, Object>> opened = graphQlTester
                .document("query { game(id: %s) { %s } }".formatted(gameId, teams))
                .execute()
                .path("game.sides[*]")
                .entityList(MAP)
                .get();

        assertThat(listed.stream().map(team -> team.get("name"))).containsExactlyInAnyOrder("Home", "Away");
        assertThat(listed.equals(opened)).isTrue();
    }

    @Test
    void aPrivateGame_countsInTheStandings_forAVisitorWhoCannotOpenIt() {
        String privateGame = schedule("PRIVATE", 0);
        change(
                creator,
                "forfeitGame(input: { gameId: %s, winnerSideId: %s })"
                        .formatted(privateGame, leagues.sideId(privateGame, "Home")));

        assertThat(canOpen(graphQlTester, privateGame)).isFalse();
        graphQlTester
                .document(
                        "query { league(idOrSlug: \"%s\") { season(id: %s) { standings { team { name } wins losses } } } }"
                                .formatted(leagueId, seasonId))
                .execute()
                .path("league.season.standings")
                .entityList(MAP)
                .containsExactly(
                        Map.of("team", Map.of("name", "Home"), "wins", 1, "losses", 0),
                        Map.of("team", Map.of("name", "Away"), "wins", 0, "losses", 1));
    }

    private HttpGraphQlTester readerFor(Viewer viewer, Account participant, Account owner, List<String> gameIds) {
        if (viewer == Viewer.VISITOR) {
            return graphQlTester;
        }
        if (viewer == Viewer.PARTICIPANT) {
            return participant.tester();
        }
        if (viewer == Viewer.GAME_OWNER) {
            return owner.tester();
        }
        Account reader = account("season-games-reader");
        switch (viewer) {
            case BLOCKED_BY_THE_OWNER -> block(owner, reader);
            case LEAGUE_MEMBER -> leagues.addMember(leagueId, reader.tester(), reader.id());
            case LEAGUE_ADMIN -> {
                leagues.addMember(leagueId, reader.tester(), reader.id());
                leagues.changeRole(leagueId, reader.id(), "ADMIN");
            }
            case ORGANIZATION_ADMIN -> leagues.addOrgAdmin(organizationId, reader.tester(), reader.id());
            case GAME_EDITOR ->
                gameIds.forEach(gameId -> change(
                        owner, "addGameEditor(input: { gameId: %s, userId: %d })".formatted(gameId, reader.id())));
            case PENDING_INVITEE -> gameIds.forEach(gameId -> invite(owner, reader, gameId));
            case ACCEPTED_INVITEE ->
                gameIds.forEach(gameId -> change(
                        reader,
                        "acceptGameInvitation(input: { invitationId: %s })".formatted(invite(owner, reader, gameId))));
            default -> {}
        }
        return reader.tester();
    }

    private static void change(Account caller, String call) {
        assertThat(mutationTypename(caller, call)).endsWith("Response");
    }

    private static String invite(Account owner, Account invitee, String gameId) {
        Map<String, Object> sent = mutation(
                owner,
                "sendGameInvitations(input: { gameId: %s, userIds: [%d] })".formatted(gameId, invitee.id()),
                "... on SendGameInvitationsResponse { invitations { id } }");
        return (String) map(((List<?>) sent.get("invitations")).getFirst()).get("id");
    }

    private String schedule(String visibility, int day) {
        return leagues.scheduleGame(seasonId, homeId, awayId, visibility, startOn(day));
    }

    private static Instant startOn(int day) {
        return FIRST_START.plus(day, ChronoUnit.DAYS);
    }

    private static boolean canOpen(HttpGraphQlTester reader, String gameId) {
        Map<String, Object> body = reader.document("query { game(id: %s) { id } }".formatted(gameId))
                .execute()
                .returnResponse()
                .toMap();
        Map<String, Object> data = map(body.get("data"));
        return data != null && data.get("game") != null;
    }

    private Page page(HttpGraphQlTester reader, String arguments) {
        Map<String, Object> games = reader.document("""
                        query { league(idOrSlug: "%s") { season(id: %s) { games(%s) {
                          edges { node { id } }
                          pageInfo { startCursor endCursor hasNextPage }
                        } } } }
                        """.formatted(leagueId, seasonId, arguments))
                .execute()
                .path("league.season.games")
                .entity(MAP)
                .get();
        List<String> ids = ((List<?>) games.get("edges"))
                .stream()
                        .map(edge -> (String) map(map(edge).get("node")).get("id"))
                        .toList();
        Map<String, Object> pageInfo = map(games.get("pageInfo"));
        return new Page(ids, (String) pageInfo.get("startCursor"), (String) pageInfo.get("endCursor"), (Boolean)
                pageInfo.get("hasNextPage"));
    }

    private record Page(List<String> ids, String startCursor, String endCursor, boolean hasNextPage) {}
}
