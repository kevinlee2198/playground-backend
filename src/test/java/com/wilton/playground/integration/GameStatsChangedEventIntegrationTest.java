package com.wilton.playground.integration;

import static com.wilton.playground.integration.GameEventFeed.GAME_CHANGED;
import static com.wilton.playground.integration.GameEventFeed.STATS_CHANGED;
import static com.wilton.playground.integration.StatsTestClient.expecting;
import static com.wilton.playground.integration.StatsTestClient.incremented;
import static com.wilton.playground.integration.StatsTestClient.row;
import static com.wilton.playground.integration.StatsTestClient.saveAgain;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.wilton.playground.common.shared.StatCategory;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.graphql.test.tester.WebSocketGraphQlTester;

class GameStatsChangedEventIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String VIEWER_SUB = "gsce-viewer";
    private static final String MEMBER_SUB = "gsce-member";
    private static final String OUTSIDER_SUB = "gsce-outsider";
    private static final String FIVE_ON_FIVE = "format: FIVE_ON_FIVE";
    private static final String ROW = "id version user { __typename ... on User { id } }";
    private static final String BASKETBALL_ROWS =
            "... on GameStatsChangedEvent { stats { basketball { assists %s } } }".formatted(ROW);
    private static final int ROUNDS = 20;

    private Account owner;
    private Account viewer;
    private Account member;

    @BeforeEach
    void provisionAccounts() {
        owner = account("gsce-owner");
        viewer = account(VIEWER_SUB);
        member = account(MEMBER_SUB);
        account(OUTSIDER_SUB);
    }

    @ParameterizedTest
    @MethodSource("com.wilton.playground.integration.StatsHiddenPlayersIntegrationTest#everyStatistic")
    void everyCategory_sendsAllItsRows(StatsMutation statistic, String sport, String metadata, String values) {
        String gameId = startedGame(owner, sport, metadata, viewer, member);
        String field = values.substring(0, values.indexOf(':'));
        String category = StatCategory.valueOf(statistic.name()).fieldName();
        String everyCategory = Arrays.stream(StatCategory.values())
                .map(StatCategory::fieldName)
                .map(name -> "%s { %s %s }".formatted(name, ROW, name.equals(category) ? field : ""))
                .collect(Collectors.joining(" "));
        saveRows(statistic, gameId, row(viewer.id(), values), row(member.id(), values));

        try (GameEventFeed feed = listen(
                OUTSIDER_SUB, gameId, "... on GameStatsChangedEvent { stats { %s } }".formatted(everyCategory))) {
            saveRows(statistic, gameId, row(viewer.id(), field + ": 3"));

            Map<String, Object> stats = statsIn(feed.next());

            assertThat(stats).hasSize(StatCategory.values().length);
            assertThat(stats.entrySet())
                    .filteredOn(entry -> entry.getValue() != null)
                    .extracting(Map.Entry::getKey)
                    .containsExactly(category);
            assertThat(rowsIn(stats, category))
                    .isEqualTo(owner.tester()
                            .document("query { %s(input: { gameIds: [%s] }, first: 10) { edges { node { %s %s } } } }"
                                    .formatted(statistic.queryField(), gameId, ROW, field))
                            .execute()
                            .path(statistic.queryField() + ".edges[*].node")
                            .entityList(MAP)
                            .get())
                    .extracting(row -> playerOf(row), row -> row.get(field), row -> row.get("version"))
                    .containsExactlyInAnyOrder(tuple(viewer.id(), 3, 1), tuple(member.id(), 2, 0));
        }
    }

    @Test
    void twoSavesAtOnce_ofDifferentPlayers_theLastEventHasBoth() {
        String gameId = startedGame(owner, "basketball", FIVE_ON_FIVE, viewer, member);

        try (GameEventFeed feed = listen(OUTSIDER_SUB, gameId, BASKETBALL_ROWS)) {
            for (int round = 1; round <= ROUNDS; round++) {
                int assists = round;
                CompletableFuture.allOf(
                                CompletableFuture.runAsync(() -> saveAssists(gameId, assists, viewer)),
                                CompletableFuture.runAsync(() -> saveAssists(gameId, assists, member)))
                        .join();

                feed.next();
                assertThat(basketballIn(feed.next()))
                        .as("round %d", round)
                        .extracting(row -> row.get("assists"))
                        .containsExactly(assists, assists);
            }
        }
    }

    @Test
    void rowOfTheOtherPersonOfABlock_isLeftOut_forBothOfThem_andForNobodyElse() {
        String gameId = startedGame(owner, "basketball", FIVE_ON_FIVE, viewer, member);
        block(viewer, member);

        try (GameEventFeed ofTheViewer = listen(VIEWER_SUB, gameId, BASKETBALL_ROWS);
                GameEventFeed ofTheMember = listen(MEMBER_SUB, gameId, BASKETBALL_ROWS);
                GameEventFeed ofTheOutsider = listen(OUTSIDER_SUB, gameId, BASKETBALL_ROWS);
                GameEventFeed ofAnyone = GameEventFeed.listening(unauthenticatedWsTester(), gameId, BASKETBALL_ROWS)) {
            saveAssists(gameId, 2, viewer, member);

            assertThat(playersIn(ofTheViewer.next())).containsExactly(viewer.id());
            assertThat(playersIn(ofTheMember.next())).containsExactly(member.id());
            assertThat(playersIn(ofTheOutsider.next())).containsExactlyInAnyOrder(viewer.id(), member.id());
            assertThat(playersIn(ofAnyone.next())).containsExactlyInAnyOrder(viewer.id(), member.id());
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void blockMadeWhileListening_countsFromTheNextEvent(boolean blockedByTheViewer) {
        String gameId = startedGame(owner, "basketball", FIVE_ON_FIVE, viewer, member);

        try (GameEventFeed feed = listen(VIEWER_SUB, gameId, BASKETBALL_ROWS)) {
            saveAssists(gameId, 1, viewer, member);
            assertThat(playersIn(feed.next())).containsExactlyInAnyOrder(viewer.id(), member.id());

            block(blockedByTheViewer ? viewer : member, blockedByTheViewer ? member : viewer);
            saveAssists(gameId, 2, viewer, member);

            assertThat(playersIn(feed.next())).containsExactly(viewer.id());
        }
    }

    @Test
    void playerRemovedFromARecordedGame_sendsTheShorterList_thenTheGame() {
        makeMutualFollows(owner.tester(), owner.id(), viewer.tester(), viewer.id());
        String gameId = logBasketball(owner, named("Home", me(), player(viewer)), named("Away", guest("Di")), true);
        saveAssists(gameId, 2, owner, viewer);

        try (GameEventFeed feed = listen(VIEWER_SUB, gameId, BASKETBALL_ROWS)) {
            removeFromHome(gameId, owner);

            assertThat(playersIn(feed.next())).containsExactly(viewer.id());
            assertThat(feed.next()).containsEntry("__typename", GAME_CHANGED);
        }
    }

    @Test
    void playerRemovedFromAPlannedGame_keepsRows_andSendsNoStats() {
        String gameId = startedGame(owner, "basketball", FIVE_ON_FIVE, viewer, member);
        saveAssists(gameId, 1, viewer, member);

        try (GameEventFeed feed = listen(OUTSIDER_SUB, gameId, BASKETBALL_ROWS)) {
            removeFromHome(gameId, member);
            assertThat(feed.next()).containsEntry("__typename", GAME_CHANGED);
            saveAssists(gameId, 2, viewer);

            assertThat(statsChangedUntilTheGameIsUpdated(feed, gameId))
                    .singleElement()
                    .satisfies(event -> assertThat(basketballIn(event))
                            .extracting(GameStatsChangedEventIntegrationTest::playerOf, row -> row.get("assists"))
                            .containsExactlyInAnyOrder(tuple(viewer.id(), 2), tuple(member.id(), 1)));
        }
    }

    @Test
    void repeat_andSaveThatStoresNothing_sendNothing() {
        String gameId = startedGame(owner, "basketball", FIVE_ON_FIVE, viewer, member);
        UUID requestId = UUID.randomUUID();
        String change = incremented(viewer.id(), "ASSISTS", 2);

        try (GameEventFeed feed = listen(OUTSIDER_SUB, gameId, BASKETBALL_ROWS)) {
            for (int attempt = 0; attempt < 2; attempt++) {
                saveAgain(owner.tester(), StatsMutation.BASKETBALL, requestId, gameId, "assists", change)
                        .path("saveBasketballStats.stats[*].assists")
                        .entityList(Integer.class)
                        .containsExactly(2);
            }
            saveAgain(
                            owner.tester(),
                            StatsMutation.BASKETBALL,
                            UUID.randomUUID(),
                            gameId,
                            "assists",
                            expecting(member.id(), "assists: 8", "assists: 7"))
                    .path("saveBasketballStats.stats")
                    .entityList(Object.class)
                    .hasSize(0);

            assertThat(statsChangedUntilTheGameIsUpdated(feed, gameId)).hasSize(1);
        }
    }

    static Stream<String> selections() {
        return Stream.of("", "... on GameChangedEvent { game { id } }", BASKETBALL_ROWS);
    }

    @ParameterizedTest
    @MethodSource("selections")
    void gameMadePrivate_endsTheStrangersSubscription_withForbidden(String selection) {
        String gameId = startedGame(owner, "basketball", FIVE_ON_FIVE, viewer, member);

        try (GameEventFeed ofTheOutsider = listen(OUTSIDER_SUB, gameId, selection);
                GameEventFeed ofAnyone = GameEventFeed.listening(unauthenticatedWsTester(), gameId, selection);
                GameEventFeed ofTheViewer = listen(VIEWER_SUB, gameId, selection)) {
            updateGame(gameId, "visibility: PRIVATE");
            saveAssists(gameId, 1, viewer);

            assertForbidden(ofTheOutsider);
            assertForbidden(ofAnyone);
            assertThat(ofTheViewer.next()).containsEntry("__typename", GAME_CHANGED);
            assertThat(ofTheViewer.next()).containsEntry("__typename", STATS_CHANGED);
        }
    }

    @ParameterizedTest
    @MethodSource("selections")
    void hiddenGame_isRefusedLikeAMissingOne(String selection) {
        String hidden = startedGame(owner, "basketball", FIVE_ON_FIVE, viewer, member);
        String deleted = startedGame(owner, "basketball", FIVE_ON_FIVE, viewer, member);
        updateGame(hidden, "visibility: PRIVATE");
        assertThat(mutationTypename(owner, "deleteGame(input: { id: %s })".formatted(deleted)))
                .isEqualTo("DeleteGameResponse");

        for (WebSocketGraphQlTester stranger :
                List.of(authenticatedWsTester(OUTSIDER_SUB), unauthenticatedWsTester())) {
            try (GameEventFeed ofTheHidden = new GameEventFeed(stranger, hidden, selection);
                    GameEventFeed ofTheDeleted = new GameEventFeed(stranger, deleted, selection)) {
                Map<String, Object> refusal = GameEventFeed.errorWithoutReference(ofTheHidden.failure());
                assertThat(refusal.get("extensions")).isEqualTo(Map.of("classification", "FORBIDDEN"));
                assertThat(GameEventFeed.errorWithoutReference(ofTheDeleted.failure()))
                        .isEqualTo(refusal);
            }
        }
    }

    @ParameterizedTest
    @MethodSource("selections")
    void playerTakenOffAPrivateGame_isEndedToo(String selection) {
        String gameId = startedGame(owner, "basketball", FIVE_ON_FIVE, viewer, member);
        updateGame(gameId, "visibility: PRIVATE");

        try (GameEventFeed feed = listen(VIEWER_SUB, gameId, selection)) {
            removeFromHome(gameId, viewer);

            assertForbidden(feed);
        }
    }

    @Test
    void invitationToAPrivateGameWithdrawn_endsTheInviteesSubscription() {
        Account invitee = account("gsce-invitee");
        String gameId = startedGame(owner, "basketball", FIVE_ON_FIVE, viewer, member);
        updateGame(gameId, "visibility: PRIVATE");
        Map<String, Object> sent = mutation(
                owner,
                "sendGameInvitations(input: { gameId: %s, userIds: [%s] })".formatted(gameId, invitee.id()),
                "... on SendGameInvitationsResponse { invitations { id } }");
        Object invitationId =
                map(((List<?>) sent.get("invitations")).getFirst()).get("id");

        try (GameEventFeed feed = listen("gsce-invitee", gameId, "")) {
            assertThat(mutationTypename(
                            owner, "cancelGameInvitation(input: { invitationId: %s })".formatted(invitationId)))
                    .isEqualTo("CancelGameInvitationResponse");

            assertForbidden(feed);
        }
    }

    @Test
    void roleOfThisMoment_decides() {
        GroupTestFixtures groups = new GroupTestFixtures(owner.tester());
        String groupId = groups.createGroup("Live Pickup");
        groups.addGroupMember(groupId, viewer.id());
        String gameId = privateGameOf(groups, groupId);

        try (GameEventFeed feed =
                listen(VIEWER_SUB, gameId, "... on GameChangedEvent { game { can(action: UPDATE) } }")) {
            updateGame(gameId, "description: \"Bring water\"");
            assertThat(feed.next()).containsEntry("__typename", GAME_CHANGED);

            removeGroupMember(groupId, viewer);
            updateGame(gameId, "description: \"Bring two balls\"");

            assertForbidden(feed);
        }
    }

    @Test
    void statsSavedAfterTheRoleIsGone_stillArrive_untilTheNextGameChange() {
        GroupTestFixtures groups = new GroupTestFixtures(owner.tester());
        String groupId = groups.createGroup("Live Pickup");
        groups.addGroupMember(groupId, viewer.id());
        String gameId = privateGameOf(groups, groupId);

        try (GameEventFeed feed = listen(VIEWER_SUB, gameId, BASKETBALL_ROWS)) {
            removeGroupMember(groupId, viewer);
            saveAssists(gameId, 3, owner);
            assertThat(playersIn(feed.next())).containsExactly(owner.id());

            updateGame(gameId, "description: \"Bring water\"");

            assertForbidden(feed);
        }
    }

    private String privateGameOf(GroupTestFixtures groups, String groupId) {
        String gameId = gameFromSeries(owner, groups.createGameSeries(groupId));
        updateGame(gameId, "visibility: PRIVATE");
        assertThat(mutationTypename(
                        owner,
                        "addGameParticipant(input: { teamInstance: { requestId: \"%s\", gameId: %s, name: \"Home\", userIds: [%s] } })"
                                .formatted(UUID.randomUUID(), gameId, owner.id())))
                .isEqualTo("AddGameParticipantResponse");
        assertThat(mutationTypename(owner, "startGame(input: { id: %s })".formatted(gameId)))
                .isEqualTo("StartGameResponse");
        return gameId;
    }

    private void removeGroupMember(String groupId, Account person) {
        assertThat(mutationTypename(
                        owner, "removeGroupMember(input: { groupId: %s, userId: %s })".formatted(groupId, person.id())))
                .isEqualTo("RemoveGroupMemberResponse");
    }

    private void updateGame(String gameId, String change) {
        assertThat(mutationTypename(owner, "updateGame(input: { id: %s, %s })".formatted(gameId, change)))
                .isEqualTo("UpdateGameResponse");
    }

    private static void assertForbidden(GameEventFeed feed) {
        assertThat(GameEventFeed.classificationOf(feed.failure())).isEqualTo("FORBIDDEN");
    }

    private GameEventFeed listen(String sub, String gameId, String selection) {
        return GameEventFeed.listening(authenticatedWsTester(sub), gameId, selection);
    }

    private List<Map<String, Object>> statsChangedUntilTheGameIsUpdated(GameEventFeed feed, String gameId) {
        updateGame(gameId, "description: \"Bring water\"");
        List<Map<String, Object>> statsChanged = new ArrayList<>();
        Map<String, Object> event = feed.next();
        while (!GAME_CHANGED.equals(event.get("__typename"))) {
            statsChanged.add(event);
            event = feed.next();
        }
        return statsChanged;
    }

    private void removeFromHome(String gameId, Account player) {
        Long teamId = jdbcTemplate.queryForObject(
                "select id from team_instance where game_id = ? and name = 'Home'", Long.class, Long.valueOf(gameId));
        assertThat(mutationTypename(
                        owner,
                        "removeUserFromTeamInstance(input: { teamInstanceId: %s, userId: %s })"
                                .formatted(teamId, player.id())))
                .isEqualTo("RemoveUserFromTeamInstanceResponse");
    }

    private void saveAssists(String gameId, int assists, Account... players) {
        saveRows(
                StatsMutation.BASKETBALL,
                gameId,
                Arrays.stream(players)
                        .map(player -> row(player.id(), "assists: " + assists))
                        .toArray(String[]::new));
    }

    private void saveRows(StatsMutation statistic, String gameId, String... rows) {
        StatsTestClient.save(owner.tester(), statistic, gameId, "id", rows)
                .path(statistic.field() + ".__typename")
                .entity(String.class)
                .isEqualTo(statistic.responseType());
    }

    private static Map<String, Object> statsIn(Map<String, Object> event) {
        assertThat(event).containsEntry("__typename", STATS_CHANGED);
        return map(event.get("stats"));
    }

    private static List<Map<String, Object>> rowsIn(Map<String, Object> stats, String category) {
        return ((List<?>) stats.get(category))
                .stream().map(AbstractGameRecordingIntegrationTest::map).toList();
    }

    private static List<Map<String, Object>> basketballIn(Map<String, Object> event) {
        return rowsIn(statsIn(event), "basketball");
    }

    private static List<Long> playersIn(Map<String, Object> event) {
        return basketballIn(event).stream()
                .map(GameStatsChangedEventIntegrationTest::playerOf)
                .toList();
    }

    private static Long playerOf(Map<String, Object> row) {
        return Long.valueOf((String) map(row.get("user")).get("id"));
    }
}
