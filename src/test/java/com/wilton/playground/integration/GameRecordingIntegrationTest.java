package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.graphql.ResponseError;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;

class GameRecordingIntegrationTest extends AbstractIntegrationTest {

    private static final ZoneId CHICAGO = ZoneId.of("America/Chicago");
    private static final ParameterizedTypeReference<Map<String, Object>> MAP = new ParameterizedTypeReference<>() {};
    private static final String TENNIS_SINGLES = "{ tennis: { format: SINGLES } }";

    @Autowired
    private JdbcTemplate jdbcTemplate;

    record Account(HttpGraphQlTester tester, Long id) {}

    record LogPlayer(boolean me, String guestName) {}

    record LogSide(String name, List<LogPlayer> players) {}

    static LogSide me() {
        return new LogSide(null, List.of(new LogPlayer(true, null)));
    }

    static LogSide guest(String name) {
        return new LogSide(null, List.of(new LogPlayer(false, name)));
    }

    static LogSide named(String teamName, LogSide... players) {
        List<LogPlayer> all = new ArrayList<>();
        for (LogSide side : players) {
            all.addAll(side.players());
        }
        return new LogSide(teamName, all);
    }

    Account account(String sub) {
        HttpGraphQlTester tester = authenticatedTester(sub);
        return new Account(tester, getCurrentUserId(tester));
    }

    String logTennisSingles(Account logger, LogSide one, LogSide two, boolean withScore) {
        return loggedGameId(logGameRaw(
                logger,
                input(
                        TENNIS_SINGLES,
                        yesterdayInChicago(),
                        side(
                                logger,
                                one,
                                withScore
                                        ? "{ tennis: { setsWon: 2, sets: [{ gamesWon: 6 }, { gamesWon: 6 }] } }"
                                        : null),
                        side(
                                logger,
                                two,
                                withScore
                                        ? "{ tennis: { setsWon: 0, sets: [{ gamesWon: 3 }, { gamesWon: 4 }] } }"
                                        : null),
                        "")));
    }

    String logBasketball(Account logger, LogSide one, LogSide two, boolean withScore) {
        return loggedGameId(logGameRaw(
                logger,
                input(
                        "{ basketball: { format: FIVE_ON_FIVE } }",
                        yesterdayInChicago(),
                        side(logger, one, withScore ? "{ basketball: { score: 21 } }" : null),
                        side(logger, two, withScore ? "{ basketball: { score: 15 } }" : null),
                        "")));
    }

    Map<String, Object> logGameRaw(Account logger, String inputJson) {
        return logger.tester()
                .document("""
                        mutation {
                          logGame(input: %s) {
                            __typename
                            ... on LogGameResponse { game { id } }
                            ... on InvalidInputError { code field }
                            ... on RateLimitedError { retryAfterSeconds }
                          }
                        }
                        """.formatted(inputJson))
                .execute()
                .path("logGame")
                .entity(MAP)
                .get();
    }

    @Test
    void replay_sameRequestId_returnsTheSameGameId_oneRow() {
        Account logger = account("rec-replay");
        UUID requestId = UUID.randomUUID();
        String singles = singlesInput(logger, requestId, yesterdayInChicago());

        String first = loggedGameId(logGameRaw(logger, singles));
        String second = loggedGameId(logGameRaw(logger, singles));

        assertThat(second).isEqualTo(first);
        assertThat(gamesFor(logger, requestId)).isEqualTo(1);
    }

    @Test
    void replay_afterTheHourlyLimitIsReached_returnsTheSavedGame() {
        Account logger = account("rec-replay-limit");
        for (int i = 0; i < 19; i++) {
            logTennisSingles(logger, me(), guest("Dave"), false);
        }
        String twentieth = singlesInput(logger, UUID.randomUUID(), yesterdayInChicago());
        String twentiethId = loggedGameId(logGameRaw(logger, twentieth));

        Map<String, Object> retry = logGameRaw(logger, twentieth);
        Map<String, Object> twentyFirst =
                logGameRaw(logger, singlesInput(logger, UUID.randomUUID(), yesterdayInChicago()));

        assertThat(loggedGameId(retry)).isEqualTo(twentiethId);
        assertThat(twentyFirst)
                .containsEntry("__typename", "RateLimitedError")
                .containsEntry("retryAfterSeconds", 3600);
        assertThat(jdbcTemplate.queryForObject(
                        "SELECT count(*) FROM game WHERE result_recorded_by_id = ?", Long.class, logger.id()))
                .isEqualTo(20);
    }

