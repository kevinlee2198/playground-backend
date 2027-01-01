package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.shared.GameVisibility;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

abstract class AbstractVenueIntegrationTest extends AbstractGameRecordingIntegrationTest {

    static final String LOS_ANGELES = "America/Los_Angeles";
    static final String POINT_AND_ADDRESS =
            "name address { street city state postalCode country } coordinates { latitude longitude }";
    static final String PLACE = "court place { " + POINT_AND_ADDRESS + " venue { id " + POINT_AND_ADDRESS + " } }";

    enum Way {
        CREATE,
        LOG,
        UPDATE,
        SCHEDULE,
        PUBLISH_A_SCHEDULE,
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
            case PUBLISH_A_SCHEDULE -> aScheduleOfOneGame();
            case CREATE_SERIES -> seriesCall(group());
            case UPDATE_SERIES -> "updateGameSeries(input: { seriesId: " + series(group(), "court: null") + ", %s })";
        };
    }

    static String createCall(GameVisibility visibility) {
        return "createGame(input: { requestId: \"" + UUID.randomUUID() + "\", localStart: \"" + tomorrow()
                + "T18:00\", timeZone: \"UTC\", sport: " + TENNIS_SINGLES + ", visibility: " + visibility + ", %s })";
    }

    private String scheduledGame() {
        LeagueTestFixtures leagues = new LeagueTestFixtures(owner.tester());
        String seasonId = season(leagues);
        return "{ seasonId: %s, homeTeamId: %s, awayTeamId: %s, localStart: \"2030-01-08T19:00\", "
                        .formatted(seasonId, leagues.createTeam(seasonId, "Home"), leagues.createTeam(seasonId, "Away"))
                + "%s }";
    }

    private String aScheduleOfOneGame() {
        LeagueTestFixtures leagues = new LeagueTestFixtures(owner.tester());
        String seasonId = season(leagues);
        return LeagueTestFixtures.publishSchedule(
                seasonId,
                "%s,",
                List.of(LeagueTestFixtures.scheduleRow(
                        leagues.createTeam(seasonId, "Home"),
                        leagues.createTeam(seasonId, "Away"),
                        LocalDateTime.of(2030, 1, 8, 19, 0))));
    }

    private static String season(LeagueTestFixtures leagues) {
        return leagues.createSeason(
                leagues.createLeague(leagues.createOrganization("Venue Org"), "Venue League", "PUBLIC"));
    }

    String group() {
        return groups().createGroup("Evening Singles");
    }

    GroupTestFixtures groups() {
        return new GroupTestFixtures(owner.tester());
    }

    private static String seriesCall(String groupId) {
        return GroupTestFixtures.everyDayFrom(
                groupId, tomorrow().atTime(19, 0), "gameDefaults: " + TENNIS_SINGLES + ", %s");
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

    void addAthlete(String gameId, Account athlete) {
        change(owner, RosterMutations.addToSingles(gameId, athlete.id()));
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
