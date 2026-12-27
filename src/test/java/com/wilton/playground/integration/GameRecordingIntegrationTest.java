package com.wilton.playground.integration;

import static com.wilton.playground.integration.StatsTestClient.assertAssistsSaved;
import static com.wilton.playground.integration.StatsTestClient.saveAssists;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.graphql.ResponseError;

class GameRecordingIntegrationTest extends AbstractGameRecordingIntegrationTest {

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
        assertThat(twentyFirst).containsEntry("__typename", "RateLimitedError");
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

        assertThat(refused).containsEntry("__typename", "InputError");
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
        assertThat(mutationTypename(
                        dev, "transferGameOwnership(input: { gameId: %s, userId: %s })".formatted(gameId, fay.id())))
                .isEqualTo("TransferGameOwnershipResponse");
        assertThat(mutationTypename(
                        fay, "removeGameEditor(input: { gameId: %s, userId: %s })".formatted(gameId, dev.id())))
                .isEqualTo("RemoveGameEditorResponse");

        assertRefused(dev, "logGame(input: %s)".formatted(twoGuests));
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
                            gameStatus origin startDay startDate statEntryMode visibility
                            recording { recordedBy { id firstName } recordedAt }
                            participants(first: 10) {
                              edges { node {
                                ... on TeamInstance {
                                  name
                                  roster { ... on User { id } }
                                  guests { displayName addedBy { id } }
                                  score { ... on PointsScore { points } }
                                  can(action: JOIN)
                                }
                              } }
                            }
                            invite: can(action: INVITE)
                            start: can(action: START)
                            end: can(action: END)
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
                .containsEntry("statEntryMode", "SELF_REPORT")
                .containsEntry("visibility", "PRIVATE");
        Map<String, Object> recording = map(game.get("recording"));
        assertThat(map(recording.get("recordedBy")))
                .containsEntry("id", logger.id().toString())
                .containsEntry("firstName", "Test");
        assertThat(recording.get("recordedAt")).isNotNull();
        assertThat(game)
                .containsEntry("invite", false)
                .containsEntry("start", false)
                .containsEntry("end", false);

