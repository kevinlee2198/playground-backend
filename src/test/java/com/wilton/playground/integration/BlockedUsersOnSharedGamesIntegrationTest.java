package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.dto.event.GameSubscriptionEvent;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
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
    private static final String PARTICIPANTS = """
            participants(first: 50) {
              edges {
                node {
                  __typename
                  ... on TeamInstance {
                    id
                    name
                    roster { __typename ... on User { %1$s } ... on HiddenUser { id } }
                    guests { id displayName }
                  }
                  ... on IndividualParticipant {
                    id
                    participant {
                      __typename
                      ... on User { %1$s }
                      ... on GuestParticipant { id displayName }
                      ... on HiddenUser { id }
                    }
                  }
                }
              }
            }
            """.formatted(USER);
    private static final String GAME_PAGE = "query { game(id: %s) { id " + PARTICIPANTS + " } }";
    private static final String MY_GAMES =
            "query { games(input: { myGames: true }, first: 20) { edges { node { id " + PARTICIPANTS + " } } } }";
    private static final String FEED =
            "query { followingActivityFeed(first: 20) { edges { node { id " + PARTICIPANTS + " } } } }";
    private static final String ROSTER_IDS = """
            participants(first: 50) { edges { node {
              ... on TeamInstance { id name roster { __typename ... on User { id } ... on HiddenUser { id } } }
            } } }
            """;
    private static final String ROSTER_IDS_PAGE = "query { game(id: %s) { id " + ROSTER_IDS + " } }";
    private static final String MY_GAMES_ROSTER_IDS =
            "query { games(input: { myGames: true }, first: 20) { edges { node { id " + ROSTER_IDS + " } } } }";
    private static final String TEAM_ROSTER =
            "id name roster { __typename ... on User { id } ... on HiddenUser { id } }";
    private static final String ADDED = "AddUserToTeamInstanceResponse";
    private static final String HANDLE_PATTERN = "[A-Za-z0-9_-]{22}";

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

        Outcome outcome = read(viewer, GAME_PAGE.formatted(gameId));

        assertNoErrors(outcome);
        assertThat(field(outcome, "game") != null).as("game returned").isTrue();
        assertHiddenLast(game(outcome), "Away", member);
    }

    @Test
    void rosterMemberBlocksViewer_viewerReadsGame_gameReturnedWithoutError() {
        String gameId = teamGame();
        block(member, viewer);

        Outcome outcome = read(viewer, GAME_PAGE.formatted(gameId));

        assertNoErrors(outcome);
        assertThat(field(outcome, "game") != null).as("game returned").isTrue();
        assertHiddenLast(game(outcome), "Away", member);
    }

    @Test
    void viewerBlocksRosterMember_myGames_listsTheGameWithoutError() {
        String gameId = teamGame();
        block(viewer, member);

        Outcome outcome = read(viewer, MY_GAMES);

        assertNoErrors(outcome);
        Map<String, Object> listed = listedGame(outcome, "games", gameId);
        assertThat(listed != null).as("game listed").isTrue();
        assertHiddenLast(listed, "Away", member);
    }

    @Test
    void viewerBlocksRosterMember_followingActivityFeed_listsTheGameWithoutError() {
        String gameId = teamGame();
        block(viewer, member);

        Outcome outcome = read(viewer, FEED);

        assertNoErrors(outcome);
        Map<String, Object> listed = listedGame(outcome, "followingActivityFeed", gameId);
        assertThat(listed != null).as("game listed").isTrue();
        assertHiddenLast(listed, "Away", member);
    }

    @Test
    void rosterMemberBlocksViewer_discover_listsAPublicGameTheViewerIsNotInWithoutError() {
        Account bystander = account("bur-bystander");
        String gameId = teamGame(new HashMap<>(), bystander, member);
        block(member, viewer);

        Outcome outcome =
                read(viewer, "query { games(input: {}, first: 20) { edges { node { id " + PARTICIPANTS + " } } } }");

        assertNoErrors(outcome);
        Map<String, Object> listed = listedGame(outcome, "games", gameId);
        assertThat(listed != null).as("game listed").isTrue();
        assertHiddenLast(listed, "Away", member);
    }

    @Test
    void rosterMemberBlocksOwner_ownerReadsOwnGame_gameReturnedWithoutError() {
        String gameId = teamGame();
        block(member, owner);

        Outcome outcome = read(owner, GAME_PAGE.formatted(gameId));

        assertNoErrors(outcome);
        assertThat(field(outcome, "game") != null).as("game returned").isTrue();
        assertHiddenLast(game(outcome), "Away", member);
    }

    @Test
    void viewerBlocksRosterMember_bystanderWithNoBlock_readsGameWithoutError() {
        String gameId = teamGame();
        Account bystander = account("bur-bystander");
        block(viewer, member);

        Outcome outcome = read(bystander, GAME_PAGE.formatted(gameId));

        assertNoErrors(outcome);
        assertThat(field(outcome, "game") != null).as("game returned").isTrue();
        assertEveryoneIsAUser(game(outcome));
    }

    @Test
    void noBlock_viewerReadsGameWithTheClientsSelection_gameReturnedWithoutError() {
        String gameId = teamGame();

        Outcome outcome = read(viewer, GAME_PAGE.formatted(gameId));

        assertNoErrors(outcome);
        assertThat(field(outcome, "game") != null).as("game returned").isTrue();
        assertEveryoneIsAUser(game(outcome));
    }

    @Test
    void viewerBlocksRosterMember_hiddenEntryCarriesNoAccountId() {
        String gameId = teamGame();
        block(viewer, member);

        Outcome outcome = read(viewer, ROSTER_IDS_PAGE.formatted(gameId));

        assertNoErrors(outcome);
        List<Map<String, Object>> away = rosterOfTeamNamed(game(outcome), "Away");
        assertThat(typenames(away)).as("roster types").containsExactly("HiddenUser");
        assertThat(member.id().toString().equals(away.getFirst().get("id")))
                .as("hidden entry carries the account id")
                .isFalse();
    }

    @Test
    void viewerBlocksOneOfThree_rosterListsVisibleThenHidden() {
        Account first = account("bur-first");
        Account last = account("bur-last");
        String gameId = createPublicBasketballGameAndGetId(owner.tester());
        String homeId = addTeam(gameId, "Home", first);
        assertThat(mutationTypename(owner, addUserCall(homeId, member))).isEqualTo(ADDED);
        assertThat(mutationTypename(owner, addUserCall(homeId, last))).isEqualTo(ADDED);
        addTeam(gameId, "Away", viewer);
        block(viewer, member);

        Outcome outcome = read(viewer, ROSTER_IDS_PAGE.formatted(gameId));

        assertNoErrors(outcome);
        assertThat(typenames(rosterOfTeamNamed(game(outcome), "Home")))
                .as("roster types")
                .containsExactly("User", "User", "HiddenUser");
    }

    @Test
    void handle_stableOnOneGame_differsOnAnotherGameAndForAnotherViewer() {
        String gameId = teamGame();
        String otherGameId = teamGame();
        Account otherViewer = account("bur-other-viewer");
        block(viewer, member);
        block(member, otherViewer);

        String handle = hiddenId(game(read(viewer, ROSTER_IDS_PAGE.formatted(gameId))));
        String secondRead = hiddenId(game(read(viewer, ROSTER_IDS_PAGE.formatted(gameId))));
        String inMyGames = hiddenId(listedGame(read(viewer, MY_GAMES_ROSTER_IDS), "games", gameId));
        String onOtherGame = hiddenId(game(read(viewer, ROSTER_IDS_PAGE.formatted(otherGameId))));
        String forOtherViewer = hiddenId(game(read(otherViewer, ROSTER_IDS_PAGE.formatted(gameId))));

        assertThat(handle.matches(HANDLE_PATTERN))
                .as("handle is 22 base64url characters")
                .isTrue();
        assertThat(handle.equals(member.id().toString()))
                .as("handle is the account id")
                .isFalse();
        assertThat(handle.equals(secondRead)).as("same handle on a second read").isTrue();
        assertThat(handle.equals(inMyGames)).as("same handle in games(myGames)").isTrue();
        assertThat(handle.equals(onOtherGame)).as("same handle on another game").isFalse();
        assertThat(handle.equals(forOtherViewer))
                .as("same handle for another viewer")
                .isFalse();
    }

    @Test
    void anonymousReader_publicTeamGame_everyoneIsAUser() {
        String gameId = teamGame();
        block(viewer, member);

        Outcome outcome = read(graphQlTester, GAME_PAGE.formatted(gameId));

        assertNoErrors(outcome);
        assertThat(field(outcome, "game") != null).as("game returned").isTrue();
        assertEveryoneIsAUser(game(outcome));
    }

    @Test
    void accountInABlockWithTheViewer_selfJoinsTheirPublicGame_viewersGameStaysReadable() {
        Map<String, String> teams = new HashMap<>();
        String gameId = teamGame(teams);
        Account joiner = account("bur-joiner");
        block(joiner, viewer);
        assertThat(mutationTypename(joiner, addUserCall(teams.get("Away"), joiner)))
                .isEqualTo(ADDED);

        Outcome outcome = read(viewer, GAME_PAGE.formatted(gameId));

        assertNoErrors(outcome);
        assertThat(field(outcome, "game") != null).as("game returned").isTrue();
        assertHiddenLast(game(outcome), "Away", joiner);
    }

    @Test
    void selfJoin_ontoATeamWithSomeoneInABlockWithTheJoiner_joinResponseCarriesTheTeam() {
        Map<String, String> teams = new HashMap<>();
        teamGame(teams);
        Account joiner = account("bur-joiner");
        block(viewer, joiner);

        Outcome outcome = read(joiner, """
                mutation {
                  %s {
                    __typename
                    ... on AddUserToTeamInstanceResponse {
                      teamInstance { id name roster { __typename ... on User { id displayName } } }
                    }
                  }
                }
                """.formatted(addUserCall(teams.get("Home"), joiner)));

        assertThat(rosterOf(teams.get("Home")).contains(joiner.id()))
                .as("join written")
                .isTrue();
        assertNoErrors(outcome);
        Map<String, Object> payload = map(field(outcome, "addUserToTeamInstance"));
        assertThat(payload.get("__typename")).isEqualTo(ADDED);
        List<Map<String, Object>> roster = rosterEntries(map(payload.get("teamInstance")));
        assertThat(typenames(roster)).as("roster types").containsExactly("User", "HiddenUser");
        assertThat(joiner.id().toString().equals(roster.getFirst().get("id")))
                .as("the joiner is the visible entry")
                .isTrue();
    }

    @Test
    void viewerBlocksSinglesOpponent_viewerReadsGame_opponentReturnedWithoutError() {
        String gameId = singlesGame();
        block(viewer, member);

        Outcome outcome = read(viewer, GAME_PAGE.formatted(gameId));

        assertThat(field(outcome, "game") != null).as("game returned").isTrue();
        assertNoErrors(outcome);
        assertOpponentHidden(game(outcome));
    }

    @Test
    void singlesOpponentBlocksViewer_participantIsHiddenUser() {
        String gameId = singlesGame();
        block(member, viewer);

        Outcome outcome = read(viewer, GAME_PAGE.formatted(gameId));

        assertNoErrors(outcome);
        assertOpponentHidden(game(outcome));
    }

    @Test
    void anonymousReader_publicSinglesGame_everyoneIsAUser() {
        String gameId = singlesGame();
        block(viewer, member);

        Outcome outcome = read(graphQlTester, GAME_PAGE.formatted(gameId));

        assertNoErrors(outcome);
        assertThat(typenames(sides(game(outcome)))).as("singles side types").containsExactly("User", "User");
    }

    @Test
    void viewerBlocksOwner_teamGuestAddedByOwner_viewerReadsGuestsAddedBy_gameReturnedWithoutError() {
        String gameId = teamGameWithOwnersGuest();
        block(viewer, owner);

        Outcome outcome = read(viewer, guestsAddedByQuery(gameId));

        assertNoErrors(outcome);
        assertThat(field(outcome, "game") != null).as("game returned").isTrue();
        assertGuestAddedByNull(game(outcome));
    }

    @Test
    void ownerBlocksViewer_guestAddedByIsNull() {
        String gameId = teamGameWithOwnersGuest();
        block(owner, viewer);

        Outcome outcome = read(viewer, guestsAddedByQuery(gameId));

        assertNoErrors(outcome);
        assertGuestAddedByNull(game(outcome));
    }

    @Test
    void ownGuests_addedByNeverHidden() {
        logTennisSingles(viewer, me(), guest("Sam"), false);
        block(viewer, owner);
        block(member, viewer);

        Outcome outcome =
                read(viewer, "query { me { guests(first: 10) { edges { node { id displayName addedBy { id } } } } } }");

        assertNoErrors(outcome);
        List<?> edges = (List<?>) map(map(field(outcome, "me")).get("guests")).get("edges");
        assertThat(edges.size()).as("own guests").isEqualTo(1);
        Map<String, Object> addedBy = map(map(map(edges.getFirst()).get("node")).get("addedBy"));
        assertThat(addedBy != null && viewer.id().toString().equals(addedBy.get("id")))
                .as("addedBy is the viewer")
                .isTrue();
    }

    @Test
    void leaverBlocksOwner_ownerReadsSelfRemovedUsers_gameReturnedWithoutError() {
        String gameId = loggedTeamGame();
        joinAndLeave(hoopersOf(gameId), member);
        block(member, owner);

        Outcome outcome = read(owner, selfRemovedUsersQuery(gameId));

        assertNoErrors(outcome);
        assertThat(field(outcome, "game") != null).as("game returned").isTrue();
        assertThat(selfRemovedUsers(outcome).isEmpty())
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

        Outcome outcome = read(owner, selfRemovedUsersQuery(gameId));

        assertNoErrors(outcome);
        List<Map<String, Object>> leavers = selfRemovedUsers(outcome);
        assertThat(leavers.size()).as("self-removed count").isEqualTo(1);
        assertThat(otherLeaver.id().toString().equals(leavers.getFirst().get("id")))
                .as("the unblocked leaver is listed")
                .isTrue();
    }

    @Test
    void viewerBlocksRecorder_viewerReadsRecordedBy_noError() {
        String gameId = loggedGameWithViewer();
        block(viewer, owner);

        Outcome outcome = read(viewer, recordingQuery(gameId));

        assertNoErrors(outcome);
        assertRecordedByNull(outcome);
    }

    @Test
    void recorderBlocksViewer_recordedByIsNull() {
        String gameId = loggedGameWithViewer();
        block(owner, viewer);

        Outcome outcome = read(viewer, recordingQuery(gameId));

        assertNoErrors(outcome);
        assertRecordedByNull(outcome);
    }

    @Test
    void addUsersToTeamInstance_responseRosterHidesTheBlocked() {
        Account added = account("bur-added");
        String homeId = addTeam(createPublicBasketballGameAndGetId(owner.tester()), "Home", member);
        block(member, owner);

        List<Map<String, Object>> roster = teamInstanceResponseRoster(
                owner,
                "addUsersToTeamInstance(input: { teamInstanceId: %s, userIds: [%s] })".formatted(homeId, added.id()),
                "AddUsersToTeamInstanceResponse");

        assertVisibleThenHidden(roster, added, member);
    }

    @Test
    void removeUserFromTeamInstance_viewerLeaves_responseKeepsTheHiddenMember() {
        String homeId = homeWithViewerAndMember();
        block(viewer, member);

        List<Map<String, Object>> roster = teamInstanceResponseRoster(
                viewer,
                "removeUserFromTeamInstance(input: { teamInstanceId: %s, userId: %s })".formatted(homeId, viewer.id()),
                "RemoveUserFromTeamInstanceResponse");

        assertThat(typenames(roster)).as("roster types").containsExactly("HiddenUser");
        assertHandleIsNotTheAccountId(roster.getFirst(), member);
    }

    @Test
    void removeUsersFromTeamInstance_responseRosterHidesTheBlocked() {
        Account removed = account("bur-removed");
        String homeId = homeWithViewerAndMember();
        assertThat(mutationTypename(owner, addUserCall(homeId, removed))).isEqualTo(ADDED);
        block(owner, member);

        List<Map<String, Object>> roster = teamInstanceResponseRoster(
                owner,
                "removeUsersFromTeamInstance(input: { teamInstanceId: %s, userIds: [%s] })"
                        .formatted(homeId, removed.id()),
                "RemoveUsersFromTeamInstanceResponse");

        assertVisibleThenHidden(roster, viewer, member);
    }

    @Test
    void addGuestToTeamInstance_responseRosterHidesTheBlocked() {
        String homeId = homeWithViewerAndMember();
        block(member, owner);

        List<Map<String, Object>> roster = teamInstanceResponseRoster(
                owner,
                "addGuestToTeamInstance(input: { teamInstanceId: %s, displayName: \"Cy\" })".formatted(homeId),
                "AddGuestToTeamInstanceResponse");

        assertVisibleThenHidden(roster, viewer, member);
    }

    @Test
    void updateGameParticipant_renameOnly_responseRosterHidesTheBlocked() {
        String homeId = homeWithViewerAndMember();
        block(owner, member);

        Map<String, Object> payload = mutationResponse(
                owner,
                "updateGameParticipant(input: { teamInstance: { id: %s, name: \"Renamed\" } })".formatted(homeId),
                "UpdateGameParticipantResponse",
                "participant { ... on TeamInstance { " + TEAM_ROSTER + " } }");

        assertVisibleThenHidden(rosterEntries(map(payload.get("participant"))), viewer, member);
    }

    @Test
    void updateGameParticipants_scoreOnly_responseRosterHidesTheBlocked() {
        String homeId = homeWithViewerAndMember();
        block(member, owner);

        Map<String, Object> payload = mutationResponse(
                owner,
                "updateGameParticipants(input: { teamInstances: { teamInstances: [{ id: %s, metadata: { basketball: { score: 10 } } }] } })"
                        .formatted(homeId),
                "UpdateGameParticipantsResponse",
                "participants { ... on TeamInstance { " + TEAM_ROSTER + " } }");

        List<?> participants = (List<?>) payload.get("participants");
        assertThat(participants.size()).as("participants returned").isEqualTo(1);
        assertVisibleThenHidden(rosterEntries(map(participants.getFirst())), viewer, member);
    }

    @Test
    void refreshTeamInstanceFromTeam_leagueAdminWithARosteredBlocker_responseHidesThem() {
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

        List<Map<String, Object>> roster = teamInstanceResponseRoster(
                owner,
                "refreshTeamInstanceFromTeam(input: { teamInstanceId: \"%s\" })".formatted(homeId),
                "RefreshTeamInstanceResponse");

        assertVisibleThenHidden(roster, viewer, member);
    }

    @Test
    void oneHiddenPersonOnSeveralGames_listRead_hiddenOnEachWithThatGamesOwnHandle() {
        List<String> gameIds = List.of(singlesGame(), singlesGame(), teamGame(), teamGame());
        block(member, viewer);

        Outcome listRead = read(viewer, MY_GAMES);

        assertNoErrors(listRead);
        List<String> listHandles = new ArrayList<>();
        for (String gameId : gameIds) {
            Map<String, Object> listed = listedGame(listRead, "games", gameId);
            assertThat(listed != null).as("game listed").isTrue();
            String listHandle = memberHandle(listed);
            Outcome singleRead = read(viewer, GAME_PAGE.formatted(gameId));
            assertNoErrors(singleRead);
            assertThat(listHandle.equals(memberHandle(game(singleRead))))
                    .as("the list read's handle equals the game read's handle for that game")
                    .isTrue();
            listHandles.add(listHandle);
        }
        assertThat(new HashSet<>(listHandles).size())
                .as("distinct handles across the four games")
                .isEqualTo(gameIds.size());
    }

    @Test
    void seatHolding_selfJoinThenBlockTheOwner_ownerRemovesByHandle() {
        String gameId = createPublicBasketballGameAndGetId(owner.tester());
        String awayId = addTeam(gameId, "Away", viewer);
        assertThat(mutationTypename(member, addUserCall(awayId, member))).isEqualTo(ADDED);
        assertThat(mutationTypename(owner, "startGame(input: { id: %s })".formatted(gameId)))
                .isEqualTo("StartGameResponse");
        Long streamId = startLivestream(member, gameId);
        assertThat(mediaTypeOf(streamId)).isEqualTo("LIVESTREAM");
        block(member, owner);
        Outcome ownersRead = read(owner, GAME_PAGE.formatted(gameId));
        assertNoErrors(ownersRead);
        assertHiddenLast(game(ownersRead), "Away", member);
        String handle =
                (String) rosterOfTeamNamed(game(ownersRead), "Away").getLast().get("id");
        List<GameSubscriptionEvent> events = new CopyOnWriteArrayList<>();
        Disposable subscription =
                gameEventPublisher.subscribe(Long.parseLong(gameId)).subscribe(events::add);

        try {
            List<Map<String, Object>> roster = teamInstanceResponseRoster(
                    owner,
                    "removeHiddenUserFromTeamInstance(input: { teamInstanceId: %s, hiddenUserId: \"%s\" })"
                            .formatted(awayId, handle),
                    "RemoveHiddenUserFromTeamInstanceResponse");

            assertThat(typenames(roster)).as("roster types").containsExactly("User");
            assertThat(rosterOf(awayId).contains(member.id())).as("member gone").isFalse();
            assertThat(mediaTypeOf(streamId))
                    .as("the member's livestream ended")
                    .isEqualTo("VIDEO");
            Awaitility.await()
                    .atMost(Duration.ofSeconds(5))
                    .until(() -> events.stream().anyMatch(event -> rosterUpdateOf(event, awayId)));
        } finally {
            subscription.dispose();
        }
    }

    private String memberHandle(Map<String, Object> game) {
        List<Map<String, Object>> people = new ArrayList<>();
        for (Object edge : (List<?>) map(game.get("participants")).get("edges")) {
            Map<String, Object> node = map(map(edge).get("node"));
            if (node.containsKey("roster")) {
                people.addAll(rosterEntries(node));
            } else {
                people.add(map(node.get("participant")));
            }
        }
        assertThat(typenames(people)).as("people types").containsExactlyInAnyOrder("User", "HiddenUser");
        Map<String, Object> visible = people.stream()
                .filter(entry -> "User".equals(entry.get("__typename")))
                .findFirst()
                .orElseThrow();
        assertThat(viewer.id().toString().equals(visible.get("id")))
                .as("the visible entry is the viewer")
                .isTrue();
        Map<String, Object> hidden = people.stream()
                .filter(entry -> "HiddenUser".equals(entry.get("__typename")))
                .findFirst()
                .orElseThrow();
        assertHandleIsNotTheAccountId(hidden, member);
        return (String) hidden.get("id");
    }

    private String homeWithViewerAndMember() {
        String homeId = addTeam(createPublicBasketballGameAndGetId(owner.tester()), "Home", viewer);
        assertThat(mutationTypename(owner, addUserCall(homeId, member))).isEqualTo(ADDED);
        return homeId;
    }

    private static List<Map<String, Object>> teamInstanceResponseRoster(
            Account caller, String call, String responseType) {
        Map<String, Object> payload =
                mutationResponse(caller, call, responseType, "teamInstance { " + TEAM_ROSTER + " }");
        return rosterEntries(map(payload.get("teamInstance")));
    }

    private static Map<String, Object> mutationResponse(
            Account caller, String call, String responseType, String selection) {
        Outcome outcome = read(
                caller, "mutation { %s { __typename ... on %s { %s } } }".formatted(call, responseType, selection));
        assertNoErrors(outcome);
        Map<String, Object> payload = map(field(outcome, call.substring(0, call.indexOf('('))));
        assertThat(payload.get("__typename")).isEqualTo(responseType);
        return payload;
    }

    private static void assertVisibleThenHidden(List<Map<String, Object>> roster, Account visible, Account hidden) {
        assertThat(typenames(roster)).as("roster types").containsExactly("User", "HiddenUser");
        assertThat(visible.id().toString().equals(roster.getFirst().get("id")))
                .as("the visible entry is the expected account")
                .isTrue();
        assertHandleIsNotTheAccountId(roster.getLast(), hidden);
    }

    private static void assertHandleIsNotTheAccountId(Map<String, Object> entry, Account hidden) {
        Object handle = entry.get("id");
        assertThat(handle != null && !handle.equals(hidden.id().toString()))
                .as("hidden entry has an id that is not the account id")
                .isTrue();
    }

    private String singlesGame() {
        String gameId = createTennisSinglesGameAndGetId(owner.tester());
        assertThat(mutationTypename(
                        owner,
                        "addGameParticipants(input: { individuals: { gameId: %s, userIds: [%s, %s] } })"
                                .formatted(gameId, viewer.id(), member.id())))
                .isEqualTo("AddGameParticipantsResponse");
        return gameId;
    }

    private void assertOpponentHidden(Map<String, Object> game) {
        List<Map<String, Object>> sides = sides(game);
        assertThat(typenames(sides)).as("singles side types").containsExactlyInAnyOrder("User", "HiddenUser");
        for (Map<String, Object> side : sides) {
            if ("User".equals(side.get("__typename"))) {
                assertThat(viewer.id().toString().equals(side.get("id")))
                        .as("the visible side is the viewer")
                        .isTrue();
            } else {
                Object handle = side.get("id");
                assertThat(handle != null && !handle.equals(member.id().toString()))
                        .as("hidden side has an id that is not the account id")
                        .isTrue();
            }
        }
    }

    private static List<Map<String, Object>> sides(Map<String, Object> game) {
        List<Map<String, Object>> sides = new ArrayList<>();
        for (Object edge : (List<?>) map(game.get("participants")).get("edges")) {
            sides.add(map(map(map(edge).get("node")).get("participant")));
        }
        return sides;
    }

    private String teamGameWithOwnersGuest() {
        Map<String, String> teams = new HashMap<>();
        String gameId = teamGame(teams);
        assertThat(mutationTypename(
                        owner,
                        "addGuestToTeamInstance(input: { teamInstanceId: %s, displayName: \"Cy\" })"
                                .formatted(teams.get("Home"))))
                .isEqualTo("AddGuestToTeamInstanceResponse");
        return gameId;
    }

    private static String guestsAddedByQuery(String gameId) {
        return """
                query { game(id: %s) { id participants(first: 50) { edges { node {
                  ... on TeamInstance { id guests { id displayName addedBy { %s } } }
                } } } } }
                """.formatted(gameId, USER);
    }

    private static void assertGuestAddedByNull(Map<String, Object> game) {
        List<Map<String, Object>> guests = new ArrayList<>();
        for (Object edge : (List<?>) map(game.get("participants")).get("edges")) {
            for (Object guest : (List<?>) map(map(edge).get("node")).get("guests")) {
                guests.add(map(guest));
            }
        }
        assertThat(guests.size()).as("guests").isEqualTo(1);
        assertThat(guests.getFirst().containsKey("addedBy") && guests.getFirst().get("addedBy") == null)
                .as("addedBy null")
                .isTrue();
    }

    private void joinAndLeave(String teamId, Account leaver) {
        assertThat(mutationTypename(owner, addUserCall(teamId, leaver))).isEqualTo(ADDED);
        assertThat(mutationTypename(
                        leaver,
                        "removeUserFromTeamInstance(input: { teamInstanceId: %s, userId: %s })"
                                .formatted(teamId, leaver.id())))
                .isEqualTo("RemoveUserFromTeamInstanceResponse");
    }

    private static String selfRemovedUsersQuery(String gameId) {
        return "query { game(id: %s) { id selfRemovedUsers { %s } } }".formatted(gameId, USER);
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> selfRemovedUsers(Outcome outcome) {
        return (List<Map<String, Object>>) game(outcome).get("selfRemovedUsers");
    }

    private static void assertRecordedByNull(Outcome outcome) {
        Map<String, Object> recording = map(game(outcome).get("recording"));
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
        assertThat(mutationTypename(owner, addUserCall(hoopersOf(gameId), viewer)))
                .isEqualTo(ADDED);
        return gameId;
    }

    private String loggedTeamGame() {
        return loggedPublic(owner, BASKETBALL, named("Hoopers", me()), named("Rivals", guest("Ann")));
    }

    private String hoopersOf(String gameId) {
        return new LeagueTestFixtures(owner.tester()).teamInstanceId(gameId, "Hoopers");
    }

    private static String recordingQuery(String gameId) {
        return "query { game(id: %s) { id recording { recordedAt recordedBy { %s } } } }".formatted(gameId, USER);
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
        Map<String, Object> payload = mutation(
                owner,
                "addGameParticipant(input: { teamInstance: { gameId: %s, name: \"%s\", userIds: [%s] } })"
                        .formatted(gameId, name, player.id()),
                "... on AddGameParticipantResponse { participant { id } }");
        assertThat(payload.get("__typename")).isEqualTo("AddGameParticipantResponse");
        return (String) map(payload.get("participant")).get("id");
    }

    private static Long startLivestream(Account streamer, String gameId) {
        Map<String, Object> payload = mutation(
                streamer,
                ("startLivestream(input: { gameId: %s, source: YOUTUBE, title: \"Away bench\","
                                + " url: \"https://www.youtube.com/live/seat\","
                                + " embedUrl: \"https://www.youtube.com/embed/seat\" })")
                        .formatted(gameId),
                "... on StartLivestreamResponse { gameMedia { id } }");
        assertThat(payload.get("__typename")).isEqualTo("StartLivestreamResponse");
        return Long.parseLong((String) map(payload.get("gameMedia")).get("id"));
    }

    private String mediaTypeOf(Long mediaId) {
        return jdbcTemplate.queryForObject("SELECT media_type FROM game_media WHERE id = ?", String.class, mediaId);
    }

    private static String addUserCall(String teamId, Account account) {
        return "addUserToTeamInstance(input: { teamInstanceId: %s, userId: %s })".formatted(teamId, account.id());
    }

    private static Outcome read(Account reader, String document) {
        return read(reader.tester(), document);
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
                .map(error -> describe(error, outcome.data()))
                .toList();
        assertThat(described).as("errors").isEmpty();
    }

    private static String describe(Map<String, Object> error, Map<String, Object> data) {
        List<?> path = (List<?>) error.get("path");
        Map<String, Object> extensions = map(error.get("extensions"));
        Object classification = extensions != null ? extensions.get("classification") : null;
        String pathText =
                path == null ? "(no path)" : path.stream().map(String::valueOf).collect(Collectors.joining("/"));
        return "path=" + pathText + " classification=" + classification + " firstNullOnPath="
                + firstNullOnPath(data, path);
    }

    private static String firstNullOnPath(Map<String, Object> data, List<?> path) {
        if (data == null) {
            return "data";
        }
        if (path == null) {
            return "(no path)";
        }
        Object current = data;
        StringBuilder walked = new StringBuilder("data");
        for (Object segment : path) {
            if (segment instanceof Integer index) {
                List<?> list = (List<?>) current;
                current = index < list.size() ? list.get(index) : null;
                walked.append('[').append(index).append(']');
            } else {
                current = map(current).get(String.valueOf(segment));
                walked.append('.').append(segment);
            }
            if (current == null) {
                return walked.toString();
            }
        }
        return "(none)";
    }

    private static void assertHiddenLast(Map<String, Object> game, String teamName, Account hidden) {
        List<Map<String, Object>> roster = rosterOfTeamNamed(game, teamName);
        assertThat(typenames(roster)).as("roster types").endsWith("HiddenUser").containsOnlyOnce("HiddenUser");
        assertHandleIsNotTheAccountId(roster.getLast(), hidden);
    }

    private static void assertEveryoneIsAUser(Map<String, Object> game) {
        assertThat(typenames(rosterOfTeamNamed(game, "Home")))
                .as("home roster types")
                .containsExactly("User");
        assertThat(typenames(rosterOfTeamNamed(game, "Away")))
                .as("away roster types")
                .containsExactly("User");
    }

    private static String hiddenId(Map<String, Object> game) {
        List<Map<String, Object>> away = rosterOfTeamNamed(game, "Away");
        assertThat(typenames(away)).as("roster types").containsExactly("HiddenUser");
        return (String) away.getFirst().get("id");
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> rosterEntries(Map<String, Object> teamInstance) {
        return (List<Map<String, Object>>) teamInstance.get("roster");
    }

    private static List<Object> typenames(List<Map<String, Object>> roster) {
        return roster.stream().map(entry -> entry.get("__typename")).toList();
    }

    private static Map<String, Object> game(Outcome outcome) {
        return map(field(outcome, "game"));
    }

    private static Object field(Outcome outcome, String name) {
        return outcome.data() == null ? null : outcome.data().get(name);
    }

    private static Map<String, Object> listedGame(Outcome outcome, String name, String gameId) {
        Object connection = field(outcome, name);
        if (connection == null) {
            return null;
        }
        for (Object edge : (List<?>) map(connection).get("edges")) {
            Map<String, Object> node = map(map(edge).get("node"));
            if (gameId.equals(node.get("id"))) {
                return node;
            }
        }
        return null;
    }
}
