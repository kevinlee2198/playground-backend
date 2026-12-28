package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.league.casual.service.OccurrenceNotificationService;
import com.wilton.playground.league.casual.service.dto.OccurrenceNotificationUnit;
import com.wilton.playground.league.casual.service.dto.OccurrenceNotificationUnit.Unmaterialized;
import com.wilton.playground.league.shared.service.ReminderWindows;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class GameSeriesPlaceIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String NEW_YORK = "America/New_York";
    private static final String CHICAGO = "America/Chicago";
    private static final String LOS_ANGELES = "America/Los_Angeles";

    private static final String REC_CENTER = placeInput("Rec Center", 40.71, -74.0);
    private static final String BEACH_HALL = placeInput("Beach Hall", 34.05, -118.24);

    @Autowired
    private OccurrenceNotificationService occurrenceNotificationService;

    private Account admin;
    private Account member;
    private String groupId;
    private LocalDate today;

    @BeforeEach
    void setUpGroup() {
        admin = account("series-place-admin");
        member = account("series-place-member");
        GroupTestFixtures groups = new GroupTestFixtures(admin.tester());
        groupId = groups.createGroup("Evening Singles");
        groups.addGroupMember(groupId, member.id());
        today = LocalDate.now(ZoneId.of(NEW_YORK));
    }

    @Test
    void aGameMadeFromASeries_hasItsPlaceAndCourt() {
        String seriesId = everyEvening("place: %s, court: \"Court 1\"".formatted(BEACH_HALL));

        String gameId = gameOn(seriesId, today.plusDays(2));

        assertThat(game(gameId)).isEqualTo(evening(today.plusDays(2), "Beach Hall", "Court 1", LOS_ANGELES));
    }

    @Test
    void everythingOfOneDate_isAtTheClockTimeOfThePlace_notOfTheGroup() {
        LocalDateTime anHourAgoInNewYork =
                LocalDateTime.now(ZoneId.of(NEW_YORK)).minusHours(1).truncatedTo(ChronoUnit.MINUTES);
        LocalDate date = anHourAgoInNewYork.toLocalDate();
        Instant start = anHourAgoInNewYork.atZone(ZoneId.of(LOS_ANGELES)).toInstant();
        String seriesId = series("{}", anHourAgoInNewYork, "place: " + BEACH_HALL);

        assertThat(startsOf(seriesId, date)).containsExactly(start.toString());
        assertThat(http("GET", CalendarFeedUrls.groupFeedPath(member.tester(), groupId))
                        .body())
                .contains("\r\nDTSTART:"
                        + DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'")
                                .withZone(ZoneOffset.UTC)
                                .format(start)
                        + "\r\n")
                .contains("LOCATION:Beach Hall");
        OccurrenceNotificationUnit reminder = new Unmaterialized(Long.valueOf(seriesId), date);
        Instant firstReminder = start.minus(ReminderWindows.REMINDER_LEAD);
        assertThat(occurrenceNotificationService.findDueReminders(firstReminder))
                .contains(reminder);
        assertThat(occurrenceNotificationService.findDueReminders(firstReminder.minusSeconds(1)))
                .doesNotContain(reminder);
        assertThat(mutationTypename(
                        member,
                        "upsertOccurrenceRsvp(input: { seriesId: %s, occurrenceDate: \"%s\", answer: YES })"
                                .formatted(seriesId, date)))
                .isEqualTo("UpsertOccurrenceRsvpResponse");
        assertThat(startOf(gameOn(seriesId, date))).isEqualTo(start.toString());
    }

    @Test
    void aSeriesWhosePointIsTakenAway_goesBackToTheZoneOfItsGroup_andFollowsItFromThen() {
        String seriesId = everyEvening("place: " + BEACH_HALL);
        assertThat(startsOf(seriesId, today.plusDays(3))).containsExactly(eveningStart(today.plusDays(3), LOS_ANGELES));

        update(seriesId, "place: { own: { name: \"Somewhere else\" } }");

        assertThat(startsOf(seriesId, today.plusDays(3))).containsExactly(eveningStart(today.plusDays(3), NEW_YORK));

        assertThat(mutationTypename(
                        admin, "updateGroup(input: { groupId: %s, timezone: \"%s\" })".formatted(groupId, CHICAGO)))
                .isEqualTo("UpdateGroupResponse");

        assertThat(startsOf(seriesId, today.plusDays(3))).containsExactly(eveningStart(today.plusDays(3), CHICAGO));
    }

    @Test
    void aPlaceThatIsSent_clearsTheCourt_andACourtNeedsAPlace() {
        String seriesId = everyEvening("place: %s, court: \"Court 1\"".formatted(REC_CENTER));

        update(seriesId, "place: " + BEACH_HALL);
        assertThat(placeOfSeries(seriesId))
                .containsEntry("court", null)
                .containsEntry("place", Map.of("name", "Beach Hall"));

        update(seriesId, "place: null");
        assertThat(placeOfSeries(seriesId)).containsEntry("court", null).containsEntry("place", null);
        assertRefused(admin, "updateGameSeries(input: { seriesId: %s, court: \"Court 1\" })".formatted(seriesId));
    }

    private static String placeInput(String name, double latitude, double longitude) {
        return """
                { own: {
                  name: "%s"
                  address: { street: "2 West St", city: "Test City", country: "US" }
                  coordinates: { latitude: %s, longitude: %s }
                } }""".formatted(name, latitude, longitude);
    }

    private String everyEvening(String place) {
        return series(
                "{ byDay: [MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY, SATURDAY, SUNDAY] }",
                today.minusDays(2).atTime(19, 0),
                place);
    }

    private String series(String recurrence, LocalDateTime dtstart, String place) {
        Map<String, Object> created = mutation(
                admin,
                "createGameSeries(input: { groupId: %s, recurrence: %s, dtstart: \"%s\", durationMinutes: 90, gameDefaults: { tennis: { format: SINGLES } }, %s })"
                        .formatted(groupId, recurrence, dtstart, place),
                "... on CreateGameSeriesResponse { series { id } }");
        return (String) map(created.get("series")).get("id");
    }

    private void update(String seriesId, String change) {
        assertThat(mutationTypename(admin, "updateGameSeries(input: { seriesId: %s, %s })".formatted(seriesId, change)))
                .isEqualTo("UpdateGameSeriesResponse");
    }

    private String gameOn(String seriesId, LocalDate date) {
        Map<String, Object> created = mutation(
                member,
                "createGameFromSeriesOccurrence(input: { seriesId: %s, occurrenceDate: \"%s\" })"
                        .formatted(seriesId, date),
                "... on CreateGameFromSeriesOccurrenceResponse { game { id } }");
        return (String) map(created.get("game")).get("id");
    }

    private void assertDone(String call) {
        assertThat(mutationTypename(member, call)).endsWith("Response");
    }

    private List<String> startsOf(String seriesId, LocalDate date) {
        return member.tester()
                .document("""
                        query { group(idOrSlug: "%s") { series(id: %s) {
                          upcomingOccurrences(from: "%s", to: "%s") { startInstant }
                        } } }
                        """.formatted(groupId, seriesId, date, date))
                .execute()
                .path("group.series.upcomingOccurrences[*].startInstant")
                .entityList(String.class)
                .get();
    }

    private Map<String, Object> placeOfSeries(String seriesId) {
        return member.tester()
                .document("query { group(idOrSlug: \"%s\") { series(id: %s) { place { name } court } } }"
                        .formatted(groupId, seriesId))
                .execute()
                .path("group.series")
                .entity(MAP)
                .get();
    }

    private PlannedGame game(String gameId) {
        Map<String, Object> game = gameFields(gameId);
        return new PlannedGame(
                (String) map(game.get("place")).get("name"),
                (String) game.get("court"),
                (String) game.get("timeZone"),
                (String) game.get("localStart"),
                (String) game.get("startDate"));
    }

    private String startOf(String gameId) {
        return (String) gameFields(gameId).get("startDate");
    }

    private Map<String, Object> gameFields(String gameId) {
        return member.tester()
                .document("query { game(id: %s) { place { name } court timeZone localStart startDate } }"
                        .formatted(gameId))
                .execute()
                .path("game")
                .entity(MAP)
                .get();
    }

    private static PlannedGame evening(LocalDate date, String place, String court, String timeZone) {
        return new PlannedGame(place, court, timeZone, date + "T19:00", eveningStart(date, timeZone));
    }

    private static String eveningStart(LocalDate date, String timeZone) {
        return date.atTime(LocalTime.of(19, 0))
                .atZone(ZoneId.of(timeZone))
                .toInstant()
                .toString();
    }

    private record PlannedGame(String place, String court, String timeZone, String localStart, String startDate) {}
}
