package com.wilton.playground.integration;

import static com.wilton.playground.integration.RosterMutations.ATHLETE_ADDED;
import static com.wilton.playground.integration.RosterMutations.SIDE_ADDED;
import static com.wilton.playground.integration.RosterMutations.SIDE_REMOVED;
import static com.wilton.playground.integration.RosterMutations.addSide;
import static com.wilton.playground.integration.RosterMutations.addToSingles;
import static com.wilton.playground.integration.RosterMutations.removeSide;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.shared.GameVisibility;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;

abstract class AbstractGameRecordingIntegrationTest extends AbstractIntegrationTest {

    static final ZoneId CHICAGO = ZoneId.of("America/Chicago");
    static final ParameterizedTypeReference<Map<String, Object>> MAP = new ParameterizedTypeReference<>() {};
    static final String TENNIS_SINGLES = "{ tennis: { format: SINGLES } }";
    static final String BASKETBALL = "{ basketball: { format: FIVE_ON_FIVE } }";
    static final String ATHLETE = "athlete { id person { name user { id } } }";

    record Account(HttpGraphQlTester tester, Long id) {}

    record Refusal(Object message, Object classification) {}

    record LogAthlete(boolean me, String guestName, Long userId, Long guestId) {}

    record LogSide(String name, List<LogAthlete> athletes) {}

    record Sides(String gameId, Long first, Long second) {}

    static LogSide me() {
        return new LogSide(null, List.of(new LogAthlete(true, null, null, null)));
    }

    static LogSide guest(String name) {
        return new LogSide(null, List.of(new LogAthlete(false, name, null, null)));
    }

    static LogSide guestId(Long id) {
        return new LogSide(null, List.of(new LogAthlete(false, null, null, id)));
    }

    static LogSide player(Account account) {
        return new LogSide(null, List.of(new LogAthlete(false, null, account.id(), null)));
    }

    static LogSide named(String teamName, LogSide... athletes) {
        List<LogAthlete> all = new ArrayList<>();
        for (LogSide side : athletes) {
            all.addAll(side.athletes());
        }
        return new LogSide(teamName, all);
    }

    @Autowired
    JdbcTemplate jdbcTemplate;

    Account account(String sub) {
        HttpGraphQlTester tester = authenticatedTester(sub);
        return new Account(tester, getCurrentUserId(tester));
    }

    List<Long> toldWith(String template) {
        awaitEventPublicationsDrained();
        return jdbcTemplate.queryForList(
                "SELECT user_id FROM notification WHERE template = ? ORDER BY user_id", Long.class, template);
    }

    Map<Long, String> answersOf(String gameId) {
        Map<Long, String> answers = new HashMap<>();
        jdbcTemplate.query(
                "SELECT p.user_id, a.answer FROM game_athlete a JOIN person p ON p.id = a.person_id"
                        + " WHERE a.game_id = ? AND p.user_id IS NOT NULL",
                row -> {
                    answers.put(row.getLong("user_id"), row.getString("answer"));
                },
                Long.valueOf(gameId));
        return answers;
    }

    static ZoneId whereItIsMidday() {
        int hoursAhead = 12 - ZonedDateTime.now(ZoneOffset.UTC).getHour();
        return ZoneId.of("Etc/GMT%+d".formatted(-hoursAhead));
    }

    String venue(String name, double latitude, double longitude) {
        return jdbcTemplate.queryForObject(
                "INSERT INTO venue (id, name, street, city, country, geo)"
                        + " VALUES (nextval('venue_seq'), ?, '12 Example Street', 'Test City', 'US',"
                        + " ST_Point(?, ?, 4326)::geography) RETURNING id",
                String.class,
                name,
                longitude,
                latitude);
    }

    static String startedGame(Account owner, String sport, String metadata, Account... players) {
        Map<String, Object> created = mutation(
                owner,
                "createGame(input: { sport: { %s: { %s } }, requestId: \"%s\", localStart: \"2026-04-01T18:00\", timeZone: \"UTC\", visibility: PUBLIC })"
                        .formatted(sport, metadata, UUID.randomUUID()),
                "... on CreateGameResponse { game { id } }");
        String gameId = (String) map(created.get("game")).get("id");
        if (metadata.contains("SINGLES")) {
            for (Account player : players) {
                assertThat(mutationTypename(owner, addToSingles(gameId, player.id())))
                        .isEqualTo(ATHLETE_ADDED);
            }
        } else {
            Object[] userIds = Arrays.stream(players).map(Account::id).toArray();
            assertThat(mutationTypename(owner, addSide(gameId, "Home", userIds)))
                    .isEqualTo(SIDE_ADDED);
        }
        assertThat(mutationTypename(owner, "startGame(input: { id: %s })".formatted(gameId)))
                .isEqualTo("StartGameResponse");
        return gameId;
    }