    @Test
    void replay_ofARefusedRequest_createsTheGameOnceFixed() {
        Account logger = account("rec-replay-refused");
        UUID requestId = UUID.randomUUID();

        Map<String, Object> refused = logGameRaw(
                logger,
                singlesInput(logger, requestId, dateOnly(LocalDate.now(CHICAGO).plusDays(2), CHICAGO)));
        Map<String, Object> fixed = logGameRaw(logger, singlesInput(logger, requestId, yesterdayInChicago()));

        assertInvalidInput(refused, "DATE_IN_FUTURE", "start.date");
        assertThat(fixed).containsEntry("__typename", "LogGameResponse");
        assertThat(gamesFor(logger, requestId)).isEqualTo(1);
    }

    @Test
    void replay_afterTheRecorderLostReadAccess_isRefused() {
        Account dev = account("rec-replay-dev");
        Account fay = account("rec-replay-fay");
        UUID requestId = UUID.randomUUID();
        String twoGuests = input(
                requestId,
                TENNIS_SINGLES,
                yesterdayInChicago(),
                side(dev, guest("Dave"), null),
                side(dev, guest("Ann"), null),
                "");
        String gameId = loggedGameId(logGameRaw(dev, twoGuests));
        assertThat(memberMutation(
                        dev, "transferGameOwnership(input: { gameId: %s, userId: %s })".formatted(gameId, fay.id())))
                .isEqualTo("TransferGameOwnershipResponse");
        assertThat(memberMutation(
                        fay, "removeGameEditor(input: { gameId: %s, userId: %s })".formatted(gameId, dev.id())))
                .isEqualTo("RemoveGameEditorResponse");

        dev.tester()
                .document("""
                        mutation {
                          logGame(input: %s) {
                            __typename
                            ... on LogGameResponse { game { id } }
                          }
                        }
                        """.formatted(twoGuests))
                .execute()
                .errors()
                .expect(error -> error.getErrorType() != null
                        && "FORBIDDEN".equals(error.getErrorType().toString()))
                .verify()
                .path("logGame")
                .pathDoesNotExist();
    }

    @Test
    void logGame_basketball_meAndGuests_withScore_readsBack() {
        Account logger = account("rec-basketball");
        LocalDate playedOn = LocalDate.now(CHICAGO).minusDays(1);

        String gameId = logBasketball(
                logger, named("Hoopers", me(), guest("Dave")), named("Rivals", guest("Ann"), guest("Bo")), true);

        Map<String, Object> game = logger.tester()
                .document("""
                        query {
                          game(id: %s) {
                            gameStatus origin startDay startDate scoreRecorded statEntryMode visibility
                            recording { recordedBy { id firstName } recordedAt }
                            participants(first: 10) {
                              edges { node {
                                ... on TeamInstance {
                                  name
                                  roster { id }
                                  guests { displayName addedBy { id } }
                                  metadata { ... on BasketballParticipantMetadata { score } }
                                }
                              } }
                            }
                            viewerCan { join invite start end }
                          }
                        }
                        """.formatted(gameId))
                .execute()
                .path("game")
                .entity(MAP)
                .get();

        assertThat(game)
                .containsEntry("gameStatus", "COMPLETE")
                .containsEntry("origin", "LOGGED")
                .containsEntry("startDay", playedOn.toString())
                .containsEntry(
                        "startDate", playedOn.atStartOfDay(CHICAGO).toInstant().toString())
                .containsEntry("scoreRecorded", true)
                .containsEntry("statEntryMode", "SELF_REPORT")
                .containsEntry("visibility", "PRIVATE");
        Map<String, Object> recording = map(game.get("recording"));
        assertThat(map(recording.get("recordedBy")))
                .containsEntry("id", logger.id().toString())
                .containsEntry("firstName", "Test");
        assertThat(recording.get("recordedAt")).isNotNull();
        assertThat(map(game.get("viewerCan")))
                .containsEntry("join", false)
                .containsEntry("invite", false)
                .containsEntry("start", false)
                .containsEntry("end", false);

        List<Map<String, Object>> teams = nodes(game);
        assertThat(teams).hasSize(2);
        Map<String, Object> hoopers = teams.get(0);
        assertThat(hoopers).containsEntry("name", "Hoopers");
        assertThat(listOfMaps(hoopers.get("roster")))
                .containsExactly(Map.of("id", logger.id().toString()));
        assertThat(listOfMaps(hoopers.get("guests")))
                .containsExactly(Map.of(
                        "displayName",
                        "Dave",
                        "addedBy",
                        Map.of("id", logger.id().toString())));
        assertThat(map(hoopers.get("metadata"))).containsEntry("score", 21);
        Map<String, Object> rivals = teams.get(1);
        assertThat(rivals).containsEntry("name", "Rivals");
        assertThat(listOfMaps(rivals.get("roster"))).isEmpty();
        assertThat(listOfMaps(rivals.get("guests")))
                .extracting(guest -> guest.get("displayName"))
                .containsExactlyInAnyOrder("Ann", "Bo");
        assertThat(map(rivals.get("metadata"))).containsEntry("score", 15);
    }

