package com.wilton.playground.integration;

import static com.wilton.playground.integration.StatsTestClient.assertAssistsSaved;
import static com.wilton.playground.integration.StatsTestClient.saveAssists;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class GameSeriesIntegrationTest extends AbstractIntegrationTest {

    private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");

    private HttpGraphQlTester admin;
    private HttpGraphQlTester member;
    private HttpGraphQlTester otherMember;
    private HttpGraphQlTester stranger;
    private Long memberId;
    private Long otherMemberId;
    private String groupId;
    private LocalDate today;

    @BeforeEach
    void setUpGroup() {
        admin = authenticatedTester("series-admin");
        provisionUser(admin);
        member = authenticatedTester("series-member");
        provisionUser(member);
        memberId = getCurrentUserId(member);
        otherMember = authenticatedTester("series-other-member");
        provisionUser(otherMember);
        otherMemberId = getCurrentUserId(otherMember);
        stranger = authenticatedTester("series-stranger");
        provisionUser(stranger);

        groupId = new GroupTestFixtures(admin).createGroup("Weekly Hoops");
        addMember(memberId);
        addMember(otherMemberId);
        today = LocalDate.now(NEW_YORK);
    }

    private void addMember(Long userId) {
        admin.document("""
                        mutation {
                          addGroupMember(input: { groupId: %s, recipient: { userId: %d } }) {
                            __typename
                          }
                        }
                        """.formatted(groupId, userId))
                .execute()
                .path("addGroupMember.__typename")
                .entity(String.class)
                .isEqualTo("AddGroupMemberResponse");
    }

    private String createBasketballSeries(HttpGraphQlTester tester, String expectedTypename) {
        String dtstart = dtstartAt(today.minusWeeks(2));
        var response = tester.document("""
                        mutation {
                          createGameSeries(input: {
                            groupId: %s, name: "Weekly Run", recurrence: {}, dtstart: "%s",
                            durationMinutes: 90, place: { own: { name: "Rec Center" } },
                            gameDefaults: { basketball: { format: FIVE_ON_FIVE, periods: 4 } }
                          }) {
                            __typename
                            ... on CreateGameSeriesResponse { series { id } }
                          }
                        }
                        """.formatted(groupId, dtstart)).execute();
        response.path("createGameSeries.__typename").entity(String.class).isEqualTo(expectedTypename);
        return "CreateGameSeriesResponse".equals(expectedTypename)
                ? response.path("createGameSeries.series.id")
                        .entity(String.class)
                        .get()
                : null;
    }

    private String materialize(HttpGraphQlTester tester, String seriesId, LocalDate date, boolean expectCreated) {
        return tester.document("""
                        mutation {
                          createGameFromSeriesOccurrence(input: { seriesId: %s, occurrenceDate: "%s" }) {
                            __typename
                            ... on CreateGameFromSeriesOccurrenceResponse { created game { id } }
                          }
                        }
                        """.formatted(seriesId, date))
                .execute()
                .path("createGameFromSeriesOccurrence.created")
                .entity(Boolean.class)
                .isEqualTo(expectCreated)
                .path("createGameFromSeriesOccurrence.game.id")
                .entity(String.class)
                .get();
    }

    @Test
    void seriesLifecycle_occurrences_skipDates_andAdminOnlyWrites() {
        String seriesId = createBasketballSeries(admin, "CreateGameSeriesResponse");

        createBasketballSeries(member, "InsufficientGroupRoleError");
        createBasketballSeries(stranger, "GroupNotFoundError");

        admin.document("""
                        mutation {
                          addGameSeriesSkipDate(input: { seriesId: %s, date: "%s" }) { __typename }
                        }
                        """.formatted(seriesId, today.plusWeeks(1)))
                .execute()
                .path("addGameSeriesSkipDate.__typename")
                .entity(String.class)
                .isEqualTo("AddGameSeriesSkipDateResponse");

        String occurrencesQuery = """
                query {
                  group(idOrSlug: "%s") {
                    gameSeries(first: 10) {
                      edges { node { id upcomingOccurrences(from: "%s", to: "%s") {
                        localOccurrenceDate isSkipped startInstant
                      } } }
                    }
                  }
                }
                """.formatted(groupId, today.minusWeeks(2), today.plusWeeks(1));
        List<String> dates = member.document(occurrencesQuery)
                .execute()
                .path("group.gameSeries.edges[0].node.upcomingOccurrences[*].localOccurrenceDate")
                .entityList(String.class)
                .get();
        assertThat(dates)
                .containsExactly(
                        today.minusWeeks(2).toString(),
                        today.minusWeeks(1).toString(),
                        today.toString(),
                        today.plusWeeks(1).toString());
        member.document(occurrencesQuery)
                .execute()
                .path("group.gameSeries.edges[0].node.upcomingOccurrences[3].isSkipped")
                .entity(Boolean.class)
                .isEqualTo(true)
                .path("group.gameSeries.edges[0].node.upcomingOccurrences[2].startInstant")
                .entity(String.class)
                .isEqualTo(ZonedDateTime.of(today, LocalTime.of(18, 0), NEW_YORK)
                        .toInstant()
                        .toString());

        member.document("""
                        mutation { endGameSeries(seriesId: %s) { __typename } }
                        """.formatted(seriesId))
                .execute()
                .path("endGameSeries.__typename")
                .entity(String.class)
                .isEqualTo("InsufficientGroupRoleError");
    }

    @Test
    void memberMaterializes_idempotently_andGroupMembersButNotStrangersCanReadTheGame() {
        String seriesId = createBasketballSeries(admin, "CreateGameSeriesResponse");

        String gameId = materialize(member, seriesId, today, true);
        assertThat(materialize(member, seriesId, today, false)).isEqualTo(gameId);

        otherMember
                .document("""
                        query {
                          game(id: %s) {
                            id visibility
                            group { id }
                            sourceSeries { id place { name } }
                            sourceOccurrence { localOccurrenceDate materializedGame { id } }
                          }
                        }
                        """.formatted(gameId))
                .execute()
                .path("game.visibility")
                .entity(String.class)
                .isEqualTo("PRIVATE")
                .path("game.group.id")
                .entity(String.class)
                .isEqualTo(groupId)
                .path("game.sourceSeries.place.name")
                .entity(String.class)
                .isEqualTo("Rec Center")
                .path("game.sourceOccurrence.localOccurrenceDate")
                .entity(String.class)
                .isEqualTo(today.toString())
                .path("game.sourceOccurrence.materializedGame.id")
                .entity(String.class)
                .isEqualTo(gameId);

        otherMember
                .document("""
                        query { group(idOrSlug: "%s") { games(first: 10) { edges { node { id } } } } }
                        """.formatted(groupId))
                .execute()
                .path("group.games.edges[0].node.id")
                .entity(String.class)
                .isEqualTo(gameId);

        String search = """
                query { games(input: { sportType: BASKETBALL }, first: 10) { edges { node { id } } } }
                """;
        assertThat(otherMember
                        .document(search)
                        .execute()
                        .path("games.edges[*].node.id")
                        .entityList(String.class)
                        .get())
                .contains(gameId);
        assertThat(stranger.document(search)
                        .execute()
                        .path("games.edges[*].node.id")
                        .entityList(String.class)
                        .get())
                .doesNotContain(gameId);

        stranger.document("""
                        query { game(id: %s) { id } }
                        """.formatted(gameId))
                .execute()
                .errors()
                .expect(error -> true)
                .verify();
        stranger.document("""
                        mutation {
                          createGameFromSeriesOccurrence(input: { seriesId: %s, occurrenceDate: "%s" }) {
                            __typename
                          }
                        }
                        """.formatted(seriesId, today))
                .execute()
                .path("createGameFromSeriesOccurrence.__typename")
                .entity(String.class)
                .isEqualTo("GameSeriesNotFoundError");
    }

    @Test
    void groupAdminWhoDidNotMaterialize_buildsTeamsWithAMemberAndAGuest() {
        String seriesId = createBasketballSeries(admin, "CreateGameSeriesResponse");
        String gameId = materialize(member, seriesId, today, true);

        String teamInstanceId = admin.document("""
                        mutation {
                          addGameParticipant(input: { teamInstance: { requestId: "%s", gameId: %s, name: "Shirts" } }) {
                            __typename
                            ... on AddGameParticipantResponse { participant { ... on TeamInstance { id } } }
                          }
                        }
                        """.formatted(UUID.randomUUID(), gameId))
                .execute()
                .path("addGameParticipant.participant.id")
                .entity(String.class)
                .get();

        admin.document("""
                        mutation {
                          addUserToTeamInstance(input: { teamInstanceId: %s, userId: %d }) { __typename }
                        }
                        """.formatted(teamInstanceId, otherMemberId))
                .execute()
                .path("addUserToTeamInstance.__typename")
                .entity(String.class)
                .isEqualTo("AddUserToTeamInstanceResponse");

        admin.document("""
                        mutation {
                          addGuestToTeamInstance(input: { teamInstanceId: %s, displayName: "Dave" }) {
                            __typename
                          }
                        }
                        """.formatted(teamInstanceId))
                .execute()
                .path("addGuestToTeamInstance.__typename")
                .entity(String.class)
                .isEqualTo("AddGuestToTeamInstanceResponse");

        otherMember
                .document("""
                        query {
                          game(id: %s) {
                            participants(first: 10) { edges { node { ... on TeamInstance {
                              name roster { ... on User { id } } guests { displayName addedBy { id } }
                            } } } }
                          }
                        }
                        """.formatted(gameId))
                .execute()
                .path("game.participants.edges[0].node.roster[0].id")
                .entity(String.class)
                .isEqualTo(otherMemberId.toString())
                .path("game.participants.edges[0].node.guests[0].displayName")
                .entity(String.class)
                .isEqualTo("Dave")
                .path("game.participants.edges[0].node.guests[0].addedBy.id")
                .entity(String.class)
                .isEqualTo(getCurrentUserId(admin).toString());

        assertRefusedError(
                otherMember.document("""
                        mutation {
                          addGameParticipant(input: { teamInstance: { requestId: "%s", gameId: %s, name: "Skins" } }) {
                            __typename
                          }
                        }
                        """.formatted(UUID.randomUUID(), gameId)).execute());
    }

    private String createTennisSeries() {
        return admin.document("""
                        mutation {
                          createGameSeries(input: {
                            groupId: %s, recurrence: {}, dtstart: "%s", durationMinutes: 60,
                            gameDefaults: { tennis: { format: SINGLES, bestOf: 3 } }
                          }) { ... on CreateGameSeriesResponse { series { id } } }
                        }
                        """.formatted(groupId, dtstartAt(today.minusWeeks(2))))
                .execute()
                .path("createGameSeries.series.id")
                .entity(String.class)
                .get();
    }

    private String addPlayer(HttpGraphQlTester tester, String gameId, Long userId) {
        return tester.document("""
                        mutation {
                          addGameParticipant(input: { individual: { gameId: %s, userId: %d } }) {
                            __typename
                            ... on AddGameParticipantResponse { participant { ... on IndividualParticipant { id } } }
                          }
                        }
                        """.formatted(gameId, userId))
                .execute()
                .path("addGameParticipant.participant.id")
                .entity(String.class)
                .get();
    }

    private List<String> playerIds(String gameId) {
        return admin.document("""
                        query {
                          game(id: %s) {
                            participants(first: 10) { edges { node { ... on IndividualParticipant {
                              participant { ... on User { id } }
                            } } } }
                          }
                        }
                        """.formatted(gameId))
                .execute()
                .path("game.participants.edges[*].node.participant.id")
                .entityList(String.class)
                .get();
    }

    @Test
    void singlesGameMadeFromADate_startsWithoutPlayers_andItsMakerAddsOne() {
        String gameId = materialize(member, createTennisSeries(), today, true);
        assertThat(playerIds(gameId)).isEmpty();

        addPlayer(member, gameId, otherMemberId);

        assertThat(playerIds(gameId)).containsExactly(otherMemberId.toString());
    }

    @Test
    void groupAdminWhoDidNotMaterialize_addsAndRemovesPlayersOnASinglesGame() {
        String seriesId = createTennisSeries();
        String gameId = materialize(member, seriesId, today, true);

        String participantId = addPlayer(admin, gameId, otherMemberId);

        admin.document("""
                        mutation {
                          removeGameParticipant(input: { individual: { id: %s } }) { __typename }
                        }
                        """.formatted(participantId))
                .execute()
                .path("removeGameParticipant.__typename")
                .entity(String.class)
                .isEqualTo("RemoveGameParticipantResponse");
    }

    @Test
    void groupAdminWhoDidNotMaterialize_deletesTeams() {
        String seriesId = createBasketballSeries(admin, "CreateGameSeriesResponse");
        String gameId = materialize(member, seriesId, today, true);
        String teamInstanceId = admin.document("""
                        mutation {
                          addGameParticipant(input: { teamInstance: { requestId: "%s", gameId: %s, name: "Shirts" } }) {
                            ... on AddGameParticipantResponse { participant { ... on TeamInstance { id } } }
                          }
                        }
                        """.formatted(UUID.randomUUID(), gameId))
                .execute()
                .path("addGameParticipant.participant.id")
                .entity(String.class)
                .get();

        admin.document("""
                        mutation {
                          removeGameParticipant(input: { teamInstance: { id: %s } }) { __typename }
                        }
                        """.formatted(teamInstanceId))
                .execute()
                .path("removeGameParticipant.__typename")
                .entity(String.class)
                .isEqualTo("RemoveGameParticipantResponse");
    }

    @Test
    void groupMemberWhoIsNotAParticipant_seesStatsOfTheGroupGame() {
        String seriesId = createBasketballSeries(admin, "CreateGameSeriesResponse");
        String gameId = materialize(member, seriesId, today, true);
        String teamInstanceId = admin.document("""
                        mutation {
                          addGameParticipant(input: { teamInstance: { requestId: "%s", gameId: %s, name: "Shirts" } }) {
                            ... on AddGameParticipantResponse { participant { ... on TeamInstance { id } } }
                          }
                        }
                        """.formatted(UUID.randomUUID(), gameId))
                .execute()
                .path("addGameParticipant.participant.id")
                .entity(String.class)
                .get();
        admin.document("""
                        mutation {
                          addUserToTeamInstance(input: { teamInstanceId: %s, userId: %d }) {
                            ... on AddUserToTeamInstanceResponse { teamInstance { score { __typename } } }
                          }
                        }
                        """.formatted(teamInstanceId, otherMemberId))
                .execute()
                .path("addUserToTeamInstance.teamInstance.score")
                .valueIsNull();
        member.document("""
                        mutation { startGame(input: { id: %s }) { __typename } }
                        """.formatted(gameId))
                .execute()
                .path("startGame.__typename")
                .entity(String.class)
                .isEqualTo("StartGameResponse");
        assertAssistsSaved(saveAssists(member, otherMemberId, gameId, 7), 7);

        String statsQuery = """
                query { basketballStats(input: { gameIds: [%s] }, first: 10) { edges { node { assists } } } }
                """.formatted(gameId);
        admin.document(statsQuery)
                .execute()
                .path("basketballStats.edges[0].node.assists")
                .entity(Integer.class)
                .isEqualTo(7);
        stranger.document(statsQuery)
                .execute()
                .path("basketballStats.edges")
                .entityList(Object.class)
                .hasSize(0);
    }

    @Test
    void archivingTheGroup_endsItsSeries_andFreezesSeriesWrites() {
        String seriesId = createBasketballSeries(admin, "CreateGameSeriesResponse");

        admin.document("""
                        mutation { archiveGroup(groupId: %s) { __typename } }
                        """.formatted(groupId))
                .execute()
                .path("archiveGroup.__typename")
                .entity(String.class)
                .isEqualTo("ArchiveGroupResponse");

        admin.document("""
                        query { group(idOrSlug: "%s") { gameSeries(first: 10) { edges { node { status } } } } }
                        """.formatted(groupId))
                .execute()
                .path("group.gameSeries.edges[0].node.status")
                .entity(String.class)
                .isEqualTo("ENDED");

        materializeExpecting(member, seriesId, "GroupArchivedError");
        createBasketballSeries(admin, "GroupArchivedError");
        admin.document("""
                        mutation {
                          updateGameSeries(input: { seriesId: %s, name: "Renamed" }) { __typename }
                        }
                        """.formatted(seriesId))
                .execute()
                .path("updateGameSeries.__typename")
                .entity(String.class)
                .isEqualTo("GroupArchivedError");
    }

    private static final String SERIES_FIELDS = "id rrule dtstart recurrence { intervalWeeks byDay untilDate count }";

    private static String dtstartAt(LocalDate date) {
        return dtstartAt(date, LocalTime.of(18, 0));
    }

    private static String dtstartAt(LocalDate date, LocalTime time) {
        return date.atTime(time).toString();
    }

    private GraphQlTester.Response createWithRecurrence(String recurrence, LocalDate dtstartDate) {
        return createWithRecurrence(recurrence, dtstartAt(dtstartDate));
    }

    private GraphQlTester.Response createWithRecurrence(String recurrence, String dtstart) {
        return admin.document("""
                        mutation {
                          createGameSeries(input: {
                            groupId: %s, recurrence: %s, dtstart: "%s", durationMinutes: 60,
                            gameDefaults: { basketball: { format: FIVE_ON_FIVE, periods: 4 } }
                          }) {
                            __typename
                            ... on CreateGameSeriesResponse { series { %s } }
                            ... on RecurrenceInvalidError { message field code }
                          }
                        }
                        """.formatted(groupId, recurrence, dtstart, SERIES_FIELDS))
                .execute();
    }

    private String createSeriesId(String recurrence, LocalDate dtstartDate) {
        return createWithRecurrence(recurrence, dtstartDate)
                .path("createGameSeries.series.id")
                .entity(String.class)
                .get();
    }

    private GraphQlTester.Response updateSeries(String seriesId, String fields) {
        return admin.document("""
                        mutation {
                          updateGameSeries(input: { seriesId: %s, %s }) {
                            __typename
                            ... on UpdateGameSeriesResponse { series { %s } }
                            ... on RefusedError { reference }
                            ... on RecurrenceInvalidError { message field code }
                          }
                        }
                        """.formatted(seriesId, fields, SERIES_FIELDS)).execute();
    }

    private String storedRrule(String seriesId) {
        return admin.document("""
                        query { group(idOrSlug: "%s") { series(id: %s) { rrule } } }
                        """.formatted(groupId, seriesId))
                .execute()
                .path("group.series.rrule")
                .entity(String.class)
                .get();
    }

    @Test
    void create_structuredRecurrence_roundTrips() {
        LocalDate dtstartDate = today.minusWeeks(2);
        LocalDate untilDate = dtstartDate.plusDays(60);

        createWithRecurrence(
                        "{ intervalWeeks: 2, byDay: [WEDNESDAY, MONDAY], end: { untilDate: \"%s\" } }"
                                .formatted(untilDate),
                        dtstartDate)
                .path("createGameSeries.series.recurrence.intervalWeeks")
                .entity(Integer.class)
                .isEqualTo(2)
                .path("createGameSeries.series.recurrence.byDay")
                .entityList(String.class)
                .containsExactly("MONDAY", "WEDNESDAY")
                .path("createGameSeries.series.recurrence.untilDate")
                .entity(String.class)
                .isEqualTo(untilDate.toString())
                .path("createGameSeries.series.recurrence.count")
                .valueIsNull()
                .path("createGameSeries.series.rrule")
                .entity(String.class)
                .satisfies(rrule -> assertThat(rrule).startsWith("FREQ=WEEKLY;INTERVAL=2;BYDAY=MO,WE;UNTIL="));
    }

    @Test
    void create_emptyRecurrence_defaultsToWeeklyOnDtstartDay() {
        LocalDate dtstartDate = today.minusWeeks(2);

        createWithRecurrence("{}", dtstartDate)
                .path("createGameSeries.series.recurrence.intervalWeeks")
                .entity(Integer.class)
                .isEqualTo(1)
                .path("createGameSeries.series.recurrence.byDay")
                .entityList(String.class)
                .containsExactly(dtstartDate.getDayOfWeek().name())
                .path("createGameSeries.series.recurrence.untilDate")
                .valueIsNull()
                .path("createGameSeries.series.recurrence.count")
                .valueIsNull()
                .path("createGameSeries.series.rrule")
                .entity(String.class)
                .isEqualTo("FREQ=WEEKLY;INTERVAL=1");
    }

    @Test
    void create_lateInTheEvening_readsBackAsTyped_andEndsOnTheLastDayWithoutAZone() {
        LocalDate untilDate = today.plusDays(30);

        createWithRecurrence(
                        "{ end: { untilDate: \"%s\" } }".formatted(untilDate), dtstartAt(today, LocalTime.of(21, 0)))
                .path("createGameSeries.series.dtstart")
                .entity(String.class)
                .isEqualTo(today + "T21:00")
                .path("createGameSeries.series.recurrence.byDay")
                .entityList(String.class)
                .containsExactly(today.getDayOfWeek().name())
                .path("createGameSeries.series.recurrence.untilDate")
                .entity(String.class)
                .isEqualTo(untilDate.toString())
                .path("createGameSeries.series.rrule")
                .entity(String.class)
                .isEqualTo("FREQ=WEEKLY;INTERVAL=1;UNTIL=%sT235959"
                        .formatted(untilDate.format(DateTimeFormatter.BASIC_ISO_DATE)));
    }

    @Test
    void create_countOutOfRange_returnsRecurrenceInvalidError() {
        createWithRecurrence("{ end: { count: 261 } }", today)
                .path("createGameSeries.__typename")
                .entity(String.class)
                .isEqualTo("RecurrenceInvalidError")
                .path("createGameSeries.field")
                .entity(String.class)
                .isEqualTo("COUNT")
                .path("createGameSeries.code")
                .entity(String.class)
                .isEqualTo("OUT_OF_RANGE")
                .path("createGameSeries.message")
                .entity(String.class)
                .isEqualTo("Occurrence count must be between 1 and 260.");
    }

    @Test
    void create_intervalThree_returnsRecurrenceInvalidError() {
        createWithRecurrence("{ intervalWeeks: 3 }", today)
                .path("createGameSeries.__typename")
                .entity(String.class)
                .isEqualTo("RecurrenceInvalidError")
                .path("createGameSeries.field")
                .entity(String.class)
                .isEqualTo("INTERVAL_WEEKS")
                .path("createGameSeries.code")
                .entity(String.class)
                .isEqualTo("OUT_OF_RANGE");
    }

    @Test
    void create_oneOfBothEnds_isValidationError() {
        createWithRecurrence("{ end: { untilDate: \"%s\", count: 3 } }".formatted(today.plusDays(30)), today)
                .errors()
                .satisfy(errors -> assertThat(errors).isNotEmpty())
                .path("createGameSeries")
                .pathDoesNotExist();
        assertThat(admin.document("""
                                query { group(idOrSlug: "%s") { gameSeries(first: 10) { edges { node { id } } } } }
                                """.formatted(groupId))
                        .execute()
                        .path("group.gameSeries.edges")
                        .entityList(Object.class)
                        .get())
                .isEmpty();
    }

    @Test
    void update_nullRecurrence_returnsRequired() {
        String seriesId = createSeriesId("{}", today);

        updateSeries(seriesId, "recurrence: null")
                .path("updateGameSeries.__typename")
                .entity(String.class)
                .isEqualTo("RecurrenceInvalidError")
                .path("updateGameSeries.field")
                .entity(String.class)
                .isEqualTo("INTERVAL_WEEKS")
                .path("updateGameSeries.code")
                .entity(String.class)
                .isEqualTo("REQUIRED")
                .path("updateGameSeries.message")
                .entity(String.class)
                .isEqualTo("A recurrence is required.");
        assertThat(storedRrule(seriesId)).isEqualTo("FREQ=WEEKLY;INTERVAL=1");
    }

    @Test
    void update_defaultsOfTheSeriesSport_replaceTheOldOnes_andThoseOfAnotherSportAreRefused() {
        String seriesId = createSeriesId("{}", today);

        updateSeries(seriesId, "gameDefaults: { basketball: { format: THREE_ON_THREE } }")
                .path("updateGameSeries.__typename")
                .entity(String.class)
                .isEqualTo("UpdateGameSeriesResponse");
        updateSeries(seriesId, "gameDefaults: { tennis: { format: SINGLES } }")
                .path("updateGameSeries.__typename")
                .entity(String.class)
                .isEqualTo("RefusedError")
                .path("updateGameSeries.reference")
                .entity(String.class)
                .satisfies(reference -> assertThat(reference).isNotBlank());

        admin.document("""
                        query { group(idOrSlug: "%s") { series(id: %s) {
                          sportType gameDefaults { ... on BasketballGameMetadata { format periods } }
                        } } }
                        """.formatted(groupId, seriesId))
                .execute()
                .path("group.series.sportType")
                .entity(String.class)
                .isEqualTo("BASKETBALL")
                .path("group.series.gameDefaults.format")
                .entity(String.class)
                .isEqualTo("THREE_ON_THREE")
                .path("group.series.gameDefaults.periods")
                .valueIsNull();
    }

    @Test
    void update_omittedRecurrence_leavesRuleUnchanged() {
        String seriesId = createSeriesId("{ end: { count: 5 } }", today);

        updateSeries(seriesId, "name: \"Renamed\"")
                .path("updateGameSeries.series.recurrence.count")
                .entity(Integer.class)
                .isEqualTo(5)
                .path("updateGameSeries.series.rrule")
                .entity(String.class)
                .isEqualTo("FREQ=WEEKLY;INTERVAL=1;COUNT=5");
    }

    @Test
    void update_suppliedRecurrence_replacesWholeRule() {
        String seriesId = createSeriesId("{ byDay: [MONDAY], end: { count: 5 } }", today);

        updateSeries(seriesId, "recurrence: { intervalWeeks: 1 }")
                .path("updateGameSeries.series.recurrence.count")
                .valueIsNull()
                .path("updateGameSeries.series.recurrence.byDay")
                .entityList(String.class)
                .containsExactly(today.getDayOfWeek().name())
                .path("updateGameSeries.series.rrule")
                .entity(String.class)
                .isEqualTo("FREQ=WEEKLY;INTERVAL=1");
    }

    @Test
    void update_dtstartOnly_pastFiveYears_returnsDtstartTooFar() {
        LocalDate untilDate = today.plusYears(5).minusMonths(1);
        String seriesId = createSeriesId("{ end: { untilDate: \"%s\" } }".formatted(untilDate), today);
        String rruleBefore = storedRrule(seriesId);

        updateSeries(seriesId, "dtstart: \"%s\"".formatted(dtstartAt(today.minusMonths(2))))
                .path("updateGameSeries.__typename")
                .entity(String.class)
                .isEqualTo("RecurrenceInvalidError")
                .path("updateGameSeries.field")
                .entity(String.class)
                .isEqualTo("DTSTART")
                .path("updateGameSeries.code")
                .entity(String.class)
                .isEqualTo("TOO_FAR")
                .path("updateGameSeries.message")
                .entity(String.class)
                .isEqualTo("This start date puts the end date more than 5 years out.");
        assertThat(storedRrule(seriesId)).isEqualTo(rruleBefore);
    }

    @Test
    void update_dtstartOnly_onFiveYearBoundary_succeeds_andPastTheEnd_returnsDtstartBeforeDtstart() {
        LocalDate untilDate = today.plusYears(5);
        String seriesId = createSeriesId("{ end: { untilDate: \"%s\" } }".formatted(untilDate), today);

        updateSeries(seriesId, "dtstart: \"%s\"".formatted(dtstartAt(today, LocalTime.of(20, 0))))
                .path("updateGameSeries.__typename")
                .entity(String.class)
                .isEqualTo("UpdateGameSeriesResponse")
                .path("updateGameSeries.series.recurrence.untilDate")
                .entity(String.class)
                .isEqualTo(untilDate.toString());

        updateSeries(seriesId, "dtstart: \"%s\"".formatted(dtstartAt(untilDate.plusDays(1))))
                .path("updateGameSeries.field")
                .entity(String.class)
                .isEqualTo("DTSTART")
                .path("updateGameSeries.code")
                .entity(String.class)
                .isEqualTo("BEFORE_DTSTART")
                .path("updateGameSeries.message")
                .entity(String.class)
                .isEqualTo("This start date is after the series end date.");
    }

    @Test
    void groupMovesToAnotherTimeZone_seriesKeepsItsClockTimeAndLastDay_gamesMadeBeforeKeepTheirs() {
        LocalDate yesterday = today.minusDays(1);
        LocalDate next = today.plusDays(6);
        LocalDate last = today.plusDays(20);
        String seriesId = createWithRecurrence(
                        "{ end: { untilDate: \"%s\" } }".formatted(last),
                        dtstartAt(yesterday.minusWeeks(1), LocalTime.of(19, 0)))
                .path("createGameSeries.series.id")
                .entity(String.class)
                .get();
        String madeBefore = materialize(member, seriesId, yesterday, true);

        admin.document("""
                        mutation {
                          updateGroup(input: { groupId: %s, timezone: "America/Los_Angeles" }) { __typename }
                        }
                        """.formatted(groupId))
                .execute()
                .path("updateGroup.__typename")
                .entity(String.class)
                .isEqualTo("UpdateGroupResponse");

        member.document("""
                        query {
                          group(idOrSlug: "%s") {
                            series(id: %s) {
                              dtstart
                              recurrence { untilDate }
                              upcomingOccurrences(from: "%s", to: "%s") { localOccurrenceDate startInstant }
                            }
                          }
                        }
                        """.formatted(groupId, seriesId, next, last.plusWeeks(2)))
                .execute()
                .path("group.series.dtstart")
                .entity(String.class)
                .isEqualTo(yesterday.minusWeeks(1) + "T19:00")
                .path("group.series.recurrence.untilDate")
                .entity(String.class)
                .isEqualTo(last.toString())
                .path("group.series.upcomingOccurrences[*].localOccurrenceDate")
                .entityList(String.class)
                .containsExactly(next.toString(), next.plusWeeks(1).toString(), last.toString())
                .path("group.series.upcomingOccurrences[0].startInstant")
                .entity(String.class)
                .isEqualTo(sevenInTheEvening(next, "America/Los_Angeles"));

        assertGame(madeBefore, yesterday, "America/New_York");
        assertGame(materialize(member, seriesId, next, true), next, "America/Los_Angeles");
    }

    private void assertGame(String gameId, LocalDate date, String timeZone) {
        member.document("""
                        query { game(id: %s) { localStart timeZone startDate } }
                        """.formatted(gameId))
                .execute()
                .path("game.localStart")
                .entity(String.class)
                .isEqualTo(date + "T19:00")
                .path("game.timeZone")
                .entity(String.class)
                .isEqualTo(timeZone)
                .path("game.startDate")
                .entity(String.class)
                .isEqualTo(sevenInTheEvening(date, timeZone));
    }

    private static String sevenInTheEvening(LocalDate date, String timeZone) {
        return ZonedDateTime.of(date, LocalTime.of(19, 0), ZoneId.of(timeZone))
                .toInstant()
                .toString();
    }

    private void materializeExpecting(HttpGraphQlTester tester, String seriesId, String expectedTypename) {
        tester.document("""
                        mutation {
                          createGameFromSeriesOccurrence(input: { seriesId: %s, occurrenceDate: "%s" }) {
                            __typename
                          }
                        }
                        """.formatted(seriesId, today))
                .execute()
                .path("createGameFromSeriesOccurrence.__typename")
                .entity(String.class)
                .isEqualTo(expectedTypename);
    }
}
