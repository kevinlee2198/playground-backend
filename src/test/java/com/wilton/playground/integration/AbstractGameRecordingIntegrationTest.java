package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.core.service.dto.event.GameSubscriptionEvent;
import com.wilton.playground.core.service.dto.event.TeamRosterUpdatedEvent;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.ZoneId;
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
    static final ZoneId GROUP_ZONE = ZoneId.of("America/New_York");
    static final ParameterizedTypeReference<Map<String, Object>> MAP = new ParameterizedTypeReference<>() {};
    static final String TENNIS_SINGLES = "{ tennis: { format: SINGLES } }";
    static final String BASKETBALL = "{ basketball: { format: FIVE_ON_FIVE } }";
    static final String ROSTER = "roster { __typename ... on User { id } ... on HiddenUser { id } }";
    static final String GAME_ROSTERS =
            "query { game(id: %s) { participants(first: 50) { edges { node { ... on TeamInstance { id name " + ROSTER
                    + " } } } } } }";
    static final String REMOVE_HIDDEN_USER = """
            mutation {
              removeHiddenUserFromTeamInstance(input: { teamInstanceId: %s, hiddenUserId: "%s" }) {
                __typename
                ... on Error { message }
                ... on RemoveHiddenUserFromTeamInstanceResponse { teamInstance { id %s } }
              }
            }
            """;

    record Account(HttpGraphQlTester tester, Long id) {}

    record Refusal(Object message, Object classification) {}

    record LogPlayer(boolean me, String guestName, Long userId, Long guestId) {}

    record LogSide(String name, List<LogPlayer> players) {}

    record Sides(String gameId, Long first, Long second) {}

    static LogSide me() {
        return new LogSide(null, List.of(new LogPlayer(true, null, null, null)));
    }

    static LogSide guest(String name) {
        return new LogSide(null, List.of(new LogPlayer(false, name, null, null)));
    }

    static LogSide guestId(Long id) {
        return new LogSide(null, List.of(new LogPlayer(false, null, null, id)));
    }

    static LogSide player(Account account) {
        return new LogSide(null, List.of(new LogPlayer(false, null, account.id(), null)));
    }

    static LogSide named(String teamName, LogSide... players) {
        List<LogPlayer> all = new ArrayList<>();
        for (LogSide side : players) {
            all.addAll(side.players());
        }
        return new LogSide(teamName, all);
    }

    @Autowired
    JdbcTemplate jdbcTemplate;

    Account account(String sub) {
        HttpGraphQlTester tester = authenticatedTester(sub);
        return new Account(tester, getCurrentUserId(tester));
    }

    static String startedGame(Account owner, String sport, String metadata, Account... players) {
        Map<String, Object> created = mutation(
                owner,
                "createGame(input: { %s: { requestId: \"%s\", startDate: \"2026-04-01T18:00:00Z\", metadata: { %s }, visibility: PUBLIC } })"
                        .formatted(sport, UUID.randomUUID(), metadata),
                "... on CreateGameResponse { game { id } }");
        String gameId = (String) map(created.get("game")).get("id");
        if (metadata.contains("SINGLES")) {
            for (Account player : players) {
                assertThat(mutationTypename(
                                owner,
                                "addGameParticipant(input: { individual: { gameId: %s, userId: %s } })"
                                        .formatted(gameId, player.id())))
                        .isEqualTo("AddGameParticipantResponse");
            }
        } else {
            String userIds = Arrays.stream(players)
                    .map(player -> player.id().toString())
                    .collect(Collectors.joining(", ", "userIds: [", "]"));
            assertThat(mutationTypename(
                            owner,
                            "addGameParticipant(input: { teamInstance: { requestId: \"%s\", gameId: %s, name: \"Home\", %s } })"
                                    .formatted(UUID.randomUUID(), gameId, userIds)))
                    .isEqualTo("AddGameParticipantResponse");
        }
        assertThat(mutationTypename(owner, "startGame(input: { id: %s })".formatted(gameId)))
                .isEqualTo("StartGameResponse");
        return gameId;
    }

    String loggedPublic(Account logger, String sport, LogSide one, LogSide two) {
        return loggedGameId(logGameRaw(
                logger,
                input(
                        UUID.randomUUID(),
                        GameVisibility.PUBLIC,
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

    static void saveOwnStats(Account player, StatsMutation mutation, String gameId, String values) {
        StatsTestClient.save(player.tester(), mutation, gameId, "id", StatsTestClient.row(player.id(), values))
                .path(mutation.field() + ".__typename")
                .entity(String.class)
                .isEqualTo(mutation.responseType());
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
            addParticipant(
                    owner,
                    "teamInstance: { requestId: \"%s\", gameId: %s, name: \"%s\" }"
                            .formatted(UUID.randomUUID(), gameId, name));
        }
        return sidesOf(gameId, "team_instance");
    }

    Sides plannedSingles(Account owner, String sport) {
        String gameId = plannedGame(owner, sport, "{ format: SINGLES }", "PUBLIC");
        for (Account player : List.of(owner, account("planned-opponent"))) {
            addParticipant(owner, "individual: { gameId: %s, userId: %d }".formatted(gameId, player.id()));
        }
        return sidesOf(gameId, "individual_participant");
    }

    private static String plannedGame(Account owner, String sport, String metadata, String visibility) {
        Map<String, Object> created = mutation(
                owner,
                "createGame(input: { %s: { requestId: \"%s\", startDate: \"2026-04-01T18:00:00Z\", metadata: %s, visibility: %s } })"
                        .formatted(sport, UUID.randomUUID(), metadata, visibility),
                "... on CreateGameResponse { game { id } }");
        return (String) map(created.get("game")).get("id");
    }

    private static void addParticipant(Account owner, String participant) {
        assertThat(mutationTypename(owner, "addGameParticipant(input: { %s })".formatted(participant)))
                .isEqualTo("AddGameParticipantResponse");
    }

    Sides sidesOf(String gameId, String table) {
        List<Long> ids = jdbcTemplate.queryForList(
                "SELECT id FROM " + table + " WHERE game_id = ? ORDER BY id", Long.class, Long.parseLong(gameId));
        return new Sides(gameId, ids.getFirst(), ids.getLast());
    }

    static String saveGameScore(Sides sides, String first, String second) {
        return "saveGameScore(input: { gameId: %s, sides: [{ participantId: %d, score: %s }, { participantId: %d, score: %s }] })"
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
        String players = side.players().stream()
                .map(player -> {
                    Long userId = player.me() ? logger.id() : player.userId();
                    if (userId != null) {
                        return "{ userId: \"%s\" }".formatted(userId);
                    }
                    return player.guestId() != null
                            ? "{ guestId: \"%s\" }".formatted(player.guestId())
                            : "{ newGuestName: \"%s\" }".formatted(player.guestName());
                })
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

    List<String> namesOf(Account account) {
        Map<String, Object> row = jdbcTemplate.queryForMap(
                "SELECT username, display_name FROM playground_user WHERE id = ?", account.id());
        return row.values().stream()
                .filter(Objects::nonNull)
                .map(String::valueOf)
                .toList();
    }

    List<Long> rosterOf(String teamId) {
        return jdbcTemplate.queryForList(
                "SELECT user_id FROM team_instance_members WHERE team_instance_id = ?",
                Long.class,
                Long.parseLong(teamId));
    }

    String gameFromSeries(Account creator, String seriesId) {
        LocalDate occurrenceDate = jdbcTemplate
                .queryForObject(
                        "select dtstart from game_series where id = ?", Timestamp.class, Long.parseLong(seriesId))
                .toInstant()
                .atZone(GROUP_ZONE)
                .toLocalDate();
        Map<String, Object> created = mutation(
                creator,
                "createGameFromSeriesOccurrence(input: { seriesId: %s, occurrenceDate: \"%s\" })"
                        .formatted(seriesId, occurrenceDate),
                "... on CreateGameFromSeriesOccurrenceResponse { game { id } }");
        assertThat(created.get("__typename")).isEqualTo("CreateGameFromSeriesOccurrenceResponse");
        return (String) map(created.get("game")).get("id");
    }

    static Map<String, Object> removeByHandle(Account caller, String teamId, String handle) {
        return body(caller, REMOVE_HIDDEN_USER.formatted(teamId, handle, ROSTER));
    }

    static boolean rosterUpdateOf(GameSubscriptionEvent event, String teamId) {
        return event instanceof TeamRosterUpdatedEvent updated
                && updated.teamInstanceId().equals(Long.parseLong(teamId));
    }

    static Pattern idPattern(Account account) {
        return Pattern.compile("(?<![0-9])" + account.id() + "(?![0-9])");
    }

    static String hiddenHandle(Account reader, String gameId, String teamName) {
        Map<String, Object> game = field(body(reader, GAME_ROSTERS.formatted(gameId)), "game");
        List<Map<String, Object>> hidden = rosterOfTeamNamed(game, teamName).stream()
                .filter(entry -> "HiddenUser".equals(entry.get("__typename")))
                .toList();
        assertThat(hidden.size()).as("one hidden entry").isEqualTo(1);
        return (String) hidden.getFirst().get("id");
    }

    static Map<String, Object> body(Account caller, String document) {
        return caller.tester().document(document).execute().returnResponse().toMap();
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

    @SuppressWarnings("unchecked")
    static List<Map<String, Object>> rosterOfTeamNamed(Map<String, Object> game, String teamName) {
        for (Object edge : (List<?>) map(game.get("participants")).get("edges")) {
            Map<String, Object> node = map(map(edge).get("node"));
            if (teamName.equals(node.get("name"))) {
                return (List<Map<String, Object>>) node.get("roster");
            }
        }
        return List.of();
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> map(Object value) {
        return (Map<String, Object>) value;
    }
}
