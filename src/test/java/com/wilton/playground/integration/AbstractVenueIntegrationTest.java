package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.shared.GameVisibility;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

abstract class AbstractVenueIntegrationTest extends AbstractGameRecordingIntegrationTest {

    static final String LOS_ANGELES = "America/Los_Angeles";
    static final String POINT_AND_ADDRESS =
            "name address { street city state postalCode country } coordinates { latitude longitude }";
    static final String PLACE = "court place { " + POINT_AND_ADDRESS + " venue { id " + POINT_AND_ADDRESS + " } }";

    /** The six mutations that take a place. */
    enum Way {
        CREATE,
        LOG,
        UPDATE,
        SCHEDULE,
        CREATE_SERIES,
        UPDATE_SERIES
    }

    Account owner;
    Account stranger;

    @BeforeEach
    void signIn() {
        owner = account("venue-owner");
        stranger = account("venue-stranger");
    }

    /** The call with {@code %s} where the place and the court go. */
    String call(Way way) {
        return switch (way) {
            case CREATE -> createCall(GameVisibility.PUBLIC);
            case LOG ->
                "logGame(input: "
                        + input(
                                TENNIS_SINGLES,
                                yesterdayInChicago(),
                                side(owner, me(), null),
                                side(owner, guest("Dave"), null),
                                "%s")
                        + ")";
            case UPDATE -> "updateGame(input: { id: " + created("description: \"To move\"") + ", %s })";
            case SCHEDULE -> "createScheduledGame(input: " + scheduledGame() + ")";
            case CREATE_SERIES -> seriesCall(group());
            case UPDATE_SERIES -> "updateGameSeries(input: { seriesId: " + series(group(), "court: null") + ", %s })";
        };
    }

    static String createCall(GameVisibility visibility) {
        return "createGame(input: { requestId: \"" + UUID.randomUUID() + "\", localStart: \"" + tomorrow()
                + "T18:00\", timeZone: \"UTC\", sport: " + TENNIS_SINGLES + ", visibility: " + visibility + ", %s })";
    }

    String scheduledGame() {
        LeagueTestFixtures leagues = new LeagueTestFixtures(owner.tester());
        String leagueId = leagues.createLeague(leagues.createOrganization("Venue Org"), "Venue League", "PUBLIC");
        String seasonId = leagues.createSeason(leagueId);
        return "{ leagueId: %s, seasonId: %s, homeTeamId: %s, awayTeamId: %s, localStart: \"2030-01-08T19:00\", "
                        .formatted(
                                leagueId,
                                seasonId,
                                leagues.createTeam(seasonId, "Home"),
                                leagues.createTeam(seasonId, "Away"))
                + "%s }";
    }

    String group() {
        return new GroupTestFixtures(owner.tester()).createGroup("Evening Singles");
    }

    private static String seriesCall(String groupId) {
        return "createGameSeries(input: { groupId: " + groupId
                + ", recurrence: { byDay: [MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY, SATURDAY, SUNDAY] }, dtstart: \""
                + LocalDateTime.of(tomorrow(), LocalTime.of(19, 0))
                + "\", durationMinutes: 90, gameDefaults: " + TENNIS_SINGLES + ", %s })";
    }

    String series(String groupId, String place) {
        Map<String, Object> answer = mutation(
                owner, seriesCall(groupId).formatted(place), "... on CreateGameSeriesResponse { series { id } }");
        assertThat(answer).containsEntry("__typename", "CreateGameSeriesResponse");
        return (String) map(answer.get("series")).get("id");
    }

    String created(String details) {
        return created(details, GameVisibility.PUBLIC);
    }

    String created(String details, GameVisibility visibility) {
        Map<String, Object> answer =
                mutation(owner, createCall(visibility).formatted(details), "... on CreateGameResponse { game { id } }");
        assertThat(answer).containsEntry("__typename", "CreateGameResponse");
        return (String) map(answer.get("game")).get("id");
    }

    void addPlayer(String gameId, Account player) {
        change(
                owner,
                "addGameParticipant(input: { individual: { gameId: %s, userId: %s } })".formatted(gameId, player.id()));
    }

    static String at(String venueId) {
        return "place: { venueId: " + venueId + " }";
    }

    static void change(Account caller, String call) {
        assertThat(mutationTypename(caller, call)).endsWith("Response");
    }

    static Map<String, Object> read(HttpGraphQlTester reader, String gameId) {
        return reader.document("query { game(id: %s) { timeZone localStart %s } }".formatted(gameId, PLACE))
                .execute()
                .path("game")
                .entity(MAP)
                .get();
    }

    static LocalDate tomorrow() {
        return LocalDate.now(ZoneId.of(LOS_ANGELES)).plusDays(1);
    }
}
