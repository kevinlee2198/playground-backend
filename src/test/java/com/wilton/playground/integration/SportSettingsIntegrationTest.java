package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.shared.SportType;
import graphql.schema.GraphQLEnumType;
import graphql.schema.GraphQLInputObjectField;
import graphql.schema.GraphQLInputObjectType;
import graphql.schema.GraphQLNamedType;
import graphql.schema.GraphQLTypeUtil;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.execution.GraphQlSource;

@Tag("conventions")
class SportSettingsIntegrationTest extends AbstractGameRecordingIntegrationTest {

    @Autowired
    private GraphQlSource graphQlSource;

    private Account owner;

    @BeforeEach
    void provisionTheOwner() {
        owner = account("settings-owner");
    }

    @ParameterizedTest
    @EnumSource
    void everySettingOfAGame_isCreatedChangedAndCleared_byItselfAndWithTheOthers(SportType sport) {
        Map<String, Object> expected = firstValues(sport);
        String gameId = createGame(sport, expected);
        assertThat(settingsOf(gameId, sport)).as("created").isEqualTo(answer(sport, expected));

        Map<String, Object> changes = values(inputOf("GameMetadataInput", sport), 1);
        changes.forEach((setting, value) -> {
            update(gameId, sport, "{ %s: %s }".formatted(setting, value));
            expected.put(setting, value);
            assertThat(settingsOf(gameId, sport)).as("%s changed", setting).isEqualTo(answer(sport, expected));
        });
        changes.keySet().forEach(setting -> {
            update(gameId, sport, "{ %s: null }".formatted(setting));
            expected.put(setting, null);
            assertThat(settingsOf(gameId, sport)).as("%s cleared", setting).isEqualTo(answer(sport, expected));
        });
        update(gameId, sport, literal(changes));
        expected.putAll(changes);
        assertThat(settingsOf(gameId, sport)).as("all changed at once").isEqualTo(answer(sport, expected));
    }

    @ParameterizedTest
    @EnumSource
    void everyDefaultOfALeague_isRead(SportType sport) {
        LeagueTestFixtures fixtures = new LeagueTestFixtures(owner.tester());
        String leagueId = fixtures.createLeague(
                fixtures.createOrganization("Settings Org"),
                "Settings League",
                "PUBLIC",
                "%s: %s".formatted(fieldOf(sport), literal(firstValues(sport))));

        assertThat(read(sport, "league", "idOrSlug: \"%s\"".formatted(leagueId), "gameDefaults"))
                .isEqualTo(answer(sport, firstValues(sport)));
    }

    @ParameterizedTest
    @EnumSource
    void aRuleOfZeroOrLess_isRefusedWhereverARuleIsEntered_andNothingIsStored(SportType sport) {
        Map<String, Object> settings = firstValues(sport);
        String gameId = createGame(sport, settings);
        String organizationId = new LeagueTestFixtures(owner.tester()).createOrganization("Settings Org");
        GroupTestFixtures groups = new GroupTestFixtures(owner.tester());
        String groupId = groups.createGroup("Settings Group");
        String seriesId =
                groups.createSeries(groupId, "Settings Series", "%s: %s".formatted(fieldOf(sport), literal(settings)));
        List<Entry> entries = entries(sport, gameId, organizationId, groupId, seriesId);
        Map<String, Object> stored = stored(gameId, sport, seriesId);

        for (Entry entry : entries) {
            entry.settings().forEach((rule, value) -> {
                if (value instanceof Integer) {
                    assertRefused(sport, entry, rule, 0);
                    assertRefused(sport, entry, rule, -1);
                }
            });
        }
        assertThat(stored(gameId, sport, seriesId)).isEqualTo(stored);

        for (Entry entry : entries) {
            assertThat(mutationTypename(owner, entry.call(sport, entry.settings())))
                    .as("the same entry with rules above zero")
                    .endsWith("Response");
        }
    }

    private record Entry(String template, Map<String, Object> settings) {

        String call(SportType sport, Map<String, Object> settings) {
            return template.formatted(fieldOf(sport) + ": " + literal(settings));
        }
    }

    private List<Entry> entries(
            SportType sport, String gameId, String organizationId, String groupId, String seriesId) {
        Map<String, Object> settings = firstValues(sport);
        boolean singles = settings.containsValue("SINGLES");
        String logged = input(
                "{ %s }",
                yesterdayInChicago(),
                side(owner, singles ? me() : named("Reds", me()), null),
                side(owner, singles ? guest("Ann") : named("Blues", guest("Ann")), null),
                "");
        return List.of(
                new Entry(
                        "createGame(input: { sport: { %%s }, requestId: \"%s\", localStart: \"2026-04-01T18:00\", timeZone: \"UTC\" })"
                                .formatted(UUID.randomUUID()),
                        settings),
                new Entry("logGame(input: " + logged + ")", settings),
                new Entry(
                        "updateGame(input: { id: %s, metadata: { %%s } })".formatted(gameId),
                        values(inputOf("GameMetadataInput", sport), 1)),
                new Entry(
                        "createLeague(input: { requestId: \"%s\", organizationId: %s, name: \"Settings League\", gameDefaults: { %%s }, visibility: PUBLIC, timezone: \"UTC\", firstSeasonName: \"Season 1\" })"
                                .formatted(UUID.randomUUID(), organizationId),
                        settings),
                new Entry(
                        "createGameSeries(input: { groupId: %s, recurrence: {}, dtstart: \"%s\", durationMinutes: 90, gameDefaults: { %%s } })"
                                .formatted(
                                        groupId,
                                        LocalDateTime.now(ZoneOffset.UTC)
                                                .plusDays(2)
                                                .truncatedTo(ChronoUnit.SECONDS)),
                        settings),
                new Entry(
                        "updateGameSeries(input: { seriesId: %s, gameDefaults: { %%s } })".formatted(seriesId),
                        settings));
    }

