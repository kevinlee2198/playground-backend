package com.wilton.playground.integration;

import static com.wilton.playground.common.shared.GameStatus.CANCELLED;
import static com.wilton.playground.common.shared.GameStatus.COMPLETE;
import static com.wilton.playground.common.shared.GameStatus.FINALIZED;
import static com.wilton.playground.common.shared.GameStatus.FORFEITED;
import static com.wilton.playground.common.shared.GameStatus.IN_PROGRESS;
import static com.wilton.playground.common.shared.GameStatus.SCHEDULED;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Answer.ALLOWED;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Answer.REFUSED;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Person.EDITOR;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Person.GROUP_ADMIN;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Person.LEAGUE_ADMIN;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Person.OWNER;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Person.PLAYER;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Place.ARCHIVED_GROUP;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Place.ARCHIVED_LEAGUE;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Place.GROUP;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Place.LEAGUE;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Place.LOGGED;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Place.PICKUP;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.shared.Action;
import com.wilton.playground.common.shared.GameStatus;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.util.StringUtils;

class GameActionsMatchTheChecksIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String UPDATE = "updateGame(input: { id: %1$s, description: \"Later\" })";
    private static final String DELETE = "deleteGame(input: { id: %1$s })";
    private static final String START = "startGame(input: { id: %1$s })";
    private static final String END = "endGame(input: { id: %1$s })";
    private static final String FINALIZE = "finalizeGameResults(input: { id: %1$s })";
    private static final String UNFINALIZE = "unfinalizeGameResults(input: { id: %1$s })";
    private static final String ADD_EDITOR = "addGameEditor(input: { gameId: %1$s, userId: %2$d })";
    private static final String REMOVE_EDITOR = "removeGameEditor(input: { gameId: %1$s, userId: %3$d })";
    private static final String TRANSFER = "transferGameOwnership(input: { gameId: %1$s, userId: %2$d })";
    private static final String INVITE = "sendGameInvitations(input: { gameId: %1$s, userIds: [%2$d] })";

    enum Person {
        OWNER,
        EDITOR,
        PLAYER,
        LEAGUE_ADMIN,
        GROUP_ADMIN
    }

    enum Place {
        PICKUP,
        LOGGED,
        LEAGUE,
        ARCHIVED_LEAGUE,
        GROUP,
        ARCHIVED_GROUP
    }

    enum Answer {
        ALLOWED,
        REFUSED
    }

    private record Row(
            String mutation, Set<Action> anyOf, Person person, Place place, GameStatus status, Answer expected) {

        String field() {
            return mutation.substring(0, mutation.indexOf('('));
        }

        @Override
        public String toString() {
            return "%s by %s, %s %s: %s".formatted(field(), person, place, status, expected);
        }
    }

    private record Scene(String gameId, Map<Person, Account> people, Account otherEditor, Account newcomer) {}

    @ParameterizedTest(name = "{0}")
    @MethodSource({"changingTheGame", "playingTheGame", "theResults", "theEditors", "invitations"})
    void theButtonAndTheMutation_giveTheExpectedAnswer(Row row) {
        Scene scene = scene(row.place(), row.status());
        Account person = scene.people().get(row.person());
        awaitEventPublicationsDrained();
        List<Map<String, Object>> before = stored(scene.gameId());

        Map<String, Object> buttons = buttons(person, scene.gameId(), row.anyOf());
        String answer = mutationTypename(
                person,
                row.mutation()
                        .formatted(
                                scene.gameId(),
                                scene.newcomer().id(),
                                scene.otherEditor().id()));

        SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(buttons.containsValue(true) ? ALLOWED : REFUSED)
                    .as("the button")
                    .isEqualTo(row.expected());
            softly.assertThat(answer)
                    .as("the mutation")
                    .isEqualTo(
                            row.expected() == ALLOWED
                                    ? StringUtils.capitalize(row.field()) + "Response"
                                    : "RefusedError");
            softly.assertThat(stored(scene.gameId()).equals(before))
                    .as("what is stored is unchanged")
                    .isEqualTo(row.expected() == REFUSED);
        });
    }

    private static Stream<Row> changingTheGame() {
        return Stream.of(
                row(UPDATE, Action.UPDATE, OWNER, PICKUP, SCHEDULED, ALLOWED),
                row(UPDATE, Action.UPDATE, EDITOR, PICKUP, SCHEDULED, ALLOWED),
                row(UPDATE, Action.UPDATE, LEAGUE_ADMIN, LEAGUE, SCHEDULED, ALLOWED),
                row(UPDATE, Action.UPDATE, GROUP_ADMIN, GROUP, SCHEDULED, ALLOWED),
                row(UPDATE, Action.UPDATE, PLAYER, PICKUP, SCHEDULED, REFUSED),
                row(UPDATE, Action.UPDATE, OWNER, PICKUP, CANCELLED, REFUSED),
                row(UPDATE, Action.UPDATE, OWNER, LEAGUE, FORFEITED, REFUSED),
                row(UPDATE, Action.UPDATE, OWNER, ARCHIVED_LEAGUE, SCHEDULED, REFUSED),
                row(UPDATE, Action.UPDATE, GROUP_ADMIN, ARCHIVED_GROUP, SCHEDULED, REFUSED),
                row(DELETE, Action.DELETE, OWNER, PICKUP, SCHEDULED, ALLOWED),
                row(DELETE, Action.DELETE, OWNER, PICKUP, CANCELLED, ALLOWED),
                row(DELETE, Action.DELETE, OWNER, LEAGUE, FORFEITED, ALLOWED),
                row(DELETE, Action.DELETE, OWNER, ARCHIVED_LEAGUE, CANCELLED, ALLOWED),
                row(DELETE, Action.DELETE, OWNER, ARCHIVED_GROUP, CANCELLED, ALLOWED),
                row(DELETE, Action.DELETE, EDITOR, PICKUP, SCHEDULED, REFUSED),
                row(DELETE, Action.DELETE, LEAGUE_ADMIN, LEAGUE, SCHEDULED, REFUSED),
                row(DELETE, Action.DELETE, GROUP_ADMIN, GROUP, SCHEDULED, REFUSED),
                row(DELETE, Action.DELETE, OWNER, ARCHIVED_LEAGUE, FORFEITED, REFUSED),
                row(DELETE, Action.DELETE, OWNER, ARCHIVED_GROUP, SCHEDULED, REFUSED));
    }

    private static Stream<Row> playingTheGame() {
        return Stream.of(
                row(START, Action.START, OWNER, PICKUP, SCHEDULED, ALLOWED),
                row(START, Action.START, LEAGUE_ADMIN, LEAGUE, SCHEDULED, ALLOWED),
                row(START, Action.START, GROUP_ADMIN, GROUP, SCHEDULED, ALLOWED),
                row(START, Action.START, PLAYER, PICKUP, SCHEDULED, REFUSED),
                row(START, Action.START, OWNER, PICKUP, IN_PROGRESS, REFUSED),
                row(START, Action.START, OWNER, ARCHIVED_LEAGUE, SCHEDULED, REFUSED),
                row(END, Action.END, OWNER, PICKUP, IN_PROGRESS, ALLOWED),
                row(END, Action.END, PLAYER, PICKUP, IN_PROGRESS, REFUSED),
                row(END, Action.END, OWNER, PICKUP, SCHEDULED, REFUSED),
                row(END, Action.END, OWNER, ARCHIVED_LEAGUE, IN_PROGRESS, REFUSED));
    }

    private static Stream<Row> theResults() {
        return Stream.of(
                row(FINALIZE, Action.FINALIZE_RESULTS, EDITOR, PICKUP, COMPLETE, ALLOWED),
                row(FINALIZE, Action.FINALIZE_RESULTS, PLAYER, PICKUP, COMPLETE, REFUSED),
                row(FINALIZE, Action.FINALIZE_RESULTS, EDITOR, PICKUP, IN_PROGRESS, REFUSED),
                row(FINALIZE, Action.FINALIZE_RESULTS, OWNER, LOGGED, COMPLETE, REFUSED),
                row(FINALIZE, Action.FINALIZE_RESULTS, OWNER, ARCHIVED_LEAGUE, COMPLETE, REFUSED),
                row(UNFINALIZE, Action.UNFINALIZE_RESULTS, EDITOR, PICKUP, FINALIZED, ALLOWED),
                row(UNFINALIZE, Action.UNFINALIZE_RESULTS, PLAYER, PICKUP, FINALIZED, REFUSED),
                row(UNFINALIZE, Action.UNFINALIZE_RESULTS, EDITOR, PICKUP, COMPLETE, REFUSED),
                row(UNFINALIZE, Action.UNFINALIZE_RESULTS, OWNER, ARCHIVED_LEAGUE, FINALIZED, REFUSED));
    }

    private static Stream<Row> theEditors() {
        return Stream.of(ADD_EDITOR, REMOVE_EDITOR, TRANSFER)
                .flatMap(mutation -> Stream.of(
                        row(mutation, Action.MANAGE_EDITORS, OWNER, PICKUP, SCHEDULED, ALLOWED),
                        row(mutation, Action.MANAGE_EDITORS, OWNER, ARCHIVED_LEAGUE, SCHEDULED, ALLOWED),
                        row(mutation, Action.MANAGE_EDITORS, OWNER, ARCHIVED_GROUP, SCHEDULED, ALLOWED),
                        row(mutation, Action.MANAGE_EDITORS, EDITOR, PICKUP, SCHEDULED, REFUSED),
                        row(mutation, Action.MANAGE_EDITORS, LEAGUE_ADMIN, LEAGUE, SCHEDULED, REFUSED),
                        row(mutation, Action.MANAGE_EDITORS, GROUP_ADMIN, GROUP, SCHEDULED, REFUSED)));
    }

    private static Stream<Row> invitations() {
        return Stream.of(
                row(INVITE, Action.INVITE, EDITOR, PICKUP, SCHEDULED, ALLOWED),
                row(INVITE, Action.INVITE, EDITOR, PICKUP, IN_PROGRESS, ALLOWED),
                row(INVITE, Action.INVITE, LEAGUE_ADMIN, LEAGUE, SCHEDULED, REFUSED),
                row(INVITE, Action.INVITE, GROUP_ADMIN, GROUP, SCHEDULED, REFUSED),
                row(INVITE, Action.INVITE, EDITOR, PICKUP, COMPLETE, REFUSED),
                row(INVITE, Action.INVITE, EDITOR, PICKUP, CANCELLED, REFUSED),
                row(INVITE, Action.INVITE, OWNER, LEAGUE, FORFEITED, REFUSED),
                row(INVITE, Action.INVITE, OWNER, ARCHIVED_LEAGUE, SCHEDULED, REFUSED));
    }

    private static Row row(
            String mutation, Action action, Person person, Place place, GameStatus status, Answer expected) {
        return new Row(mutation, Set.of(action), person, place, status, expected);
    }

    private static Map<String, Object> buttons(Account person, String gameId, Set<Action> actions) {
        String questions = actions.stream()
                .map(action -> "%1$s: can(action: %1$s)".formatted(action))
                .collect(Collectors.joining(" "));
        return field(body(person, "query { game(id: %s) { %s } }".formatted(gameId, questions)), "game");
    }

    private List<Map<String, Object>> stored(String gameId) {
        return Stream.of(
                        "SELECT * FROM game WHERE id = ?",
                        "SELECT * FROM game_member WHERE game_id = ? ORDER BY id",
                        "SELECT * FROM game_invitation WHERE game_id = ? ORDER BY id")
                .flatMap(query -> jdbcTemplate.queryForList(query, Long.parseLong(gameId)).stream())
                .toList();
    }

    private Scene scene(Place place, GameStatus status) {
        Account owner = account("match-owner");
        Map<Person, Account> people = new EnumMap<>(Person.class);
        people.put(OWNER, owner);
        return switch (place) {
            case PICKUP -> {
                String gameId = createPublicBasketballGameAndGetId(owner.tester());
                people.put(PLAYER, playerOf(gameId, owner));
                yield finished(gameId, status, people);
            }
            case LOGGED -> finished(logTennisSingles(owner, me(), guest("Dave"), false), status, people);
            case LEAGUE, ARCHIVED_LEAGUE -> {
                LeagueTestFixtures leagues = new LeagueTestFixtures(owner.tester());
                String leagueId = leagues.createLeague(leagues.createOrganization("Match Org"), "Match", "PUBLIC");
                Account admin = account("match-league-admin");
                leagues.addMember(leagueId, admin.tester(), admin.id());
                leagues.promoteToAdmin(leagueId, admin.id());
                people.put(LEAGUE_ADMIN, admin);
                String seasonId = leagues.createSeason(leagueId);
                String gameId = leagues.scheduleGame(
                        leagueId,
                        seasonId,
                        leagues.createTeam(seasonId, "Home"),
                        leagues.createTeam(seasonId, "Away"),
                        "PUBLIC",
                        yesterday());
                Scene scene = finished(gameId, status, people);
                if (place == ARCHIVED_LEAGUE) {
                    change(owner, "archiveLeague(leagueId: %s)".formatted(leagueId));
                }
                yield scene;
            }
            case GROUP, ARCHIVED_GROUP -> {
                Account groupOwner = account("match-group-owner");
                GroupTestFixtures groups = new GroupTestFixtures(groupOwner.tester());
                String groupId = groups.createGroup("Match");
                Account admin = account("match-group-admin");
                groups.addGroupMember(groupId, owner.id());
                groups.addGroupMember(groupId, admin.id());
                groups.promoteToGroupAdmin(groupId, admin.id());
                people.put(GROUP_ADMIN, admin);
                String gameId = gameFromSeries(owner, groups.createGameSeries(groupId));
                jdbcTemplate.update(
                        "UPDATE game SET start_date = ? WHERE id = ?",
                        Timestamp.from(yesterday()),
                        Long.parseLong(gameId));
                Scene scene = finished(gameId, status, people);
                if (place == ARCHIVED_GROUP) {
                    change(groupOwner, "archiveGroup(groupId: %s)".formatted(groupId));
                }
                yield scene;
            }
        };
    }

    private Scene finished(String gameId, GameStatus status, Map<Person, Account> people) {
        Account owner = people.get(OWNER);
        Account editor = account("match-editor");
        Account otherEditor = account("match-other-editor");
        for (Account each : List.of(editor, otherEditor)) {
            change(owner, ADD_EDITOR.formatted(gameId, each.id()));
        }
        people.put(EDITOR, editor);
        bringTo(status, owner, gameId);
        return new Scene(gameId, people, otherEditor, account("match-newcomer"));
    }

    private void bringTo(GameStatus status, Account owner, String gameId) {
        if (status.name().equals(statusOf(gameId))) {
            return;
        }
        List<String> steps =
                switch (status) {
                    case SCHEDULED -> List.of();
                    case IN_PROGRESS -> List.of(START);
                    case COMPLETE -> List.of(START, END);
                    case FINALIZED -> List.of(START, END, FINALIZE);
                    case CANCELLED -> List.of("cancelGame(input: { gameId: %1$s })");
                    case FORFEITED ->
                        List.of("forfeitGame(input: { gameId: %1$s, winnerTeamInstanceId: " + teamOf(gameId) + " })");
                };
        steps.forEach(step -> change(owner, step.formatted(gameId)));
        assertThat(statusOf(gameId)).isEqualTo(status.name());
    }

    private Account playerOf(String gameId, Account owner) {
        Account player = account("match-player");
        change(
                owner,
                "addGameParticipant(input: { teamInstance: { requestId: \"%s\", gameId: %s, name: \"Home\" } })"
                        .formatted(UUID.randomUUID(), gameId));
        change(
                owner,
                "addUserToTeamInstance(input: { teamInstanceId: %d, userId: %d })"
                        .formatted(teamOf(gameId), player.id()));
        return player;
    }

    private String statusOf(String gameId) {
        return jdbcTemplate.queryForObject(
                "SELECT game_status FROM game WHERE id = ?", String.class, Long.parseLong(gameId));
    }

    private Long teamOf(String gameId) {
        return jdbcTemplate.queryForObject(
                "SELECT min(id) FROM team_instance WHERE game_id = ?", Long.class, Long.parseLong(gameId));
    }

    private static void change(Account caller, String call) {
        assertThat(mutationTypename(caller, call)).endsWith("Response");
    }

    private static Instant yesterday() {
        return Instant.now().minus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
    }
}