        List<Map<String, Object>> teams = nodes(game);
        assertThat(teams).hasSize(2).allSatisfy(team -> assertThat(team).containsEntry("can", false));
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
        assertThat(hoopers).containsEntry("score", Map.of("points", 21));
        Map<String, Object> rivals = teams.get(1);
        assertThat(rivals).containsEntry("name", "Rivals");
        assertThat(listOfMaps(rivals.get("roster"))).isEmpty();
        assertThat(listOfMaps(rivals.get("guests")))
                .extracting(guest -> guest.get("displayName"))
                .containsExactlyInAnyOrder("Ann", "Bo");
        assertThat(rivals).containsEntry("score", Map.of("points", 15));
    }

    @Test
    void logGame_volleyball_withScore_readsBack() {
        Account logger = account("rec-volleyball");

        String gameId = loggedGameId(logGameRaw(
                logger,
                input(
                        "{ volleyball: { format: INDOOR } }",
                        yesterdayInChicago(),
                        side(logger, named("Spikers", me()), "{ sets: [{ points: 25 }, { points: 20 }] }"),
                        side(logger, named("Diggers", guest("Ann")), "{ sets: [{ points: 18 }, { points: 25 }] }"),
                        "")));

        Map<String, Object> game = logger.tester()
                .document("""
                        query {
                          game(id: %s) {
                            participants(first: 10) {
                              edges { node { score { ... on SetsScore { setsWon sets { points } } } } }
                            }
                          }
                        }
                        """.formatted(gameId))
                .execute()
                .path("game")
                .entity(MAP)
                .get();
        assertThat(nodes(game))
                .extracting(side -> map(side.get("score")))
                .containsExactly(
                        Map.of("setsWon", 1, "sets", List.of(Map.of("points", 25), Map.of("points", 20))),
                        Map.of("setsWon", 1, "sets", List.of(Map.of("points", 18), Map.of("points", 25))));
    }

    @Test
    void logGame_zeroZero_isAScore() {
        Account logger = account("rec-zero-zero");

        String gameId = loggedGameId(logGameRaw(
                logger,
                input(
                        BASKETBALL,
                        yesterdayInChicago(),
                        side(logger, named("Hoopers", me()), "{ points: 0 }"),
                        side(logger, named("Rivals", guest("Ann")), "{ points: 0 }"),
                        "")));

        assertThat(teamScores(logger, gameId)).containsExactly(Map.of("points", 0), Map.of("points", 0));
    }

    @Test
    void logGame_singles_meVsGuest_noScore_scoreIsNull() {
        Account logger = account("rec-singles-noscore");

        String gameId = logTennisSingles(logger, me(), guest("Dave"), false);

        List<Map<String, Object>> sides = nodes(readSingles(logger, gameId));
        assertThat(sides).hasSize(2);
        assertThat(map(sides.get(0).get("participant")))
                .containsEntry("__typename", "User")
                .containsEntry("id", logger.id().toString());
        assertThat(map(sides.get(1).get("participant")))
                .containsEntry("__typename", "GuestParticipant")
                .containsEntry("displayName", "Dave");
        assertThat(sides).allSatisfy(side -> assertThat(side).containsEntry("score", null));
    }

    @Test
    void logGame_singles_twoGuests_loggerNotOnASide() {
        Account logger = account("rec-singles-two-guests");

        String gameId = logTennisSingles(logger, guest("Dave"), guest("Ann"), true);

        Map<String, Object> game = readSingles(logger, gameId);
        assertThat(game).containsEntry("can", true).containsEntry("outcome", "SCORE_ENTERED");
        assertThat(nodes(game))
                .extracting(side -> map(side.get("participant")))
                .extracting(participant -> participant.get("__typename"), participant -> participant.get("displayName"))
                .containsExactly(tuple("GuestParticipant", "Dave"), tuple("GuestParticipant", "Ann"));
        assertThat(nodes(game))
                .extracting(side -> map(side.get("score")))
                .containsExactly(
                        Map.of("setsWon", 2, "sets", List.of(Map.of("games", 6), Map.of("games", 6))),
                        Map.of("setsWon", 0, "sets", List.of(Map.of("games", 3), Map.of("games", 4))));
    }

    @Test
    void logGame_dateOnly_kiritimati_rowPassesTheCheck() {
        Account logger = account("rec-kiritimati");
        ZoneId kiritimati = ZoneId.of("Pacific/Kiritimati");
        LocalDate today = LocalDate.now(kiritimati);

        Map<String, Object> payload =
                logGameRaw(logger, singlesInput(logger, UUID.randomUUID(), dateOnly(today, kiritimati)));

        Map<String, Object> game = readStart(logger, loggedGameId(payload));
        assertThat(game)
                .containsEntry("startDay", today.toString())
                .containsEntry(
                        "startDate", today.atStartOfDay(kiritimati).toInstant().toString());
    }

    @Test
    void logGame_timed_startDayNull_startDateIsAtInTheTimeZone() {
        Account logger = account("rec-timed");
        ZoneId london = ZoneId.of("Europe/London");
        Instant twoHoursAgo = Instant.now().minus(2, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS);
        LocalDateTime at = LocalDateTime.ofInstant(twoHoursAgo, london);

        Map<String, Object> payload = logGameRaw(
                logger,
                singlesInput(
                        logger,
                        UUID.randomUUID(),
                        "{ date: \"%s\", at: \"%s\", timeZone: \"Europe/London\" }".formatted(at.toLocalDate(), at)));

        Map<String, Object> game = readStart(logger, loggedGameId(payload));
        assertThat(game).containsEntry("startDay", null).containsEntry("startDate", twoHoursAgo.toString());
    }

    @Test
    void logGame_atInTheMaxParsableYear_isABadRequest_nothingSaved() {
        Account logger = account("rec-extreme-at");
        long gamesBefore = count("game");
        String input = singlesInput(
                logger,
                UUID.randomUUID(),
                "{ date: \"%s\", at: \"+999999999-12-31T23:59:59\", timeZone: \"Pacific/Kiritimati\" }"
                        .formatted(LocalDate.now(ZoneId.of("Pacific/Kiritimati"))));

        Map<String, Object> answer = body(logger, "mutation { logGame(input: %s) { __typename } }".formatted(input));

        assertThat(refusal(answer, "logGame").classification()).isEqualTo("BAD_REQUEST");
        assertThat(count("game")).isEqualTo(gamesBefore);
    }

    @Test
    void logGame_guestNameOfIdeographicSpaces_isInput_notABadRequest() {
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

        assertThat(payload).containsEntry("__typename", "InputError");
        assertThat(count("game")).isEqualTo(gamesBefore);
        assertThat(count("guest_participant")).isEqualTo(guestsBefore);
    }

    @ParameterizedTest(name = "guest {0}, side {1}, caption {2}")
    @CsvSource({"51, 9, 9", "9, 51, 9", "9, 9, 1001"})
    void logGame_textOverItsLimit_isInput_nothingSaved(int guestName, int sideName, int caption) {
        Account logger = account("rec-too-long");
        long gamesBefore = count("game");

        Map<String, Object> payload = logGameRaw(
                logger,
                input(
                        BASKETBALL,
                        yesterdayInChicago(),
                        side(logger, me(), null),
                        side(logger, named("s".repeat(sideName), guest("g".repeat(guestName))), null),
                        "description: \"%s\"".formatted("c".repeat(caption))));

        assertThat(payload).containsEntry("__typename", "InputError");
        assertThat(count("game")).isEqualTo(gamesBefore);
    }

    @Test
    void aWrongKind_isRefused() {
        Account logger = account("rec-other-sport");
        long gamesBefore = count("game");
        long guestsBefore = count("guest_participant");

        Map<String, Object> payload = logGameRaw(
                logger,
                input(
                        BASKETBALL,
                        yesterdayInChicago(),
                        side(logger, me(), "{ points: 21 }"),
                        side(logger, guest("Dave"), "{ tennisSets: [{ games: 3 }] }"),
                        ""));

        assertThat(payload).containsEntry("__typename", "RefusedError");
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
                            requestId: "%s"
                            localStart: "2026-04-01T18:00", timeZone: "UTC"
                            metadata: { format: SINGLES }
                            visibility: PRIVATE
                          }}) {
                            ... on CreateGameResponse { game { id } }
                          }
                        }
                        """.formatted(UUID.randomUUID()))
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

        assertAssistsSaved(saveAssists(logger.tester(), logger.id(), gameId, 4), 4);
    }

    @Test
    void unscoredLog_ownerAddsScore_readsBack() {
        Account logger = account("rec-score-later");
        String gameId = logTennisSingles(logger, me(), guest("Dave"), false);

        String answer = mutationTypename(
                logger,
                saveGameScore(
                        sidesOf(gameId, "individual_participant"),
                        "{ tennisSets: [{ games: 6 }, { games: 6 }] }",
                        "{ tennisSets: [{ games: 3 }, { games: 4 }] }"));

        assertThat(answer).isEqualTo("SaveGameScoreResponse");
        assertThat(nodes(readSingles(logger, gameId)))
                .extracting(side -> map(side.get("score")))
                .containsExactly(
                        Map.of("setsWon", 2, "sets", List.of(Map.of("games", 6), Map.of("games", 6))),
                        Map.of("setsWon", 0, "sets", List.of(Map.of("games", 3), Map.of("games", 4))));
    }

    @Test
    void unscoredLog_addingATeamSide_staysUnscored() {
        Account logger = account("rec-add-side");
        String gameId = logBasketball(logger, named("Hoopers", me()), named("Rivals", guest("Ann")), false);

        String answer = mutationTypename(
                logger,
                "addGameParticipant(input: { teamInstance: { requestId: \"%s\", gameId: %s, name: \"Third\" } })"
                        .formatted(UUID.randomUUID(), gameId));

        assertThat(answer).isEqualTo("AddGameParticipantResponse");
        assertThat(teamScores(logger, gameId)).containsExactly(null, null, null);
    }

    @Test
    void unscoredTeamLog_ownerAddsScore_isSaved() {
        Account logger = account("rec-team-score-later");
        String gameId = logBasketball(logger, named("Hoopers", me()), named("Rivals", guest("Ann")), false);

        String answer = mutationTypename(
                logger, saveGameScore(sidesOf(gameId, "team_instance"), "{ points: 21 }", "{ points: 15 }"));

        assertThat(answer).isEqualTo("SaveGameScoreResponse");
        assertThat(jdbcTemplate.queryForList(
                        "SELECT points FROM points_score ORDER BY team_instance_id", Integer.class))
                .containsExactly(21, 15);
    }

    @Test
    void updateGame_leavesTheTokenUnchanged() {
        Account logger = account("rec-token-stale");
        String gameId = logTennisSingles(logger, me(), guest("Dave"), false);
        String token = storedTokenOf(gameId);

        String answer = mutationTypename(logger, """
                updateGame(input: { id: %s, location: {
                  name: "Court 3"
                  address: { street: "1 Lakeshore Dr", city: "Chicago", state: "IL", postalCode: "60601", country: "US" }
                } })""".formatted(gameId));

        assertThat(answer).isEqualTo("UpdateGameResponse");
        assertThat(token.matches("^[A-Za-z0-9_-]{22}$")).isTrue();
        assertThat(storedTokenOf(gameId).equals(token)).isTrue();
    }

    private static List<Object> teamScores(Account reader, String gameId) {
        Map<String, Object> game = field(body(reader, """
                        query {
                          game(id: %s) {
                            participants(first: 10) { edges { node { score { ... on PointsScore { points } } } } }
                          }
                        }
                        """.formatted(gameId)), "game");
        return nodes(game).stream().map(side -> side.get("score")).toList();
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
                            outcome
                            can(action: DELETE)
                            participants(first: 10) {
                              edges { node {
                                ... on IndividualParticipant {
                                  participant {
                                    __typename
                                    ... on User { id }
                                    ... on GuestParticipant { displayName }
                                  }
                                  score { ... on TennisScore { setsWon sets { games } } }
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

    private static List<Map<String, Object>> nodes(Map<String, Object> game) {
        return listOfMaps(map(game.get("participants")).get("edges")).stream()
                .map(edge -> map(edge.get("node")))
                .toList();
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> listOfMaps(Object value) {
        return (List<Map<String, Object>>) value;
    }
}