    private void assertRefused(SportType sport, Entry entry, String rule, int number) {
        Map<String, Object> settings = new LinkedHashMap<>(entry.settings());
        settings.put(rule, number);
        String call = entry.call(sport, settings);
        Map<String, Object> body = body(owner, "mutation { " + call + " { __typename } }");
        assertThat(body.get("data"))
                .as("%s: %d is accepted. Give it the type PositiveInt in the schema: %s", rule, number, call)
                .isNull();
        assertThat((List<?>) body.get("errors"))
                .singleElement()
                .satisfies(error ->
                        assertThat(map(map(error).get("extensions"))).containsEntry("classification", "BAD_REQUEST"));
    }

    private Map<String, Object> stored(String gameId, SportType sport, String seriesId) {
        Map<String, Object> stored = new HashMap<>(jdbcTemplate.queryForMap(
                "select (select count(*) from game) games, (select count(*) from league) leagues,"
                        + " (select count(*) from game_series) series, game_defaults::text from game_series where id = ?",
                Long.valueOf(seriesId)));
        stored.put("settings", settingsOf(gameId, sport));
        return stored;
    }

    private String createGame(SportType sport, Map<String, Object> settings) {
        Map<String, Object> created = mutation(
                owner,
                "createGame(input: { sport: { %s: %s }, requestId: \"%s\", localStart: \"2026-04-01T18:00\", timeZone: \"UTC\" })"
                        .formatted(fieldOf(sport), literal(settings), UUID.randomUUID()),
                "... on CreateGameResponse { game { id } }");
        return (String) map(created.get("game")).get("id");
    }

    private void update(String gameId, SportType sport, String settings) {
        long before = revisionOf(gameId);
        assertThat(mutationTypename(
                        owner,
                        "updateGame(input: { id: %s, metadata: { %s: %s } })"
                                .formatted(gameId, fieldOf(sport), settings)))
                .isEqualTo("UpdateGameResponse");
        assertThat(revisionOf(gameId))
                .as("Count %s as a change in updateGameMetadata, or nobody who has the game open sees it", settings)
                .isGreaterThan(before);
    }

    private long revisionOf(String gameId) {
        Map<String, Object> game = field(body(owner, "query { game(id: %s) { revision } }".formatted(gameId)), "game");
        return ((Number) game.get("revision")).longValue();
    }

    private Object settingsOf(String gameId, SportType sport) {
        return read(sport, "game", "id: " + gameId, "metadata");
    }

    private Object read(SportType sport, String query, String argument, String settings) {
        Map<String, Object> body = body(
                owner,
                "query { %s(%s) { sportType %s { __typename ... on %s { %s } } } }"
                        .formatted(
                                query,
                                argument,
                                settings,
                                answerType(sport),
                                String.join(" ", firstValues(sport).keySet())));
        assertThat(body.get("errors"))
                .as(
                        "%s cannot be read. Look at its converter in WebConfiguration, the union GameMetadata, and"
                                + " the settings of the type",
                        answerType(sport))
                .isNull();
        Map<String, Object> answer = field(body, query);
        assertThat(answer).containsEntry("sportType", sport.name());
        return answer.get(settings);
    }

    private Map<String, Object> answer(SportType sport, Map<String, Object> settings) {
        Map<String, Object> answer = new HashMap<>(settings);
        answer.put("__typename", answerType(sport));
        return answer;
    }

    private String answerType(SportType sport) {
        return inputOf("GameSportInput", sport).getName().replaceAll("^Create|Input$", "");
    }

    private Map<String, Object> firstValues(SportType sport) {
        return values(inputOf("GameSportInput", sport), 0);
    }

    private GraphQLInputObjectType inputOf(String sports, SportType sport) {
        GraphQLInputObjectType input = graphQlSource.schema().getTypeAs(sports);
        return (GraphQLInputObjectType) input.getField(fieldOf(sport)).getType();
    }

    private static String fieldOf(SportType sport) {
        return sport.name().toLowerCase(Locale.ROOT);
    }

    private static String literal(Map<String, Object> settings) {
        return settings.entrySet().stream()
                .map(setting -> setting.getKey() + ": " + setting.getValue())
                .collect(Collectors.joining(", ", "{ ", " }"));
    }

    private static Map<String, Object> values(GraphQLInputObjectType input, int round) {
        Map<String, Object> values = new LinkedHashMap<>();
        List<GraphQLInputObjectField> settings = input.getFieldDefinitions();
        for (int i = 0; i < settings.size(); i++) {
            values.put(settings.get(i).getName(), value(settings.get(i), 1 + i + round * 10, round));
        }
        return values;
    }

    private static Object value(GraphQLInputObjectField setting, int number, int round) {
        GraphQLNamedType type = GraphQLTypeUtil.unwrapAllAs(setting.getType());
        if (type instanceof GraphQLEnumType choice) {
            return choice.getValues().get(round).getName();
        }
        return switch (type.getName()) {
            case "Int", "PositiveInt" -> number;
            case "Boolean" -> round == 0;
            default -> throw new AssertionError("Give a setting of type %s a value here".formatted(type.getName()));
        };
    }
}