    String loggedForTheLink(Account logger, String sport, LogSide one, LogSide two) {
        return loggedGameId(logGameRaw(
                logger,
                input(
                        UUID.randomUUID(),
                        GameVisibility.LINK,
                        sport,
                        yesterdayInChicago(),
                        side(logger, one, null),
                        side(logger, two, null),
                        "")));
    }

    String tokenOf(Account member, String gameId) {
        Map<String, Object> game = member.tester()
                .document("query($id: ID!) { game(id: $id) { shareToken } }")
                .variable("id", gameId)
                .execute()
                .path("game")
                .entity(MAP)
                .get();
        String token = (String) game.get("shareToken");
        assertThat(token).isNotNull();
        return token;
    }

    String storedTokenOf(String gameId) {
        String token = jdbcTemplate.queryForObject(
                "SELECT share_token FROM game WHERE id = ?", String.class, Long.parseLong(gameId));
        assertThat(token).isNotNull();
        return token;
    }

    void saveOwnStats(Account player, StatsMutation mutation, String gameId, String values) {
        StatsTestClient.save(
                        player.tester(),
                        mutation,
                        gameId,
                        "id",
                        StatsTestClient.row(rosters.placeOf(gameId, player.id()), values))
                .path(mutation.field() + ".__typename")
                .entity(String.class)
                .isEqualTo(mutation.responseType());
    }

    static Long accountOf(Map<String, Object> statsRow) {
        Object user = map(map(statsRow.get("athlete")).get("person")).get("user");
        return user == null ? null : Long.valueOf((String) map(user).get("id"));
    }

    static String playerOf(Map<String, Object> statsRow, Account viewer, Account member) {
        if (isNameless(map(map(statsRow.get("athlete")).get("person")))) {
            return "nobody";
        }
        Long id = accountOf(statsRow);
        if (viewer.id().equals(id)) {
            return "viewer";
        }
        return member.id().equals(id) ? "member" : "someone else";
    }

    static List<String> statGameIds(
            HttpGraphQlTester reader, String query, List<String> gameIds, List<String> userIds, List<String> tokens) {
        Map<String, Object> response = reader.document("""
                        query($gameIds: [ID!], $userIds: [ID!], $tokens: [String!]) {
                          %s(input: { gameIds: $gameIds, userIds: $userIds, shareTokens: $tokens }, first: 50) {
                            edges { node { game { id } } }
                          }
                        }
                        """.formatted(query))
                .variable("gameIds", gameIds)
                .variable("userIds", userIds)
                .variable("tokens", tokens)
                .execute()
                .returnResponse()
                .toMap();
        assertThat(response.get("errors")).isNull();
        return ((List<?>) map(map(response.get("data")).get(query)).get("edges"))
                .stream()
                        .map(edge -> (String)
                                map(map(map(edge).get("node")).get("game")).get("id"))
                        .toList();
    }

    void assertStatsReadableOnlyWithToken(Account member, Account stranger, String query, String gameId) {
        assertThat(statGameIds(stranger.tester(), query, List.of(gameId), null, null))
                .isEmpty();
        assertThat(statGameIds(stranger.tester(), query, List.of(gameId), null, List.of(tokenOf(member, gameId))))
                .containsExactly(gameId);
    }

    String logTennisSingles(Account logger, LogSide one, LogSide two, boolean withScore) {
        return logTennisSingles(logger, one, two, withScore, GameVisibility.PRIVATE);
    }

    String logTennisSingles(Account logger, LogSide one, LogSide two, boolean withScore, GameVisibility visibility) {
        return loggedGameId(logGameRaw(
                logger,
                input(
                        UUID.randomUUID(),
                        visibility,
                        TENNIS_SINGLES,
                        yesterdayInChicago(),
                        side(logger, one, withScore ? "{ tennisSets: [{ games: 6 }, { games: 6 }] }" : null),
                        side(logger, two, withScore ? "{ tennisSets: [{ games: 3 }, { games: 4 }] }" : null),
                        "")));
    }

    String logBasketball(Account logger, LogSide one, LogSide two, boolean withScore) {
        return loggedGameId(logGameRaw(
                logger,
                input(
                        BASKETBALL,
                        yesterdayInChicago(),
                        side(logger, one, withScore ? "{ points: 21 }" : null),
                        side(logger, two, withScore ? "{ points: 15 }" : null),
                        "")));
    }

    Map<String, Object> logGameRaw(Account logger, String inputJson) {
        return logger.tester()
                .document("""
                        mutation {
                          logGame(input: %s) {
                            __typename
                            ... on LogGameResponse { game { id } }
                          }
                        }
                        """.formatted(inputJson))
                .execute()
                .path("logGame")
                .entity(MAP)
                .get();
    }

