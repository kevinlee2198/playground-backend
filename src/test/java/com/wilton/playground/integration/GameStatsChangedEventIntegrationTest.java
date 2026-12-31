package com.wilton.playground.integration;

import static com.wilton.playground.integration.GameEventFeed.GAME_CHANGED;
import static com.wilton.playground.integration.GameEventFeed.STATS_CHANGED;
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
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.graphql.test.tester.WebSocketGraphQlTester;

class GameStatsChangedEventIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String VIEWER_SUB = "gsce-viewer";
    private static final String MEMBER_SUB = "gsce-member";
    private static final String OUTSIDER_SUB = "gsce-outsider";
    private static final String FIVE_ON_FIVE = "format: FIVE_ON_FIVE";
    private static final String ROW = "id version " + ATHLETE;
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
    @MethodSource("com.wilton.playground.integration.StatsOfNamelessAthletesIntegrationTest#everyStatistic")
    void everyCategory_sendsAllItsRows(StatsMutation statistic, String sport, String metadata, String values) {
        String gameId = startedGame(owner, sport, metadata, viewer, member);
        String field = values.substring(0, values.indexOf(':'));
        String category = StatCategory.valueOf(statistic.name()).fieldName();
        String everyCategory = Arrays.stream(StatCategory.values())
                .map(StatCategory::fieldName)
                .map(name -> "%s { %s %s }".formatted(name, ROW, name.equals(category) ? field : ""))
                .collect(Collectors.joining(" "));
        Long place = rosters.placeOf(gameId, viewer.id());
        saveRows(statistic, gameId, row(place, values), row(rosters.placeOf(gameId, member.id()), values));

        try (GameEventFeed feed = listen(
                OUTSIDER_SUB, gameId, "... on GameStatsChangedEvent { stats { %s } }".formatted(everyCategory))) {
            saveRows(statistic, gameId, row(place, field + ": 3"));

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
                    .extracting(row -> accountOf(row), row -> row.get(field), row -> row.get("version"))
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
    void rowOfTheOtherPersonOfABlock_isWithoutTheirAccount_forBothOfThem_andForNobodyElse() {
        String gameId = startedGame(owner, "basketball", FIVE_ON_FIVE, viewer, member);
        block(viewer, member);

        try (GameEventFeed ofTheViewer = listen(VIEWER_SUB, gameId, BASKETBALL_ROWS);
                GameEventFeed ofTheMember = listen(MEMBER_SUB, gameId, BASKETBALL_ROWS);
                GameEventFeed ofTheOutsider = listen(OUTSIDER_SUB, gameId, BASKETBALL_ROWS);
                GameEventFeed ofAnyone = GameEventFeed.listening(unauthenticatedWsTester(), gameId, BASKETBALL_ROWS)) {
            saveAssists(gameId, 2, viewer, member);

            assertThat(playersIn(ofTheViewer.next())).containsExactly(viewer.id(), null);
            assertThat(playersIn(ofTheMember.next())).containsExactly(null, member.id());
            assertThat(playersIn(ofTheOutsider.next())).containsExactly(viewer.id(), member.id());
            assertThat(playersIn(ofAnyone.next())).containsExactly(viewer.id(), member.id());
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void blockMadeWhileListening_countsFromTheNextEvent(boolean blockedByTheViewer) {
        String gameId = startedGame(owner, "basketball", FIVE_ON_FIVE, viewer, member);

        try (GameEventFeed feed = listen(VIEWER_SUB, gameId, BASKETBALL_ROWS)) {
            saveAssists(gameId, 1, viewer, member);
            assertThat(playersIn(feed.next())).containsExactly(viewer.id(), member.id());

            block(blockedByTheViewer ? viewer : member, blockedByTheViewer ? member : viewer);
            saveAssists(gameId, 2, viewer, member);

            assertThat(playersIn(feed.next())).containsExactly(viewer.id(), null);
        }
    }

    @Test
    void playerRemovedFromARecordedGame_sendsOnlyTheGame_andTheNextStatsLeaveThemOut() {
        makeMutualFollows(owner.tester(), owner.id(), viewer.tester(), viewer.id());
        String gameId = logBasketball(owner, named("Home", me(), player(viewer)), named("Away", guest("Di")), true);
        saveAssists(gameId, 2, owner, viewer);

        try (GameEventFeed feed = listen(VIEWER_SUB, gameId, BASKETBALL_ROWS)) {
            removeFromHome(gameId, owner);

            assertThat(feed.next()).containsEntry("__typename", GAME_CHANGED);
            saveOwnStats(viewer, StatsMutation.BASKETBALL, gameId, "assists: 3");
            assertThat(playersIn(feed.next())).containsExactly(viewer.id());
        }
    }

    @Test
    void playerRemovedFromAPlannedGame_sendsOnlyTheGame_andTheNextStatsLeaveThemOut() {
        String gameId = startedGame(owner, "basketball", FIVE_ON_FIVE, viewer, member);
        saveAssists(gameId, 1, viewer, member);

        try (GameEventFeed feed = listen(OUTSIDER_SUB, gameId, BASKETBALL_ROWS)) {
            removeFromHome(gameId, member);
            assertThat(feed.next()).containsEntry("__typename", GAME_CHANGED);
            saveAssists(gameId, 2, viewer);

            assertThat(statsChangedUntilTheGameIsUpdated(feed, gameId))
                    .singleElement()
                    .satisfies(event -> assertThat(basketballIn(event))
                            .extracting(row -> accountOf(row), row -> row.get("assists"))
                            .containsExactly(tuple(viewer.id(), 2)));
        }
    }

    @Test
    void repeat_andSaveThatStoresNothing_sendNothing() {
        String gameId = startedGame(owner, "basketball", FIVE_ON_FIVE, viewer, member);
        UUID requestId = UUID.randomUUID();
        String change = incremented(rosters.placeOf(gameId, viewer.id()), "ASSISTS", 2);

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
                            row(rosters.placeOf(gameId, member.id()), "assists: null"))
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
        groups.addMember(groupId, viewer.tester(), viewer.id());
        String gameId = privateGameOf(groups, groupId);

        try (GameEventFeed feed =
                listen(VIEWER_SUB, gameId, "... on GameChangedEvent { game { can(action: UPDATE) } }")) {
            updateGame(gameId, "description: \"Bring water\"");
            assertThat(feed.next()).containsEntry("__typename", GAME_CHANGED);

            groups.removeMember(groupId, viewer.id());
            updateGame(gameId, "description: \"Bring two balls\"");

            assertForbidden(feed);
        }
    }

    private enum LostRole {
        LEFT_THE_GROUP,
        REMOVED_FROM_THE_GROUP,
        LEFT_THE_LEAGUE,
        REMOVED_FROM_THE_LEAGUE,
        LEFT_THE_ORGANIZATION,
        REMOVED_FROM_THE_ORGANIZATION
    }

    @ParameterizedTest
    @EnumSource(LostRole.class)
    void someoneWhoLostTheRoleThatShowedAPrivateGame_receivesNothingMore_andTheOthersKeepReceiving(LostRole lost) {
        Account stayer = account(OUTSIDER_SUB);
        PrivateGame game =
                switch (lost) {
                    case LEFT_THE_GROUP, REMOVED_FROM_THE_GROUP -> privateGameOfAGroupOf(viewer, stayer);
                    default -> privateGameOfALeague(lost, stayer);
                };

        try (GameEventFeed ofTheFormer = listen(VIEWER_SUB, game.id(), BASKETBALL_ROWS);
                GameEventFeed ofTheStayer = listen(OUTSIDER_SUB, game.id(), BASKETBALL_ROWS);
                GameEventFeed ofAMissingGame =
                        new GameEventFeed(authenticatedWsTester(VIEWER_SUB), "999999999", BASKETBALL_ROWS)) {
            loseRole(lost, game.parentId());
            saveAssists(game.id(), 3, member);

            assertThat(GameEventFeed.errorWithoutReference(ofTheFormer.failure()))
                    .isEqualTo(GameEventFeed.errorWithoutReference(ofAMissingGame.failure()));
            assertThat(playersIn(ofTheStayer.next())).containsExactly(member.id());
        }
    }

    @Test
    void playerWhoLeavesTheGroup_isSentTheGameAsItIsForThemNow_andKeepsReceiving() {
        PrivateGame game = privateGameOfAGroupOf(member);
        new GroupTestFixtures(owner.tester()).changeRole(game.parentId(), member.id(), "ADMIN");

        try (GameEventFeed feed = listen(
                MEMBER_SUB, game.id(), BASKETBALL_ROWS + " ... on GameChangedEvent { game { can(action: UPDATE) } }")) {
            answered(member, MemberTestFixtures.leave("groupId", game.parentId()));
            saveAssists(game.id(), 3, member);

            assertThat(feed.next())
                    .containsEntry("__typename", GAME_CHANGED)
                    .containsEntry("game", Map.of("can", false));
            assertThat(playersIn(feed.next())).containsExactly(member.id());
        }
    }

    @Test
    void adminWhoIsNowAMemberOfTheLeague_isSentThePrivateGameAsItIsForThemNow_andKeepsReceiving() {
        PrivateGame game = privateGameOfALeague(LostRole.LEFT_THE_LEAGUE, account(OUTSIDER_SUB));

        try (GameEventFeed feed = listen(
                VIEWER_SUB, game.id(), BASKETBALL_ROWS + " ... on GameChangedEvent { game { can(action: UPDATE) } }")) {
            new LeagueTestFixtures(owner.tester()).changeRole(game.parentId(), viewer.id(), "MEMBER");
            saveAssists(game.id(), 3, member);

            assertThat(feed.next())
                    .containsEntry("__typename", GAME_CHANGED)
                    .containsEntry("game", Map.of("can", false));
            assertThat(playersIn(feed.next())).containsExactly(member.id());
        }
    }

    private record PrivateGame(String id, String parentId) {}

    private PrivateGame privateGameOfAGroupOf(Account... members) {
        GroupTestFixtures groups = new GroupTestFixtures(owner.tester());
        String groupId = groups.createGroup("Live Pickup");
        for (Account groupMember : members) {
            groups.addMember(groupId, groupMember.tester(), groupMember.id());
        }
        return new PrivateGame(privateGameOf(groups, groupId, member), groupId);
    }

    private PrivateGame privateGameOfALeague(LostRole roleOfTheViewer, Account otherAdmin) {
        LeagueTestFixtures leagues = new LeagueTestFixtures(owner.tester());
        String organizationId = leagues.createOrganization("Live Org");
        String leagueId = leagues.createLeague(organizationId, "Live League", "PUBLIC");
        String seasonId = leagues.createSeason(leagueId);
        String homeId = leagues.createTeam(seasonId, "Home");
        leagues.addMember(leagueId, member.tester(), member.id());
        leagues.addPlayerToTeam(homeId, leagues.memberId(leagueId, member.id()));
        leagues.addMember(leagueId, otherAdmin.tester(), otherAdmin.id());
        leagues.changeRole(leagueId, otherAdmin.id(), "ADMIN");
        String gameId = leagues.scheduleGame(seasonId, homeId, leagues.createTeam(seasonId, "Away"), "PRIVATE");
        answered(owner, "startGame(input: { id: %s })".formatted(gameId));
        return switch (roleOfTheViewer) {
            case LEFT_THE_ORGANIZATION, REMOVED_FROM_THE_ORGANIZATION -> {
                leagues.addOrgAdmin(organizationId, viewer.tester(), viewer.id());
                yield new PrivateGame(gameId, organizationId);
            }
            default -> {
                leagues.addMember(leagueId, viewer.tester(), viewer.id());
                leagues.changeRole(leagueId, viewer.id(), "ADMIN");
                yield new PrivateGame(gameId, leagueId);
            }
        };
    }

    private void loseRole(LostRole lost, String parentId) {
        switch (lost) {
            case LEFT_THE_GROUP -> answered(viewer, MemberTestFixtures.leave("groupId", parentId));
            case REMOVED_FROM_THE_GROUP -> new GroupTestFixtures(owner.tester()).removeMember(parentId, viewer.id());
            case LEFT_THE_LEAGUE -> answered(viewer, MemberTestFixtures.leave("leagueId", parentId));
            case REMOVED_FROM_THE_LEAGUE -> new LeagueTestFixtures(owner.tester()).removeMember(parentId, viewer.id());
            case LEFT_THE_ORGANIZATION -> answered(viewer, MemberTestFixtures.leave("organizationId", parentId));
            case REMOVED_FROM_THE_ORGANIZATION ->
                new LeagueTestFixtures(owner.tester()).removeOrgAdmin(parentId, viewer.id());
        }
    }

    private static void answered(Account caller, String call) {
        assertThat(mutationTypename(caller, call)).endsWith("Response");
    }

    private String privateGameOf(GroupTestFixtures groups, String groupId) {
        return privateGameOf(groups, groupId, owner);
    }

    private String privateGameOf(GroupTestFixtures groups, String groupId, Account player) {
        String gameId = groups.firstGameOwnedBy(owner.id(), groups.createGameSeries(groupId));
        updateGame(gameId, "visibility: PRIVATE");
        rosters.letTheStartPass(gameId);
        assertThat(mutationTypename(owner, RosterMutations.addSide(gameId, "Home", player.id())))
                .isEqualTo(RosterMutations.SIDE_ADDED);
        assertThat(mutationTypename(owner, "startGame(input: { id: %s })".formatted(gameId)))
                .isEqualTo("StartGameResponse");
        return gameId;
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
        Long teamId = rosters.teamNamed("Home", Long.valueOf(gameId));
        assertThat(mutationTypename(owner, rosters.takeOff(teamId, player.id())))
                .isEqualTo(RosterMutations.ATHLETES_REMOVED);
    }

    private void saveAssists(String gameId, int assists, Account... players) {
        saveRows(
                StatsMutation.BASKETBALL,
                gameId,
                Arrays.stream(players)
                        .map(player -> row(rosters.placeOf(gameId, player.id()), "assists: " + assists))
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
                .map(AbstractGameRecordingIntegrationTest::accountOf)
                .toList();
    }
}
