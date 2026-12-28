package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class MovedGameIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String LOS_ANGELES = """
            { own: {
              name: "Court"
              address: { street: "2 West St", city: "Test City", postalCode: "12345", country: "US" }
              coordinates: { latitude: 34.05, longitude: -118.24 }
            } }""";

    private Account mover;
    private Account player;

    @BeforeEach
    void signIn() {
        mover = account("moved-game-mover");
        player = account("moved-game-player");
    }

    @Test
    void theOtherPlayersOfAPickupGame_hearOnceThatItMoved_andWhenItWasBefore() {
        String gameId = pickupGameWithMoverPlayerAndGuest();

        Game moved = update(gameId, "localStart: \"2026-04-02T20:00\"");

        assertThat(moved.start()).isEqualTo(Instant.parse("2026-04-02T20:00:00Z"));
        assertOnlyThePlayerHears(gameId, "2026-04-01T18:00:00Z");
    }

    @Test
    void aGameOfAGroup_isMovedToTheNextDay_keepsItsLength_andItsPlayerHears() {
        GroupTestFixtures groups = new GroupTestFixtures(mover.tester());
        String groupId = groups.createGroup("Moved Group");
        groups.addGroupMember(groupId, player.id());
        String gameId = gameFromSeries(mover, groups.createSinglesSeries(groupId));
        assertThat(mutationTypename(
                        mover,
                        "addGameParticipant(input: { individual: { gameId: %s, userId: %d } })"
                                .formatted(gameId, player.id())))
                .isEqualTo("AddGameParticipantResponse");
        Game before = update(gameId, "description: \"Bring water\"");
        assertThat(before.length()).isEqualTo(Duration.ofMinutes(90));

        Game moved = update(
                gameId, "localStart: \"%s\"".formatted(before.localStart().plusDays(1)));

        assertThat(moved.localStart()).isEqualTo(before.localStart().plusDays(1));
        assertThat(moved.length()).isEqualTo(Duration.ofMinutes(90));
        assertOnlyThePlayerHears(gameId, before.start().toString());
    }

    @Test
    void anAdminOfTheLeagueWhoDoesNotOwnTheGame_movesIt_andItsPlayerHears() {
        Account scheduler = account("moved-game-scheduler");
        LeagueTestFixtures leagues = new LeagueTestFixtures(scheduler.tester());
        String leagueId = leagues.createLeague(leagues.createOrganization("Moved Org"), "Moved League", "PUBLIC");
        leagues.addMember(leagueId, mover.tester(), mover.id());
        leagues.addMember(leagueId, player.tester(), player.id());
        String seasonId = leagues.createSeason(leagueId);
        String redsId = leagues.createTeam(seasonId, "Reds");
        String bluesId = leagues.createTeam(seasonId, "Blues");
        leagues.addPlayerToTeam(redsId, leagues.leaguePlayerId(leagueId, mover.id()));
        leagues.addPlayerToTeam(bluesId, leagues.leaguePlayerId(leagueId, player.id()));
        Instant start = Instant.parse("2030-01-01T18:00:00Z");
        String gameId = leagues.scheduleGame(leagueId, seasonId, redsId, bluesId, "PUBLIC", start);
        leagues.promoteToAdmin(leagueId, mover.id());

        update(gameId, "localStart: \"2030-01-02T13:00\"");

        assertOnlyThePlayerHears(gameId, start.toString());
    }

    @Test
    void aNewPlaceInAnotherZone_isToldWithoutAPreviousStart_becauseTheClockTimeStays() {
        String gameId = pickupGameWithMoverPlayerAndGuest();

        Game moved = update(gameId, "place: " + LOS_ANGELES);

        assertThat(moved.localStart()).isEqualTo(LocalDateTime.parse("2026-04-01T18:00"));
        assertThat(moved.start()).isEqualTo(Instant.parse("2026-04-02T01:00:00Z"));
        assertOnlyThePlayerHears(gameId, null);
    }

    @Test
    void theSameStartAndPlaceAgain_tellNobody() {
        String gameId = pickupGameWithMoverPlayerAndGuest();
        update(gameId, "place: " + LOS_ANGELES);

        update(gameId, "localStart: \"2026-04-01T18:00\", place: " + LOS_ANGELES);

        assertOnlyThePlayerHears(gameId, null);
    }

    private String pickupGameWithMoverPlayerAndGuest() {
        Sides sides = plannedTeams(mover, "basketball", "{ format: FIVE_ON_FIVE }", "PUBLIC");
        for (String onTheTeam : List.of(
                "addUserToTeamInstance(input: { teamInstanceId: %d, userId: %d })".formatted(sides.first(), mover.id()),
                "addUserToTeamInstance(input: { teamInstanceId: %d, userId: %d })"
                        .formatted(sides.second(), player.id()),
                "addGuestToTeamInstance(input: { teamInstanceId: %d, displayName: \"Dave\" })"
                        .formatted(sides.second()))) {
            assertThat(mutationTypename(mover, onTheTeam)).endsWith("Response");
        }
        return sides.gameId();
    }

    private Game update(String gameId, String change) {
        Map<String, Object> answer = mutation(
                mover,
                "updateGame(input: { id: %s, %s })".formatted(gameId, change),
                "... on UpdateGameResponse { game { startDate endDate localStart } }");
        assertThat(answer).containsEntry("__typename", "UpdateGameResponse");
        Map<String, Object> game = map(answer.get("game"));
        String end = (String) game.get("endDate");
        return new Game(
                Instant.parse((String) game.get("startDate")),
                end == null ? null : Instant.parse(end),
                LocalDateTime.parse((String) game.get("localStart")));
    }

    private void assertOnlyThePlayerHears(String gameId, String previousStartDate) {
        awaitEventPublicationsDrained();
        assertThat(jdbcTemplate.queryForList(
                        "select user_id from notification where template = 'GAME_RESCHEDULED'", Long.class))
                .containsExactly(player.id());
        Map<String, Object> notification =
                player
                        .tester()
                        .document("""
                        query { notifications(first: 20) { edges { node {
                          __typename ... on GameRescheduledNotification { game { id } previousStartDate }
                        } } } }""")
                        .execute()
                        .path("notifications.edges[*].node")
                        .entityList(MAP)
                        .get()
                        .stream()
                        .filter(node -> "GameRescheduledNotification".equals(node.get("__typename")))
                        .findFirst()
                        .orElseThrow();
        assertThat(notification)
                .containsEntry("game", Map.of("id", gameId))
                .containsEntry("previousStartDate", previousStartDate);
    }

    private record Game(Instant start, Instant end, LocalDateTime localStart) {

        Duration length() {
            return Duration.between(start, end);
        }
    }
}
