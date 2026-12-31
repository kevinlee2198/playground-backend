package com.wilton.playground.integration;

import static com.wilton.playground.integration.CalendarFeedUrls.leagueFeedPath;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class ClosedLeagueGamesIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String STATS = "basketballStats";
    private static final String MEMBER_SUB = "closed-league-member";
    private static final String STAND_IN_SUB = "closed-league-stand-in";
    private static final String STRANGER_SUB = "closed-league-stranger";

    private Account admin;
    private Account player;
    private Account member;
    private Account standIn;
    private Account stranger;
    private LeagueTestFixtures leagues;
    private String leagueId;
    private String seasonId;
    private String homeId;
    private String awayId;
    private String gameId;

    @BeforeEach
    void playAPublicGameOfAnOpenLeague() {
        admin = account("closed-league-admin");
        player = account("closed-league-player");
        member = account(MEMBER_SUB);
        standIn = account(STAND_IN_SUB);
        stranger = account(STRANGER_SUB);
        leagues = new LeagueTestFixtures(admin.tester());
        leagueId = leagues.createLeague(leagues.createOrganization("Closing"), "Closing League", "PUBLIC");
        seasonId = leagues.createSeason(leagueId);
        homeId = leagues.createTeam(seasonId, "Home");
        awayId = leagues.createTeam(seasonId, "Away");
        for (Account inside : List.of(player, member)) {
            leagues.addMember(leagueId, inside.tester(), inside.id());
        }
        leagues.addPlayerToTeam(homeId, leagues.memberId(leagueId, player.id()));
        gameId = leagues.scheduleGame(seasonId, homeId, awayId, "PUBLIC");
        change(admin, RosterMutations.addToTeam(gameId, leagues.sideId(gameId, "Away"), standIn.id()));
        change(admin, "startGame(input: { id: %s })".formatted(gameId));
        saveOwnStats(player, StatsMutation.BASKETBALL, gameId, "assists: 2");
        for (Account follower : List.of(member, standIn, stranger)) {
            followUser(follower.tester(), player.id());
        }
    }

    @Test
    void aMember_opensAPrivateGameOfTheLeague_andSomebodyWhoLeftDoesNot() {
        String privateGame = leagues.scheduleGame(seasonId, homeId, awayId, "PRIVATE");

        assertThat(opens(member.tester(), privateGame)).isTrue();
        assertThat(opens(stranger.tester(), privateGame)).isFalse();

        leagues.removeMember(leagueId, member.id());

        assertThat(opens(member.tester(), privateGame)).isFalse();
    }

    @Test
    void aLeagueThatCloses_takesItsGamesFromEverybodyOutside_untilItOpensAgain() {
        String publicCalendar = leagueFeedPath(graphQlTester, leagueId);
        for (HttpGraphQlTester outside : List.of(stranger.tester(), graphQlTester)) {
            assertThat(placesThatShowTheGame(outside)).containsExactly("game", "discover", "profile", "statistics");
        }
        assertThat(feedHoldsTheGame(stranger)).isTrue();
        assertThat(calendarHoldsTheGame(publicCalendar)).isTrue();

        setLeague("UNLISTED");

        for (HttpGraphQlTester outside : List.of(stranger.tester(), graphQlTester)) {
            assertThat(placesThatShowTheGame(outside)).isEmpty();
        }
        assertThat(feedHoldsTheGame(stranger)).isFalse();
        assertThat(calendarHoldsTheGame(publicCalendar)).isFalse();

        setLeague("PUBLIC");

        assertThat(placesThatShowTheGame(graphQlTester)).containsExactly("game", "discover", "profile", "statistics");
        assertThat(calendarHoldsTheGame(publicCalendar)).isTrue();
    }

    @Test
    void aLeagueThatCloses_keepsItsGamesForThoseInside_butNotInThePublicList() {
        setLeague("UNLISTED");

        for (Account inside : List.of(member, standIn, player, admin)) {
            assertThat(placesThatShowTheGame(inside.tester())).containsExactly("game", "profile", "statistics");
        }
        for (Account inside : List.of(member, standIn)) {
            assertThat(feedHoldsTheGame(inside)).isTrue();
        }
        assertThat(calendarHoldsTheGame(leagueFeedPath(member.tester(), leagueId)))
                .isTrue();
        assertThat(member.tester()
                        .document(
                                "{ league(idOrSlug: \"%s\") { season(id: %s) { games(first: 5) { edges { node { id } } } } } }"
                                        .formatted(leagueId, seasonId))
                        .execute()
                        .path("league.season.games.edges[*].node.id")
                        .entityList(String.class)
                        .get())
                .containsExactly(gameId);
    }

    @Test
    void aStandIn_learnsThatTheGameBelongsToASeason_andNotOfWhichLeague() {
        setLeague("UNLISTED");
        GroupTestFixtures groups = new GroupTestFixtures(admin.tester());
        String groupGame = groups.firstGameOwnedBy(admin.id(), groups.createGameSeries(groups.createGroup("Pickup")));
        String ownGame = createPublicBasketballGameAndGetId(admin.tester());

        assertThat(read(standIn, gameId, "belongsTo visibility league { id } season { id }"))
                .containsEntry("belongsTo", "SEASON")
                .containsEntry("visibility", "PRIVATE")
                .containsEntry("league", null)
                .containsEntry("season", null);
        assertThat(read(member, gameId, "belongsTo league { id }"))
                .containsEntry("belongsTo", "SEASON")
                .containsEntry("league", Map.of("id", leagueId));
        assertThat(read(admin, groupGame, "belongsTo")).containsEntry("belongsTo", "GROUP");
        assertThat(read(admin, ownGame, "belongsTo")).containsEntry("belongsTo", "NOTHING");
    }

    @Test
    void aStandIn_learnsNotWhichTeamsOfTheLeaguePlay_onceItCloses() {
        assertThat(leagueTeamsReadBy(standIn)).containsExactlyInAnyOrder(homeId, awayId);

        setLeague("UNLISTED");

        assertThat(leagueTeamsReadBy(standIn)).hasSize(2).containsOnlyNulls();
        assertThat(leagueTeamsReadBy(member)).containsExactlyInAnyOrder(homeId, awayId);
    }

    @Test
    void whoeverChangesTheVisibility_isAnsweredWithWhoSeesTheGameNow() {
        assertThat(visibilityAfter("PRIVATE")).isEqualTo("PRIVATE");
        assertThat(visibilityAfter("PUBLIC")).isEqualTo("PUBLIC");

        setLeague("UNLISTED");

        assertThat(visibilityAfter("PRIVATE")).isEqualTo("PRIVATE");
        assertThat(visibilityAfter("PUBLIC")).isEqualTo("PRIVATE");
        setLeague("PUBLIC");
        assertThat(read(stranger, gameId, "visibility")).containsEntry("visibility", "PUBLIC");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "... on GameChangedEvent { game { id revision } }",
                "... on GameStatsChangedEvent { stats { basketball { assists } } }"
            })
    void aLeagueThatCloses_endsTheOpenPagesOfEverybodyOutside_andNobodyElses(String selection) {
        long before = gameRevision(admin.tester(), gameId);

        try (GameEventFeed ofTheStranger =
                        GameEventFeed.listening(authenticatedWsTester(STRANGER_SUB), gameId, selection);
                GameEventFeed ofAVisitor = GameEventFeed.listening(unauthenticatedWsTester(), gameId, selection);
                GameEventFeed ofAMember =
                        GameEventFeed.listening(authenticatedWsTester(MEMBER_SUB), gameId, selection);
                GameEventFeed ofAStandIn =
                        GameEventFeed.listening(authenticatedWsTester(STAND_IN_SUB), gameId, selection)) {
            setLeague("UNLISTED");

            for (GameEventFeed outside : List.of(ofTheStranger, ofAVisitor)) {
                assertThat(GameEventFeed.classificationOf(outside.failure())).isEqualTo("FORBIDDEN");
            }
            for (GameEventFeed inside : List.of(ofAMember, ofAStandIn)) {
                assertThat(inside.next()).containsEntry("__typename", GameEventFeed.GAME_CHANGED);
            }
            saveOwnStats(player, StatsMutation.BASKETBALL, gameId, "assists: 3");
            for (GameEventFeed inside : List.of(ofAMember, ofAStandIn)) {
                assertThat(inside.next()).containsEntry("__typename", GameEventFeed.STATS_CHANGED);
            }
        }
        assertThat(gameRevision(admin.tester(), gameId)).isEqualTo(before);
    }

    private void setLeague(String visibility) {
        change(admin, "updateLeague(input: { leagueId: %s, visibility: %s })".formatted(leagueId, visibility));
    }

    private List<Object> leagueTeamsReadBy(Account reader) {
        return listOf(read(reader, gameId, "sides { leagueTeam { id } }").get("sides")).stream()
                .map(side -> map(side.get("leagueTeam")))
                .map(team -> team == null ? null : team.get("id"))
                .toList();
    }

    private Object visibilityAfter(String chosen) {
        Map<String, Object> answer = mutation(
                admin,
                "updateGame(input: { id: %s, visibility: %s })".formatted(gameId, chosen),
                "... on UpdateGameResponse { game { visibility } }");
        return map(answer.get("game")).get("visibility");
    }

    private List<String> placesThatShowTheGame(HttpGraphQlTester reader) {
        List<String> places = new ArrayList<>();
        if (opens(reader, gameId)) {
            places.add("game");
        }
        if (listed(reader, "sportType: BASKETBALL").contains(gameId)) {
            places.add("discover");
        }
        if (listed(reader, "userId: " + player.id()).contains(gameId)) {
            places.add("profile");
        }
        if (statGameIds(reader, STATS, null, List.of(player.id().toString()), null)
                .contains(gameId)) {
            places.add("statistics");
        }
        return places;
    }

    private static List<String> listed(HttpGraphQlTester reader, String filter) {
        return reader.document("{ games(input: { %s }, first: 10) { edges { node { id } } } }".formatted(filter))
                .execute()
                .path("games.edges[*].node.id")
                .entityList(String.class)
                .get();
    }

    private boolean feedHoldsTheGame(Account follower) {
        return follower.tester()
                .document("{ followingActivityFeed(first: 10) { edges { node { id } } } }")
                .execute()
                .path("followingActivityFeed.edges[*].node.id")
                .entityList(String.class)
                .get()
                .contains(gameId);
    }

    private boolean calendarHoldsTheGame(String path) {
        return http("GET", path).body().contains("/game/" + gameId + "\r\n");
    }

    private static boolean opens(HttpGraphQlTester reader, String gameId) {
        Map<String, Object> data = map(reader.document("{ game(id: %s) { id } }".formatted(gameId))
                .execute()
                .returnResponse()
                .toMap()
                .get("data"));
        return data != null && data.get("game") != null;
    }

    private static Map<String, Object> read(Account reader, String gameId, String selection) {
        return reader.tester()
                .document("{ game(id: %s) { %s } }".formatted(gameId, selection))
                .execute()
                .path("game")
                .entity(MAP)
                .get();
    }

    private static void change(Account caller, String call) {
        assertThat(mutationTypename(caller, call)).endsWith("Response");
    }
}