    @Test
    void logGame_singles_meVsGuest_noScore_scoreRecordedFalse_setScoresStayZero() {
        Account logger = account("rec-singles-noscore");

        String gameId = logTennisSingles(logger, me(), guest("Dave"), false);

        Map<String, Object> game = readSingles(logger, gameId);
        assertThat(game).containsEntry("scoreRecorded", false);
        List<Map<String, Object>> sides = nodes(game);
        assertThat(sides).hasSize(2);
        assertThat(map(sides.get(0).get("participant")))
                .containsEntry("__typename", "User")
                .containsEntry("id", logger.id().toString());
        assertThat(map(sides.get(1).get("participant")))
                .containsEntry("__typename", "GuestParticipant")
                .containsEntry("displayName", "Dave");
        assertThat(sides).extracting(side -> map(side.get("metadata"))).allSatisfy(metadata -> {
            assertThat(metadata).containsEntry("setsWon", 0);
            assertThat(listOfMaps(metadata.get("sets"))).isEmpty();
        });
    }

    @Test
    void logGame_singles_twoGuests_loggerNotOnASide() {
        Account logger = account("rec-singles-two-guests");

        String gameId = logTennisSingles(logger, guest("Dave"), guest("Ann"), true);

        Map<String, Object> game = readSingles(logger, gameId);
        assertThat(game).containsEntry("viewerGameRole", "OWNER");
        assertThat(nodes(game))
                .extracting(side -> map(side.get("participant")))
                .extracting(participant -> participant.get("__typename"), participant -> participant.get("displayName"))
                .containsExactly(tuple("GuestParticipant", "Dave"), tuple("GuestParticipant", "Ann"));
        assertThat(nodes(game))
                .extracting(side -> map(side.get("metadata")))
                .containsExactly(
                        Map.of("setsWon", 2, "sets", List.of(Map.of("gamesWon", 6), Map.of("gamesWon", 6))),
                        Map.of("setsWon", 0, "sets", List.of(Map.of("gamesWon", 3), Map.of("gamesWon", 4))));
    }

    @Test
    void logGame_dateOnly_kiritimati_rowPassesTheCheck() {
        Account logger = account("rec-kiritimati");
        ZoneId kiritimati = ZoneId.of("Pacific/Kiritimati");
        LocalDate today = LocalDate.now(kiritimati);

        Map<String, Object> payload = logGameRaw(
                logger,
                input(
                        TENNIS_SINGLES,
                        dateOnly(today, kiritimati),
                        side(logger, me(), null),
                        side(logger, guest("Dave"), null),
                        ""));

        Map<String, Object> game = readStart(logger, loggedGameId(payload));
        assertThat(game)
                .containsEntry("startDay", today.toString())
                .containsEntry(
                        "startDate", today.atStartOfDay(kiritimati).toInstant().toString());
    }

    @Test
    void logGame_timed_startDayNull_startDateEqualsAt() {
        Account logger = account("rec-timed");
        ZoneId london = ZoneId.of("Europe/London");
        Instant at = Instant.now().minus(2, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS);

        Map<String, Object> payload = logGameRaw(
                logger,
                input(
                        TENNIS_SINGLES,
                        "{ date: \"%s\", at: \"%s\", timeZone: \"Europe/London\" }"
                                .formatted(at.atZone(london).toLocalDate(), at),
                        side(logger, me(), null),
                        side(logger, guest("Dave"), null),
                        ""));

        Map<String, Object> game = readStart(logger, loggedGameId(payload));
        assertThat(game).containsEntry("startDay", null).containsEntry("startDate", at.toString());
    }

    @Test
    void logGame_futureDate_isDateInFuture_nothingSaved() {
        Account logger = account("rec-future");
        long gamesBefore = count("game");

        Map<String, Object> payload = logGameRaw(
                logger,
                input(
                        TENNIS_SINGLES,
                        dateOnly(LocalDate.now(CHICAGO).plusDays(2), CHICAGO),
                        side(logger, me(), null),
                        side(logger, guest("Dave"), null),
                        ""));

        assertInvalidInput(payload, "DATE_IN_FUTURE", "start.date");
        assertThat(count("game")).isEqualTo(gamesBefore);
    }

