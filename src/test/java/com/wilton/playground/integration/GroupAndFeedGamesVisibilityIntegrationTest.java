package com.wilton.playground.integration;

import static com.wilton.playground.integration.CalendarFeedUrls.groupFeedPath;
import static com.wilton.playground.integration.CalendarFeedUrls.withUnknownOwner;
import static com.wilton.playground.integration.CalendarFeedUrls.withUserId;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.shared.GameVisibility;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class GroupAndFeedGamesVisibilityIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private Account owner;
    private GroupTestFixtures groups;
    private String groupId;

    @BeforeEach
    void createGroup() {
        owner = account("game-reads-owner");
        groups = new GroupTestFixtures(owner.tester());
        groupId = groups.createGroup("Game Reads");
    }

    private enum GroupGame {
        PUBLIC,
        PRIVATE,
        CANCELLED,
        DELETED
    }

    private enum GroupViewer {
        VISITOR(false, false),
        STRANGER(false, false),
        FOLLOWER_OF_THE_OWNER(false, false),
        FORMER_MEMBER(false, false),
        PARTICIPANT_OUTSIDE_THE_GROUP(false, true),
        MEMBER(true, true),
        GROUP_ADMIN(true, true),
        GAME_OWNER(true, true),
        MEMBER_IN_A_BLOCK_WITH_THE_OWNER(true, true),
        MEMBER_IN_A_BLOCK_WITH_A_PARTICIPANT(true, true);

        private final boolean readsTheGroup;
        private final boolean readsPrivateGames;

        GroupViewer(boolean readsTheGroup, boolean readsPrivateGames) {
            this.readsTheGroup = readsTheGroup;
            this.readsPrivateGames = readsPrivateGames;
        }
    }

    @Nested
    class GamesOfAGroup {

        private Account participant;
        private Map<GroupGame, String> games;

        @BeforeEach
        void createGames() {
            participant = account("game-reads-participant");
            games = new EnumMap<>(GroupGame.class);
            for (GroupGame game : GroupGame.values()) {
                String gameId = game == GroupGame.DELETED ? plannedGroupGame() : groupGame(participant);
                games.put(game, gameId);
                if (game == GroupGame.PUBLIC) {
                    setVisibility(gameId, GameVisibility.PUBLIC);
                }
            }
            change(owner, "cancelGame(input: { gameId: %s })".formatted(games.get(GroupGame.CANCELLED)));
            change(owner, "deleteGame(input: { id: %s })".formatted(games.get(GroupGame.DELETED)));
        }

        @ParameterizedTest
        @EnumSource(GroupViewer.class)
        void theListAndTheCalendar_holdExactlyTheGamesAReaderOfTheGroupCanOpen(GroupViewer viewer) {
            HttpGraphQlTester reader = readerFor(viewer);

            Set<GroupGame> opened = opened(reader, games);

            assertThat(opened)
                    .isEqualTo(
                            viewer.readsPrivateGames
                                    ? EnumSet.complementOf(EnumSet.of(GroupGame.DELETED))
                                    : EnumSet.of(GroupGame.PUBLIC));
            Set<GroupGame> expected = viewer.readsTheGroup ? opened : Set.of();
            assertThat(namesOf(listed(reader), games)).hasSameElementsAs(expected);
            assertThat(inTheCalendarOf(viewer, reader)).isEqualTo(expected);
        }

        @Test
        void aCalendarWithAWrongToken_isAnsweredLikeOneWithoutAToken_andLikeAnUnknownGroup() {
            String path = groupFeedPath(owner.tester(), groupId);

            assertThat(http("GET", path).body()).contains("BEGIN:VEVENT");
            for (String wrong : List.of(
                    withUserId(path, participant.id()),
                    withoutToken(path),
                    withoutToken(path) + "?token=",
                    withoutToken(path) + "?token=nonsense")) {
                assertSameAsUnknownFeed(http("GET", withUnknownOwner(path)), http("GET", wrong));
            }
        }

        private String plannedGroupGame() {
            String gameId = groups.planGame(groupId, BASKETBALL);
            addTeam(gameId, participant);
            return gameId;
        }

        private HttpGraphQlTester readerFor(GroupViewer viewer) {
            if (viewer == GroupViewer.VISITOR) {
                return graphQlTester;
            }
            if (viewer == GroupViewer.GAME_OWNER) {
                return owner.tester();
            }
            if (viewer == GroupViewer.PARTICIPANT_OUTSIDE_THE_GROUP) {
                return participant.tester();
            }
            Account reader = account("game-reads-reader");
            if (viewer.readsTheGroup || viewer == GroupViewer.FORMER_MEMBER) {
                groups.addMember(groupId, reader.tester(), reader.id());
            }
            switch (viewer) {
                case FOLLOWER_OF_THE_OWNER -> followUser(reader.tester(), owner.id());
                case FORMER_MEMBER -> groups.removeMember(groupId, reader.id());
                case GROUP_ADMIN -> groups.changeRole(groupId, reader.id(), "ADMIN");
                case MEMBER_IN_A_BLOCK_WITH_THE_OWNER -> block(owner, reader);
                case MEMBER_IN_A_BLOCK_WITH_A_PARTICIPANT -> block(reader, participant);
                default -> {}
            }
            return reader.tester();
        }

        private List<String> listed(HttpGraphQlTester reader) {
            GraphQlTester.Response response = reader.document(
                            "query { group(id: \"%s\") { games(first: 10) { edges { node { id } } } } }"
                                    .formatted(groupId))
                    .execute();
            if (reader == graphQlTester) {
                response.errors()
                        .expect(error ->
                                "UNAUTHORIZED".equals(error.getExtensions().get("classification")))
                        .verify()
                        .path("group")
                        .valueIsNull();
                return List.of();
            }
            Map<String, Object> group = map(field(response.returnResponse().toMap(), "group"));
            return group == null ? List.of() : idsIn(map(group.get("games")));
        }

        private Set<GroupGame> inTheCalendarOf(GroupViewer viewer, HttpGraphQlTester reader) {
            String calendar = http(
                            "GET",
                            viewer.readsTheGroup
                                    ? groupFeedPath(reader, groupId)
                                    : withoutToken(groupFeedPath(owner.tester(), groupId)))
                    .body();
            return games.entrySet().stream()
                    .filter(game -> calendar.contains("/game/" + game.getValue() + "\r\n"))
                    .map(Map.Entry::getKey)
                    .collect(Collectors.toSet());
        }

        private static String withoutToken(String path) {
            return path.substring(0, path.indexOf('?'));
        }
    }

    private enum FeedGame {
        PUBLIC,
        PROTECTED,
        PRIVATE,
        CANCELLED,
        DELETED,
        LOGGED_WITH_A_LINK,
        LOGGED_PRIVATE,
        PRIVATE_IN_A_GROUP,
        PRIVATE_IN_A_LEAGUE;

        private static final Set<FeedGame> OPEN_TO_ALL = EnumSet.of(PUBLIC, PROTECTED, CANCELLED, LOGGED_WITH_A_LINK);
    }

    private enum FeedViewer {
        FOLLOWER,
        FOLLOWER_IN_A_BLOCK_WITH_A_PARTICIPANT,
        LEAGUE_MEMBER(FeedGame.PRIVATE_IN_A_LEAGUE),
        PARTICIPANT(FeedGame.PRIVATE),
        GAME_EDITOR(FeedGame.PRIVATE),
        INVITED(FeedGame.PRIVATE),
        GROUP_MEMBER(FeedGame.PRIVATE_IN_A_GROUP),
        GROUP_ADMIN(FeedGame.PRIVATE_IN_A_GROUP),
        LEAGUE_ADMIN(FeedGame.PRIVATE_IN_A_LEAGUE),
        ORGANIZATION_ADMIN(FeedGame.PRIVATE_IN_A_LEAGUE),
        GAME_OWNER(FeedGame.PRIVATE, FeedGame.PRIVATE_IN_A_GROUP, FeedGame.PRIVATE_IN_A_LEAGUE);

        private final Set<FeedGame> opens;

        FeedViewer(FeedGame... privateGames) {
            opens = EnumSet.copyOf(FeedGame.OPEN_TO_ALL);
            opens.addAll(Arrays.asList(privateGames));
        }
    }

    @Nested
    class ActivityFeed {

        private Account followed;
        private LeagueTestFixtures leagues;
        private String organizationId;
        private String leagueId;
        private Map<FeedGame, String> games;

        @BeforeEach
        void createGames() {
            followed = account("game-reads-followed");
            leagues = new LeagueTestFixtures(owner.tester());
            organizationId = leagues.createOrganization("Game Reads");
            leagueId = leagues.createLeague(organizationId, "Open", "PUBLIC");
            games = new EnumMap<>(FeedGame.class);
            for (FeedGame game : FeedGame.values()) {
                games.put(game, create(game));
            }
            change(owner, "cancelGame(input: { gameId: %s })".formatted(games.get(FeedGame.CANCELLED)));
            change(owner, "deleteGame(input: { id: %s })".formatted(games.get(FeedGame.DELETED)));
        }

        @ParameterizedTest
        @EnumSource(FeedViewer.class)
        void theFeed_holdsExactlyTheGamesTheFollowerCanOpen(FeedViewer viewer) {
            Account reader = viewer == FeedViewer.GAME_OWNER ? owner : account("game-reads-reader");
            followUser(reader.tester(), followed.id());
            involve(reader, viewer);

            assertThat(opened(reader.tester(), games)).isEqualTo(viewer.opens);
            assertThat(namesOf(feed(reader), games)).containsExactlyInAnyOrderElementsOf(viewer.opens);
        }

        @Test
        void aFollowerInABlockWithTheOwner_opensTheOwnersGames_butGetsOnlyThoseOfTheirGroupInTheFeed() {
            Account reader = account("game-reads-reader");
            followUser(reader.tester(), followed.id());
            involve(reader, FeedViewer.GROUP_MEMBER);
            block(owner, reader);

            assertThat(opened(reader.tester(), games)).isEqualTo(FeedViewer.GROUP_MEMBER.opens);
            assertThat(namesOf(feed(reader), games))
                    .containsExactlyInAnyOrder(FeedGame.LOGGED_WITH_A_LINK, FeedGame.PRIVATE_IN_A_GROUP);
        }

        @Test
        void aGameAddedToAGroup_bySomebodyInABlockWithAMember_isInTheMembersFeed() {
            Account reader = account("game-reads-reader");
            followUser(reader.tester(), followed.id());
            involve(reader, FeedViewer.GROUP_MEMBER);
            block(owner, reader);
            String added = loggedGameId(logGameRaw(
                    owner,
                    input(
                            TENNIS_SINGLES,
                            yesterdayInChicago(),
                            side(owner, me(), null),
                            side(owner, player(followed), null),
                            "groupId: " + groupId)));

            assertThat(feed(reader)).contains(added);
        }

        @Test
        void aStrangersFeed_isEmpty_andAVisitorHasNone() {
            assertThat(feed(account("game-reads-reader")).isEmpty()).isTrue();

            Map<String, Object> answer = graphQlTester
                    .document("query { followingActivityFeed(first: 1) { edges { node { id } } } }")
                    .execute()
                    .returnResponse()
                    .toMap();
            assertThat(answer.get("errors") != null).isTrue();
        }

        private String create(FeedGame game) {
            return switch (game) {
                case LOGGED_WITH_A_LINK -> logTennisSingles(followed, me(), guest("Guest"), false, GameVisibility.LINK);
                case LOGGED_PRIVATE -> logTennisSingles(followed, me(), guest("Guest"), false, GameVisibility.PRIVATE);
                case PRIVATE_IN_A_GROUP -> groupGame(followed);
                case PRIVATE_IN_A_LEAGUE -> leagueGame();
                case PROTECTED, PRIVATE -> plannedGame(GameVisibility.valueOf(game.name()));
                case PUBLIC, CANCELLED, DELETED -> plannedGame(GameVisibility.PUBLIC);
            };
        }

        private String plannedGame(GameVisibility visibility) {
            String gameId = createPublicBasketballGameAndGetId(owner.tester());
            addTeam(gameId, followed);
            setVisibility(gameId, visibility);
            return gameId;
        }

        private String leagueGame() {
            String seasonId = leagues.createSeason(leagueId);
            String homeId = leagues.createTeam(seasonId, "Home");
            leagues.addMember(leagueId, followed.tester(), followed.id());
            leagues.addPlayerToTeam(homeId, leagues.memberId(leagueId, followed.id()));
            return leagues.scheduleGame(seasonId, homeId, leagues.createTeam(seasonId, "Away"), "PRIVATE");
        }

        private void involve(Account reader, FeedViewer viewer) {
            String privateGame = games.get(FeedGame.PRIVATE);
            switch (viewer) {
                case FOLLOWER, GAME_OWNER -> {}
                case FOLLOWER_IN_A_BLOCK_WITH_A_PARTICIPANT -> {
                    Account rival = account("game-reads-rival");
                    addTeam(games.get(FeedGame.PUBLIC), rival);
                    block(rival, reader);
                }
                case PARTICIPANT -> addTeam(privateGame, reader);
                case GAME_EDITOR ->
                    change(
                            owner,
                            "addGameEditor(input: { gameId: %s, userId: %d })".formatted(privateGame, reader.id()));
                case INVITED -> invite(reader, privateGame);
                case GROUP_MEMBER -> groups.addMember(groupId, reader.tester(), reader.id());
                case GROUP_ADMIN -> {
                    groups.addMember(groupId, reader.tester(), reader.id());
                    groups.changeRole(groupId, reader.id(), "ADMIN");
                }
                case LEAGUE_MEMBER -> leagues.addMember(leagueId, reader.tester(), reader.id());
                case LEAGUE_ADMIN -> {
                    leagues.addMember(leagueId, reader.tester(), reader.id());
                    leagues.changeRole(leagueId, reader.id(), "ADMIN");
                }
                case ORGANIZATION_ADMIN -> leagues.addOrgAdmin(organizationId, reader.tester(), reader.id());
            }
        }

        private void invite(Account invitee, String gameId) {
            change(owner, "sendGameInvitations(input: { gameId: %s, userIds: [%d] })".formatted(gameId, invitee.id()));
        }
    }

    @Test
    void joiningByInvitation_isNoChoiceForAGroupGame() {
        String gameId = groups.firstGameOwnedBy(owner.id(), groups.createGameSeries(groupId));

        assertThat(mutationTypename(owner, "updateGame(input: { id: %s, visibility: PROTECTED })".formatted(gameId)))
                .isEqualTo("InputError");

        setVisibility(gameId, GameVisibility.PUBLIC);
    }

    @Test
    void whoMayOpenTheGamesOfAFeed_isOneRead() {
        Account followed = account("game-reads-followed");
        Account reader = account("game-reads-reader");
        groups.addMember(groupId, reader.tester(), reader.id());
        followUser(reader.tester(), followed.id());

        for (int games = 1; games <= 3; games++) {
            groupGame(followed);
            int listed = games;
            assertThat(StatementCounter.preparedStatements(
                                    () -> assertThat(feed(reader, 10).size()).isEqualTo(listed))
                            .statements())
                    .filteredOn(statement -> statement.sql().contains("game_member"))
                    .hasSize(1);
        }
    }

    @Test
    void aGroupsGames_areFilteredByStatusAndDates_beforeThePageIsCut() {
        Instant start = Instant.now().plus(3, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
        String first = groupGameAt(start);
        String cancelled = groupGameAt(start);
        String second = groupGameAt(start);
        String later = groupGameAt(start.plusSeconds(60));
        change(owner, "cancelGame(input: { gameId: %s })".formatted(cancelled));

        Map<String, Object> page = groupGames("filter: { statuses: [SCHEDULED] }, first: 1");
        Map<String, Object> next = groupGames("filter: { statuses: [SCHEDULED] }, first: 1, after: \"%s\""
                .formatted(map(page.get("pageInfo")).get("endCursor")));

        assertThat(idsIn(page)).containsExactly(first);
        assertThat(idsIn(next)).containsExactly(second);
        assertThat(map(next.get("pageInfo"))).containsEntry("hasNextPage", true);
        assertThat(idsIn(groupGames("filter: { statuses: [CANCELLED, IN_PROGRESS] }, first: 10")))
                .containsExactly(cancelled);
        assertThat(idsIn(groupGames("filter: { startAfter: \"%s\" }, first: 10".formatted(start.plusSeconds(1)))))
                .containsExactly(later);
        assertThat(idsIn(groupGames("filter: { startBefore: \"%s\" }, first: 10".formatted(start))))
                .containsExactly(first, cancelled, second);
    }

    @ParameterizedTest
    @CsvSource({"leagueTeamId, 1", "divisionId, 1", "needsResult, true", "needsResult, false"})
    void whatOnlyALeagueHas_isNoFilterForAGroupsGames(String filter, String value) {
        String asked = "query { group(id: %s) { games(first: 10, filter: { %s }) { edges { node { id } } } } }";

        assertThat(errorClassifications(owner, asked.formatted(groupId, filter + ": " + value)))
                .containsExactly("BAD_REQUEST");
        assertThat(field(body(owner, asked.formatted(groupId, filter + ": null")), "group"))
                .containsKey("games");
    }

    @Test
    void aGroupsGames_refuseACursorOfAnotherOrder() {
        groupGameAt(Instant.now().plus(3, ChronoUnit.DAYS));
        Object cursor = map(groupGames("sort: CREATED_AT_DESC, first: 1").get("pageInfo"))
                .get("endCursor");

        assertThat(errorClassifications(
                        owner,
                        "query { group(id: %s) { games(sort: SCHEDULED_AT_ASC, first: 1, after: \"%s\") { edges { node { id } } } } }"
                                .formatted(groupId, cursor)))
                .containsExactly("BAD_REQUEST");
    }

    private Map<String, Object> groupGames(String arguments) {
        String document =
                "query { group(id: %s) { games(%s) { edges { node { id } } pageInfo { endCursor hasNextPage } } } }"
                        .formatted(groupId, arguments);
        return map(field(body(owner, document), "group").get("games"));
    }

    private String groupGameAt(Instant start) {
        String gameId = groups.firstGameOwnedBy(owner.id(), groups.createSeriesOfOneGame(groupId));
        change(
                owner,
                "updateGame(input: { id: %s, localStart: \"%s\" })"
                        .formatted(gameId, LeagueTestFixtures.newYorkClockTime(start)));
        return gameId;
    }

    private String groupGame(Account player) {
        String gameId = groups.firstGameOwnedBy(owner.id(), groups.createSeriesOfOneGame(groupId));
        addTeam(gameId, player);
        return gameId;
    }

    private void addTeam(String gameId, Account player) {
        change(owner, RosterMutations.addSide(gameId, "Team", player.id()));
    }

    private void setVisibility(String gameId, GameVisibility visibility) {
        change(owner, "updateGame(input: { id: %s, visibility: %s })".formatted(gameId, visibility));
    }

    private static void change(Account caller, String call) {
        assertThat(mutationTypename(caller, call)).endsWith("Response");
    }

    private <G extends Enum<G>> Set<G> opened(HttpGraphQlTester reader, Map<G, String> games) {
        return games.entrySet().stream()
                .filter(game -> canOpen(reader, game.getValue()))
                .map(Map.Entry::getKey)
                .collect(Collectors.toSet());
    }

    private boolean canOpen(HttpGraphQlTester reader, String gameId) {
        List<String> link = jdbcTemplate.queryForList(
                "SELECT share_token FROM game WHERE id = ? AND share_token IS NOT NULL",
                String.class,
                Long.parseLong(gameId));
        Map<String, Object> body = reader.document(
                        "query($id: ID!, $token: String) { game(id: $id, token: $token) { id } }")
                .variable("id", gameId)
                .variable("token", link.isEmpty() ? null : link.getFirst())
                .execute()
                .returnResponse()
                .toMap();
        Map<String, Object> data = map(body.get("data"));
        return data != null && data.get("game") != null;
    }

    private static <G extends Enum<G>> List<G> namesOf(List<String> gameIds, Map<G, String> games) {
        List<G> names = games.entrySet().stream()
                .filter(game -> gameIds.contains(game.getValue()))
                .map(Map.Entry::getKey)
                .toList();
        assertThat(names).as("every game once, and no other game").hasSize(gameIds.size());
        return names;
    }

    private static List<String> feed(Account reader) {
        return feed(reader, 2);
    }

    private static List<String> feed(Account reader, int pageSize) {
        List<String> ids = new ArrayList<>();
        String after = "";
        boolean hasNextPage = true;
        while (hasNextPage) {
            Map<String, Object> page = reader.tester()
                    .document("""
                            query { followingActivityFeed(first: %d%s) {
                              edges { node { id } }
                              pageInfo { endCursor hasNextPage }
                            } }
                            """.formatted(pageSize, after))
                    .execute()
                    .path("followingActivityFeed")
                    .entity(MAP)
                    .get();
            Map<String, Object> pageInfo = map(page.get("pageInfo"));
            hasNextPage = (Boolean) pageInfo.get("hasNextPage");
            assertThat(!hasNextPage || idsIn(page).size() == pageSize)
                    .as("a page before the last one is full")
                    .isTrue();
            ids.addAll(idsIn(page));
            after = ", after: \"%s\"".formatted(pageInfo.get("endCursor"));
        }
        return ids;
    }

    private static List<String> idsIn(Map<String, Object> connection) {
        return ((List<?>) connection.get("edges"))
                .stream()
                        .map(edge -> (String) map(map(edge).get("node")).get("id"))
                        .toList();
    }
}
