package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.dto.event.GameChangedEvent;
import com.wilton.playground.core.service.dto.event.GameSubscriptionEvent;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import reactor.core.Disposable;

class BlockedUsersOnSharedGamesIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String USER = "id username displayName profilePicture { __typename }";
    private static final String SIDES = RosterQueries.athletes(USER);
    private static final String GAME_PAGE = "query { game(id: %s) { id " + SIDES + " } }";
    private static final String MY_GAMES =
            "query { games(input: { myGames: true }, first: 20) { edges { node { id " + SIDES + " } } } }";
    private static final String DISCOVER =
            "query { games(input: {}, first: 20) { edges { node { id " + SIDES + " } } } }";
    private static final String FEED =
            "query { followingActivityFeed(first: 20) { edges { node { id " + SIDES + " } } } }";
    private static final String SIDE = "side { athletes { id person { name user { id } } } }";
    private static final String ADDED = RosterMutations.ATHLETE_ADDED;

    private record Outcome(Map<String, Object> data, List<Map<String, Object>> errors) {}

    @Autowired
    private GameEventPublisher gameEventPublisher;

    private Account owner;
    private Account viewer;
    private Account member;

    @BeforeEach
    void provisionAccounts() {
        owner = account("bur-owner");
        viewer = account("bur-viewer");
        member = account("bur-member");
    }

    @Test
    void viewerBlocksRosterMember_viewerReadsGame_gameReturnedWithoutError() {
        String gameId = teamGame();
        block(viewer, member);

        assertOnlyNameless(gamePage(viewer, gameId), "Away");
    }

    @Test
    void rosterMemberBlocksViewer_viewerReadsGame_gameReturnedWithoutError() {
        String gameId = teamGame();
        block(member, viewer);

        assertOnlyNameless(gamePage(viewer, gameId), "Away");
    }

    @Test
    void viewerBlocksRosterMember_myGames_listsTheGameWithoutError() {
        String gameId = teamGame();
        block(viewer, member);

        assertOnlyNameless(listedGame(viewer, MY_GAMES, "games", gameId), "Away");
    }

    @Test
    void viewerBlocksRosterMember_followingActivityFeed_listsTheGameWithoutError() {
        String gameId = teamGame();
        block(viewer, member);

        assertOnlyNameless(listedGame(viewer, FEED, "followingActivityFeed", gameId), "Away");
    }

    @Test
    void rosterMemberBlocksViewer_discover_listsAPublicGameTheViewerIsNotInWithoutError() {
        Account bystander = account("bur-bystander");
        String gameId = teamGame(new HashMap<>(), bystander, member);
        block(member, viewer);

        assertOnlyNameless(listedGame(viewer, DISCOVER, "games", gameId), "Away");
    }

    @Test
    void rosterMemberBlocksOwner_ownerReadsOwnGame_gameReturnedWithoutError() {
        String gameId = teamGame();
        block(member, owner);

        assertOnlyNameless(gamePage(owner, gameId), "Away");
    }

    @Test
    void viewerBlocksRosterMember_bystanderWithNoBlock_readsEverybody() {
        String gameId = teamGame();
        Account bystander = account("bur-bystander");
        block(viewer, member);

        assertEveryoneIsShown(gamePage(bystander, gameId));
    }

    @Test
    void noBlock_viewerReadsGameWithTheClientsSelection_readsEverybody() {
        String gameId = teamGame();

        assertEveryoneIsShown(gamePage(viewer, gameId));
    }

    @Test
    void anonymousReader_publicTeamGame_readsEverybody() {
        String gameId = teamGame();
        block(viewer, member);

        assertEveryoneIsShown(gamePage(graphQlTester, gameId));
    }

    @Test
    void viewerBlocksOneOfThree_teamListsThoseWithANameFirst() {
        Account first = account("bur-first");
        Account last = account("bur-last");
        String gameId = createPublicBasketballGameAndGetId(owner.tester());
        String homeId = addTeam(gameId, "Home", first);
        assertThat(mutationTypename(owner, rosters.addToTeam(homeId, member.id())))
                .isEqualTo(ADDED);
        assertThat(mutationTypename(owner, rosters.addToTeam(homeId, last.id())))
                .isEqualTo(ADDED);
        addTeam(gameId, "Away", viewer);
        block(viewer, member);

        assertThat(shownAccounts(athletesOfTeamNamed(gamePage(viewer, gameId), "Home")))
                .containsExactly(text(first), text(last), null);
    }

    @Test
    void accountInABlockWithTheViewer_selfJoinsTheirPublicGame_viewersGameStaysReadable() {
        Map<String, String> teams = new HashMap<>();
        String gameId = teamGame(teams);
        Account joiner = account("bur-joiner");
        block(joiner, viewer);
        assertThat(mutationTypename(joiner, rosters.addToTeam(teams.get("Away"), joiner.id())))
                .isEqualTo(ADDED);

        assertThat(shownAccounts(athletesOfTeamNamed(gamePage(viewer, gameId), "Away")))
                .containsExactly(text(member), null);
    }

    @Test
    void selfJoin_ontoATeamWithSomeoneInABlockWithTheJoiner_answersWithTheTeam() {
        Map<String, String> teams = new HashMap<>();
        teamGame(teams);
        Account joiner = account("bur-joiner");
        block(viewer, joiner);

        List<Map<String, Object>> team =
                athletesInTheAnswer(joiner, rosters.addToTeam(teams.get("Home"), joiner.id()), ADDED);

        assertThat(rosterOf(teams.get("Home")).contains(joiner.id()))
                .as("join written")
                .isTrue();
        assertThat(shownAccounts(team)).containsExactly(text(joiner), null);
    }

    @Test
    void viewerBlocksSinglesOpponent_opponentHasNoName() {
        String gameId = singlesGame();
        block(viewer, member);

        assertThat(shownAccounts(everybodyIn(gamePage(viewer, gameId)))).containsExactly(text(viewer), null);
    }

    @Test
    void singlesOpponentBlocksViewer_opponentHasNoName() {
        String gameId = singlesGame();
        block(member, viewer);

        assertThat(shownAccounts(everybodyIn(gamePage(viewer, gameId)))).containsExactly(text(viewer), null);
    }

    @Test
    void anonymousReader_publicSinglesGame_readsEverybody() {
        String gameId = singlesGame();
        block(viewer, member);

        assertThat(shownAccounts(everybodyIn(gamePage(graphQlTester, gameId))))
                .containsExactly(text(viewer), text(member));
    }

    @Test
    void leaverBlocksOwner_ownerReadsSelfRemovedUsers_gameReturnedWithoutError() {
        String gameId = loggedTeamGame();
        joinAndLeave(hoopersOf(gameId), member);
        block(member, owner);

        assertThat(selfRemovedUsers(gameId).isEmpty())
                .as("self-removed list empty")
                .isTrue();
    }

    @Test
    void ownerBlocksLeaver_leftOut_unblockedLeaverStillListed() {
        Account otherLeaver = account("bur-other-leaver");
        String gameId = loggedTeamGame();
        String hoopersId = hoopersOf(gameId);
        joinAndLeave(hoopersId, member);
        joinAndLeave(hoopersId, otherLeaver);
        block(owner, member);

        List<Map<String, Object>> leavers = selfRemovedUsers(gameId);

        assertThat(leavers.size()).as("self-removed count").isEqualTo(1);
        assertThat(text(otherLeaver).equals(leavers.getFirst().get("id")))
                .as("the unblocked leaver is listed")
                .isTrue();
    }

    @Test
    void viewerBlocksRecorder_viewerReadsRecordedBy_noError() {
        String gameId = loggedGameWithViewer();
        block(viewer, owner);

        assertRecordedByNull(gameId);
    }

    @Test
    void recorderBlocksViewer_recordedByIsNull() {
        String gameId = loggedGameWithViewer();
        block(owner, viewer);

        assertRecordedByNull(gameId);
    }

    @Test
    void addAthlete_answersWithoutTheNameOfSomeoneInABlock() {
        Account added = account("bur-added");
        String homeId = addTeam(createPublicBasketballGameAndGetId(owner.tester()), "Home", member);
        block(member, owner);

        List<Map<String, Object>> team = athletesInTheAnswer(owner, rosters.addToTeam(homeId, added.id()), ADDED);

        assertThat(shownAccounts(team)).containsExactly(text(added), null);
    }

    @Test
    void refreshSideFromTeam_leagueAdminWithARosteredBlocker_responseHidesThem() {
        LeagueTestFixtures leagues = new LeagueTestFixtures(owner.tester());
        String leagueId = leagues.createLeague(leagues.createOrganization("Blocked Org"), "Blocked League", "PUBLIC");
        String seasonId = leagues.createSeason(leagueId);
        String homeTeamId = leagues.createTeam(seasonId, "Home");
        String awayTeamId = leagues.createTeam(seasonId, "Away");
        for (Account player : List.of(viewer, member)) {
            leagues.addMember(leagueId, player.tester(), player.id());
            leagues.addPlayerToTeam(homeTeamId, leagues.leaguePlayerId(leagueId, player.id()));
        }
        String gameId = leagues.scheduleGame(leagueId, seasonId, homeTeamId, awayTeamId, "PUBLIC");
        String homeId = leagues.teamInstanceId(gameId, "Home");
        block(member, owner);

        List<Map<String, Object>> team =
                athletesInTheAnswer(owner, RosterMutations.refreshSide(homeId), "RefreshSideResponse");

        assertThat(shownAccounts(team)).containsExactly(text(viewer), null);
    }

    @Test
    void someoneWhoJoinedThenBlockedTheOwner_isTakenOffByTheOwner() {
        String gameId = createPublicBasketballGameAndGetId(owner.tester());
        String awayId = addTeam(gameId, "Away", viewer);
        assertThat(mutationTypename(member, rosters.addToTeam(awayId, member.id())))
                .isEqualTo(ADDED);
        block(member, owner);
        String athleteId = namelessAthlete(owner, gameId, "Away");
        List<GameSubscriptionEvent> events = new CopyOnWriteArrayList<>();
        Disposable subscription = gameEventPublisher
                .subscribe(Long.parseLong(gameId), viewer.id())
                .subscribe(events::add);

        try {
            assertThat(mutationTypename(owner, RosterMutations.removeAthletes(gameId, athleteId)))
                    .isEqualTo(RosterMutations.ATHLETES_REMOVED);

            assertThat(rosterOf(awayId).equals(List.of(viewer.id())))
                    .as("only the member is gone")
                    .isTrue();
            Awaitility.await()
                    .atMost(Duration.ofSeconds(5))
                    .until(() -> events.stream().anyMatch(GameChangedEvent.class::isInstance));
        } finally {
            subscription.dispose();
        }
    }

    private static List<Map<String, Object>> athletesInTheAnswer(Account caller, String call, String responseType) {
        Outcome outcome = read(
                caller.tester(), "mutation { %s { __typename ... on %s { %s } } }".formatted(call, responseType, SIDE));
        assertNoErrors(outcome);
        Map<String, Object> payload = map(outcome.data().get(call.substring(0, call.indexOf('('))));
        assertThat(payload.get("__typename")).isEqualTo(responseType);
        return listOf(map(payload.get("side")).get("athletes"));
    }

    private static List<Map<String, Object>> everybodyIn(Map<String, Object> game) {
        return listOf(game.get("sides")).stream()
                .flatMap(side -> listOf(side.get("athletes")).stream())
                .toList();
    }

    /** The account id of each athlete, or null for one who has neither a name nor an account for the reader. */
    private static List<Object> shownAccounts(List<Map<String, Object>> athletes) {
        return athletes.stream()
                .map(athlete -> map(athlete.get("person")))
                .map(person ->
                        isNameless(person) ? null : map(person.get("user")).get("id"))
                .toList();
    }

    private static String text(Account account) {
        return account.id().toString();
    }

    private String singlesGame() {
        String gameId = createTennisSinglesGameAndGetId(owner.tester());
        for (Account player : List.of(viewer, member)) {
            assertThat(mutationTypename(owner, RosterMutations.addToSingles(gameId, player.id())))
                    .isEqualTo(ADDED);
        }
        return gameId;
    }

    private void joinAndLeave(String teamId, Account leaver) {
        assertThat(mutationTypename(owner, rosters.addToTeam(teamId, leaver.id())))
                .isEqualTo(ADDED);
        assertThat(mutationTypename(leaver, rosters.takeOff(teamId, leaver.id())))
                .isEqualTo(RosterMutations.ATHLETES_REMOVED);
    }

    private List<Map<String, Object>> selfRemovedUsers(String gameId) {
        Map<String, Object> game = gameIn(
                read(owner.tester(), "query { game(id: %s) { id selfRemovedUsers { %s } } }".formatted(gameId, USER)));
        return listOf(game.get("selfRemovedUsers"));
    }

    private void assertRecordedByNull(String gameId) {
        Map<String, Object> game = gameIn(read(
                viewer.tester(),
                "query { game(id: %s) { id recording { recordedAt recordedBy { %s } } } }".formatted(gameId, USER)));
        Map<String, Object> recording = map(game.get("recording"));
        assertThat(recording != null).as("recording returned").isTrue();
        assertThat(recording.get("recordedAt") != null)
                .as("recordedAt returned")
                .isTrue();
        assertThat(recording.containsKey("recordedBy") && recording.get("recordedBy") == null)
                .as("recordedBy null")
                .isTrue();
    }

    private String loggedGameWithViewer() {
        String gameId = loggedTeamGame();
        assertThat(mutationTypename(owner, rosters.addToTeam(hoopersOf(gameId), viewer.id())))
                .isEqualTo(ADDED);
        return gameId;
    }

    private String loggedTeamGame() {
        return loggedPublic(owner, BASKETBALL, named("Hoopers", me()), named("Rivals", guest("Ann")));
    }

    private String hoopersOf(String gameId) {
        return new LeagueTestFixtures(owner.tester()).teamInstanceId(gameId, "Hoopers");
    }

    private String teamGame() {
        return teamGame(new HashMap<>());
    }

    private String teamGame(Map<String, String> teamIdsByName) {
        return teamGame(teamIdsByName, viewer, member);
    }

    private String teamGame(Map<String, String> teamIdsByName, Account home, Account away) {
        String gameId = createPublicBasketballGameAndGetId(owner.tester());
        teamIdsByName.put("Home", addTeam(gameId, "Home", home));
        teamIdsByName.put("Away", addTeam(gameId, "Away", away));
        return gameId;
    }

    private String addTeam(String gameId, String name, Account player) {
        return RosterMutations.sideFrom(owner.tester(), RosterMutations.addSide(gameId, name, player.id()));
    }

    private static Map<String, Object> gamePage(Account reader, String gameId) {
        return gamePage(reader.tester(), gameId);
    }

    private static Map<String, Object> gamePage(HttpGraphQlTester reader, String gameId) {
        return gameIn(read(reader, GAME_PAGE.formatted(gameId)));
    }

    private static Map<String, Object> gameIn(Outcome outcome) {
        assertNoErrors(outcome);
        Map<String, Object> game = map(outcome.data().get("game"));
        assertThat(game != null).as("game returned").isTrue();
        return game;
    }

    private static Map<String, Object> listedGame(Account reader, String list, String name, String gameId) {
        Outcome outcome = read(reader.tester(), list);
        assertNoErrors(outcome);
        List<Map<String, Object>> found = listOf(map(outcome.data().get(name)).get("edges")).stream()
                .map(edge -> map(edge.get("node")))
                .filter(game -> gameId.equals(game.get("id")))
                .toList();
        assertThat(found.size()).as("game listed").isEqualTo(1);
        return found.getFirst();
    }

    @SuppressWarnings("unchecked")
    private static Outcome read(HttpGraphQlTester reader, String document) {
        Map<String, Object> response =
                reader.document(document).execute().returnResponse().toMap();
        List<Map<String, Object>> errors = (List<Map<String, Object>>) response.get("errors");
        return new Outcome(map(response.get("data")), errors != null ? errors : List.of());
    }

    private static void assertNoErrors(Outcome outcome) {
        List<String> described = outcome.errors().stream()
                .map(BlockedUsersOnSharedGamesIntegrationTest::describe)
                .toList();
        assertThat(described).as("errors").isEmpty();
    }

    private static String describe(Map<String, Object> error) {
        List<?> path = (List<?>) error.get("path");
        Map<String, Object> extensions = map(error.get("extensions"));
        Object classification = extensions != null ? extensions.get("classification") : null;
        String pathText =
                path == null ? "(no path)" : path.stream().map(String::valueOf).collect(Collectors.joining("/"));
        return "path=" + pathText + " classification=" + classification;
    }

    private void assertOnlyNameless(Map<String, Object> game, String teamName) {
        assertThat(shownAccounts(athletesOfTeamNamed(game, teamName)))
                .as("the member in a block has no name and no account")
                .containsExactly((Object) null);
    }

    private void assertEveryoneIsShown(Map<String, Object> game) {
        assertThat(shownAccounts(everybodyIn(game))).containsExactly(text(viewer), text(member));
    }
}