    @Test
    void logGame_otherAccount_isAccountsNotSupported_nothingSaved() {
        Account logger = account("rec-other-logger");
        Account other = account("rec-other-account");
        long gamesBefore = count("game");

        Map<String, Object> payload = logGameRaw(
                logger,
                input(
                        TENNIS_SINGLES,
                        yesterdayInChicago(),
                        side(logger, me(), null),
                        "{ players: [{ userId: \"%s\" }] }".formatted(other.id()),
                        ""));

        assertInvalidInput(payload, "ACCOUNTS_NOT_SUPPORTED", "sides[1].players[0].userId");
        assertThat(count("game")).isEqualTo(gamesBefore);
    }

    @Test
    void logGame_guestNameOfIdeographicSpaces_isNameBlank_notABadRequest() {
        Account logger = account("rec-ideographic");
        long gamesBefore = count("game");
        long guestsBefore = count("guest_participant");

        Map<String, Object> payload = logGameRaw(
                logger,
                input(
                        TENNIS_SINGLES,
                        yesterdayInChicago(),
                        side(logger, me(), null),
                        side(logger, guest("　　"), null),
                        ""));

        assertInvalidInput(payload, "NAME_BLANK", "sides[1].players[0].newGuestName");
        assertThat(count("game")).isEqualTo(gamesBefore);
        assertThat(count("guest_participant")).isEqualTo(guestsBefore);
    }

    @Test
    void logGame_withANewLocation_savesIt() {
        Account logger = account("rec-location");

        String gameId = loggedGameId(logGameRaw(
                logger,
                input(
                        TENNIS_SINGLES,
                        yesterdayInChicago(),
                        side(logger, me(), null),
                        side(logger, guest("Dave"), null),
                        """
                        location: {
                          name: "Court 3"
                          address: { street: "1 Lakeshore Dr", city: "Chicago", state: "IL", postalCode: "60601", country: "US" }
                        }
                        """)));

        Map<String, Object> location = logger.tester()
                .document("query { game(id: %s) { location { name address { city } } } }".formatted(gameId))
                .execute()
                .path("game.location")
                .entity(MAP)
                .get();
        assertThat(location).containsEntry("name", "Court 3");
        assertThat(map(location.get("address"))).containsEntry("city", "Chicago");
    }

    @Test
    void logGame_inOrganizedByMeAndMyGames_inOwnUserIdListOnlyIfTheLoggerPlayed() {
        Account logger = account("rec-lists");
        String played = logTennisSingles(logger, me(), guest("Dave"), true);
        String notPlayed = logTennisSingles(logger, guest("Ann"), guest("Bo"), true);

        assertThat(gameIds(logger, "organizedByMe: true")).containsExactlyInAnyOrder(played, notPlayed);
        assertThat(gameIds(logger, "myGames: true")).containsExactlyInAnyOrder(played, notPlayed);
        assertThat(gameIds(logger, "userId: \"%s\"".formatted(logger.id()))).containsExactly(played);
    }

    @Test
    void logGame_strangerCannotReadIt_sameAnswerAsAPrivateGame() {
        Account logger = account("rec-private-logger");
        Account stranger = account("rec-private-stranger");
        String logged = logTennisSingles(logger, me(), guest("Dave"), false);
        String planned = logger.tester()
                .document("""
                        mutation {
                          createGame(input: { tennis: {
                            startDate: "2026-04-01T18:00:00Z"
                            metadata: { format: SINGLES }
                            visibility: PRIVATE
                          }}) {
                            ... on CreateGameResponse { game { id } }
                          }
                        }
                        """)
                .execute()
                .path("createGame.game.id")
                .entity(String.class)
                .get();

        List<String> loggedAnswer = strangerReadErrors(stranger, logged);
        assertThat(loggedAnswer).hasSize(1).first().asString().startsWith("FORBIDDEN: ");
        assertThat(loggedAnswer).isEqualTo(strangerReadErrors(stranger, planned));
    }

    @Test
    void logGame_loggerCanSaveOwnStats_selfReport() {
        Account logger = account("rec-own-stats");
        String gameId = logBasketball(logger, named("Hoopers", me()), named("Rivals", guest("Ann")), true);

        logger.tester()
                .document("""
                        mutation {
                          saveBasketballStats(input: { userId: %s, gameId: %s, assists: 4 }) {
                            __typename
                            ... on SaveBasketballStatsResponse { basketballStats { assists } }
                          }
                        }
                        """.formatted(logger.id(), gameId))
                .execute()
                .path("saveBasketballStats.__typename")
                .entity(String.class)
                .isEqualTo("SaveBasketballStatsResponse")
                .path("saveBasketballStats.basketballStats.assists")
                .entity(Integer.class)
                .isEqualTo(4);
    }