    static Map<String, Object> mutation(Account caller, String call, String selection) {
        String field = call.substring(0, call.indexOf('('));
        return caller.tester()
                .document("mutation { " + call + " { __typename " + selection + " } }")
                .execute()
                .path(field)
                .entity(MAP)
                .get();
    }

    static String mutationTypename(Account caller, String call) {
        return (String) mutation(caller, call, "").get("__typename");
    }

    static void assertRefused(Account caller, String call) {
        assertThat(mutationTypename(caller, call)).isEqualTo("RefusedError");
    }

    static Map<String, Object> refusalWithoutReference(Account caller, String call) {
        Map<String, Object> answer = new HashMap<>(mutation(caller, call, "... on RefusedError { message reference }"));
        assertThat(answer.remove("reference")).isNotNull();
        return answer;
    }

    Sides plannedTeams(Account owner, String sport, String metadata, String visibility) {
        String gameId = plannedGame(owner, sport, metadata, visibility);
        for (String name : List.of("Home", "Away")) {
            assertThat(mutationTypename(owner, addSide(gameId, name))).isEqualTo(SIDE_ADDED);
        }
        return sidesOf(gameId);
    }

    Sides plannedSingles(Account owner, String sport) {
        String gameId = plannedGame(owner, sport, "{ format: SINGLES }", "PUBLIC");
        for (Account player : List.of(owner, account("planned-opponent"))) {
            assertThat(mutationTypename(owner, addToSingles(gameId, player.id())))
                    .isEqualTo(ATHLETE_ADDED);
        }
        return sidesOf(gameId);
    }

    String comingGame(Account owner, String sport, String visibility, Duration untilTheStart, Integer places) {
        String gameId = createdGame(owner, createGame(sport, visibility, untilTheStart, places));
        rosters.takeEverybodyOut(gameId);
        return gameId;
    }

    static String createGame(String sport, String visibility, Duration untilTheStart, Integer places) {
        LocalDateTime start =
                LocalDateTime.now(ZoneOffset.UTC).plus(untilTheStart).truncatedTo(ChronoUnit.SECONDS);
        return "createGame(input: { sport: %s, requestId: \"%s\", localStart: \"%s\", timeZone: \"UTC\", visibility: %s, places: %s })"
                .formatted(sport, UUID.randomUUID(), start, visibility, places);
    }

    static String createdGame(Account maker, String call) {
        Map<String, Object> created = mutation(maker, call, "... on CreateGameResponse { game { id } }");
        return (String) map(created.get("game")).get("id");
    }

    private static String plannedGame(Account owner, String sport, String metadata, String visibility) {
        Map<String, Object> created = mutation(
                owner,
                "createGame(input: { sport: { %s: %s }, requestId: \"%s\", localStart: \"2026-04-01T18:00\", timeZone: \"UTC\", visibility: %s })"
                        .formatted(sport, metadata, UUID.randomUUID(), visibility),
                "... on CreateGameResponse { game { id } }");
        return (String) map(created.get("game")).get("id");
    }

    Sides sidesOf(String gameId) {
        List<Long> ids = rosters.sidesOf(Long.valueOf(gameId));
        return new Sides(gameId, ids.getFirst(), ids.getLast());
    }

    void removeSecondTeam(Account caller, String gameId) {
        assertThat(mutationTypename(caller, removeSide(sidesOf(gameId).second())))
                .isEqualTo(SIDE_REMOVED);
    }

    static String saveGameScore(Sides sides, String first, String second) {
        return "saveGameScore(input: { gameId: %s, sides: [{ sideId: %d, score: %s }, { sideId: %d, score: %s }] })"
                .formatted(sides.gameId(), sides.first(), first, sides.second(), second);
    }

    static void block(Account blocker, Account blocked) {
        assertThat(mutationTypename(blocker, "blockUser(input: { userId: %s })".formatted(blocked.id())))
                .isEqualTo("BlockUserResponse");
    }

    static String loggedGameId(Map<String, Object> payload) {
        assertThat(payload).containsEntry("__typename", "LogGameResponse");
        return (String) map(payload.get("game")).get("id");
    }

    static String input(String sport, String start, String one, String two, String extra) {
        return input(UUID.randomUUID(), sport, start, one, two, extra);
    }

    static String input(UUID requestId, String sport, String start, String one, String two, String extra) {
        return input(requestId, GameVisibility.PRIVATE, sport, start, one, two, extra);
    }

    static String input(
            UUID requestId,
            GameVisibility visibility,
            String sport,
            String start,
            String one,
            String two,
            String extra) {
        return """
                {
                  requestId: "%s"
                  sport: %s
                  start: %s
                  sides: [%s, %s]
                  visibility: %s
                  %s
                }
                """.formatted(requestId, sport, start, one, two, visibility, extra);
    }

    static String dateOnly(LocalDate date, ZoneId zone) {
        return "{ date: \"%s\", timeZone: \"%s\" }".formatted(date, zone.getId());
    }