    private String memberMutation(Account caller, String call) {
        String field = call.substring(0, call.indexOf('('));
        return caller.tester()
                .document("mutation { " + call + " { __typename } }")
                .execute()
                .path(field + ".__typename")
                .entity(String.class)
                .get();
    }

    private long gamesFor(Account logger, UUID requestId) {
        return jdbcTemplate.queryForObject(
                "SELECT count(*) FROM game WHERE result_recorded_by_id = ? AND record_request_id = ?",
                Long.class,
                logger.id(),
                requestId);
    }

    private static String singlesInput(Account logger, UUID requestId, String start) {
        return input(requestId, TENNIS_SINGLES, start, side(logger, me(), null), side(logger, guest("Dave"), null), "");
    }

    private List<String> strangerReadErrors(Account stranger, String gameId) {
        List<String> answer = new ArrayList<>();
        stranger.tester()
                .document("query { game(id: %s) { id } }".formatted(gameId))
                .execute()
                .errors()
                .satisfy(errors -> {
                    for (ResponseError error : errors) {
                        answer.add(error.getExtensions().get("classification") + ": " + error.getMessage());
                    }
                });
        return answer;
    }

    private Map<String, Object> readSingles(Account logger, String gameId) {
        return logger.tester()
                .document("""
                        query {
                          game(id: %s) {
                            scoreRecorded
                            viewerGameRole
                            participants(first: 10) {
                              edges { node {
                                ... on IndividualParticipant {
                                  participant {
                                    __typename
                                    ... on User { id }
                                    ... on GuestParticipant { displayName }
                                  }
                                  metadata { ... on TennisParticipantMetadata { setsWon sets { gamesWon } } }
                                }
                              } }
                            }
                          }
                        }
                        """.formatted(gameId))
                .execute()
                .path("game")
                .entity(MAP)
                .get();
    }

    private Map<String, Object> readStart(Account logger, String gameId) {
        return logger.tester()
                .document("query { game(id: %s) { startDay startDate } }".formatted(gameId))
                .execute()
                .path("game")
                .entity(MAP)
                .get();
    }

    private List<String> gameIds(Account viewer, String filter) {
        return viewer.tester()
                .document("query { games(input: { %s }, first: 20) { edges { node { id } } } }".formatted(filter))
                .execute()
                .path("games.edges[*].node.id")
                .entityList(String.class)
                .get();
    }

    private long count(String table) {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }

    private static String loggedGameId(Map<String, Object> payload) {
        assertThat(payload).containsEntry("__typename", "LogGameResponse");
        return (String) map(payload.get("game")).get("id");
    }

    private static void assertInvalidInput(Map<String, Object> payload, String code, String field) {
        assertThat(payload)
                .containsEntry("__typename", "InvalidInputError")
                .containsEntry("code", code)
                .containsEntry("field", field);
    }

    private static String input(String sport, String start, String one, String two, String extra) {
        return input(UUID.randomUUID(), sport, start, one, two, extra);
    }

    private static String input(UUID requestId, String sport, String start, String one, String two, String extra) {
        return """
                {
                  requestId: "%s"
                  sport: %s
                  start: %s
                  sides: [%s, %s]
                  visibility: PRIVATE
                  %s
                }
                """.formatted(requestId, sport, start, one, two, extra);
    }

    private static String dateOnly(LocalDate date, ZoneId zone) {
        return "{ date: \"%s\", timeZone: \"%s\" }".formatted(date, zone.getId());
    }

    private static String yesterdayInChicago() {
        return dateOnly(LocalDate.now(CHICAGO).minusDays(1), CHICAGO);
    }

    private static String side(Account logger, LogSide side, String score) {
        String players = side.players().stream()
                .map(player -> player.me()
                        ? "{ userId: \"%s\" }".formatted(logger.id())
                        : "{ newGuestName: \"%s\" }".formatted(player.guestName()))
                .collect(Collectors.joining(", "));
        StringBuilder literal =
                new StringBuilder("{ players: [").append(players).append("]");
        if (side.name() != null) {
            literal.append(", name: \"").append(side.name()).append("\"");
        }
        if (score != null) {
            literal.append(", score: ").append(score);
        }
        return literal.append(" }").toString();
    }

    private static List<Map<String, Object>> nodes(Map<String, Object> game) {
        return listOfMaps(map(game.get("participants")).get("edges")).stream()
                .map(edge -> map(edge.get("node")))
                .toList();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object value) {
        return (Map<String, Object>) value;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> listOfMaps(Object value) {
        return (List<Map<String, Object>>) value;
    }
}