    static String yesterdayInChicago() {
        return dateOnly(LocalDate.now(CHICAGO).minusDays(1), CHICAGO);
    }

    static String side(Account logger, LogSide side, String score) {
        String athletes = side.athletes().stream()
                .map(athlete -> {
                    Long userId = athlete.me() ? logger.id() : athlete.userId();
                    if (userId != null) {
                        return "{ userId: \"%s\" }".formatted(userId);
                    }
                    return athlete.guestId() != null
                            ? "{ guestId: \"%s\" }".formatted(athlete.guestId())
                            : "{ newGuestName: \"%s\" }".formatted(athlete.guestName());
                })
                .collect(Collectors.joining(", "));
        StringBuilder literal =
                new StringBuilder("{ athletes: [").append(athletes).append("]");
        if (side.name() != null) {
            literal.append(", name: \"").append(side.name()).append("\"");
        }
        if (score != null) {
            literal.append(", score: ").append(score);
        }
        return literal.append(" }").toString();
    }

    List<String> namesOf(Account account) {
        Map<String, Object> row = jdbcTemplate.queryForMap(
                "SELECT username, display_name FROM playground_user WHERE id = ?", account.id());
        return row.values().stream()
                .filter(Objects::nonNull)
                .map(String::valueOf)
                .toList();
    }

    List<Long> rosterOf(String teamId) {
        return rosters.membersOfTeam(Long.valueOf(teamId));
    }

    String addUserCall(String teamId, Account account) {
        return rosters.addToTeam(teamId, account.id());
    }

    String removeUserCall(Object sideId, Account account) {
        return rosters.takeOff(sideId, account.id());
    }

    static Pattern idPattern(Account account) {
        return Pattern.compile("(?<![0-9])" + account.id() + "(?![0-9])");
    }

    static String namelessAthlete(Account reader, String gameId, String teamName) {
        Map<String, Object> game = field(body(reader, RosterQueries.ofGame(gameId, RosterQueries.ATHLETES)), "game");
        List<Map<String, Object>> nameless = athletesOfTeamNamed(game, teamName).stream()
                .filter(athlete -> isNameless(map(athlete.get("person"))))
                .toList();
        assertThat(nameless.size()).as("one athlete without a name").isEqualTo(1);
        return (String) nameless.getFirst().get("id");
    }

    static boolean isNameless(Map<String, Object> person) {
        return person.get("name") == null && person.get("user") == null;
    }

    static Map<String, Object> body(Account caller, String document) {
        return caller.tester().document(document).execute().returnResponse().toMap();
    }

    static List<Object> errorClassifications(Account caller, String document) {
        List<Map<String, Object>> errors = listOf(body(caller, document).get("errors"));
        assertThat(errors).as("errors").isNotNull();
        return errors.stream()
                .map(error -> map(error.get("extensions")).get("classification"))
                .toList();
    }

    static Map<String, Object> field(Map<String, Object> body, String name) {
        assertThat(body.get("errors") == null).as("no errors").isTrue();
        return map(map(body.get("data")).get(name));
    }

    static String typename(Map<String, Object> body, String name) {
        return (String) field(body, name).get("__typename");
    }

    @SuppressWarnings("unchecked")
    static Refusal refusal(Map<String, Object> body, String name) {
        Map<String, Object> data = map(body.get("data"));
        assertThat(data == null || data.get(name) == null)
                .as("no data for the field")
                .isTrue();
        List<Map<String, Object>> errors = (List<Map<String, Object>>) body.get("errors");
        assertThat(errors != null && errors.size() == 1).as("one error").isTrue();
        Map<String, Object> error = errors.getFirst();
        return new Refusal(error.get("message"), map(error.get("extensions")).get("classification"));
    }

    static List<Map<String, Object>> athletesOfTeamNamed(Map<String, Object> game, String teamName) {
        return listOf(game.get("sides")).stream()
                .filter(side -> teamName.equals(side.get("name")))
                .flatMap(side -> listOf(side.get("athletes")).stream())
                .toList();
    }

    static List<Object> guestNamesOf(Map<String, Object> side) {
        return listOf(side.get("athletes")).stream()
                .map(athlete -> map(athlete.get("person")))
                .filter(person -> person.get("user") == null)
                .map(person -> person.get("name"))
                .toList();
    }

    static List<Object> userIdsOf(Map<String, Object> side) {
        return listOf(side.get("athletes")).stream()
                .map(athlete -> map(athlete.get("person")).get("user"))
                .filter(Objects::nonNull)
                .map(user -> map(user).get("id"))
                .toList();
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> map(Object value) {
        return (Map<String, Object>) value;
    }

    @SuppressWarnings("unchecked")
    static List<Map<String, Object>> listOf(Object value) {
        return (List<Map<String, Object>>) value;
    }
}
