package com.wilton.playground.integration;

import static com.wilton.playground.integration.ArchiveRaceSupport.WAITER_SECONDS;
import static com.wilton.playground.integration.ArchiveRaceSupport.principal;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.core.service.dto.event.GameSubscriptionEvent;
import com.wilton.playground.core.service.dto.event.TeamRosterUpdatedEvent;
import com.wilton.playground.integration.ArchiveRaceSupport.Caller;
import com.wilton.playground.user.config.HiddenUserProperties;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.logging.LogLevel;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.transaction.PlatformTransactionManager;
import reactor.core.Disposable;

@ExtendWith(OutputCaptureExtension.class)
class RemoveHiddenUserFromTeamInstanceIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String REMOVE = "removeHiddenUserFromTeamInstance";
    private static final String REMOVED = "RemoveHiddenUserFromTeamInstanceResponse";
    private static final String NOT_FOUND = "HiddenUserNotFoundError";
    private static final String NOT_FOUND_MESSAGE = "No one on this team matches that hidden player.";
    private static final Map<String, Object> NOT_FOUND_BODY =
            Map.of("data", Map.of(REMOVE, Map.of("__typename", NOT_FOUND, "message", NOT_FOUND_MESSAGE)));
    private static final String ROSTER = "roster { __typename ... on User { id } ... on HiddenUser { id } }";
    private static final String REMOVE_DOCUMENT = """
            mutation {
              removeHiddenUserFromTeamInstance(input: { teamInstanceId: %s, hiddenUserId: "%s" }) {
                __typename
                ... on Error { message }
                ... on RemoveHiddenUserFromTeamInstanceResponse { teamInstance { id %s } }
                ... on TeamInstanceNotFoundError { teamInstanceId }
                ... on GameReadOnlyError { gameId }
              }
            }
            """;
    private static final String GAME_ROSTERS =
            "query { game(id: %s) { participants(first: 50) { edges { node { ... on TeamInstance { id name " + ROSTER
                    + " } } } } } }";
    private static final String APP_LOGGER = "com.wilton.playground";
    private static final ZoneId GROUP_ZONE = ZoneId.of("America/New_York");

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private GameParticipantService gameParticipantService;

    @Autowired
    private HiddenUserProperties hiddenUserProperties;

    @Autowired
    private LoggingSystem loggingSystem;

    @Autowired
    private GameEventPublisher gameEventPublisher;

    private Account owner;
    private Account member;

    @BeforeEach
    void provisionAccounts() {
        owner = account("rhu-owner");
        member = account("rhu-member");
    }

    @Test
    void owner_memberBlockedOwner_removed() {
        String gameId = createPublicBasketballGameAndGetId(owner.tester());
        String homeId = addTeam(gameId, "Home", member);
        block(member, owner);

        assertRemoved(owner, homeId, hiddenHandle(owner, gameId, "Home"), member);

        Account blockedByOwner = account("rhu-blocked-by-owner");
        String otherGameId = createPublicBasketballGameAndGetId(owner.tester());
        String otherHomeId = addTeam(otherGameId, "Home", blockedByOwner);
        block(owner, blockedByOwner);

        assertRemoved(owner, otherHomeId, hiddenHandle(owner, otherGameId, "Home"), blockedByOwner);
    }

    @Test
    void editorInABlockWithTheMember_removed() {
        String gameId = createPublicBasketballGameAndGetId(owner.tester());
        String homeId = addTeam(gameId, "Home", member);
        Account editor = account("rhu-editor");
        assertThat(mutationTypename(
                        owner, "addGameEditor(input: { gameId: %s, userId: %s })".formatted(gameId, editor.id())))
                .isEqualTo("AddGameEditorResponse");
        block(editor, member);

        assertRemoved(editor, homeId, hiddenHandle(editor, gameId, "Home"), member);
    }

    @Test
    void leagueAdmin_rosteredBlocker_removed() {
        LeagueTestFixtures leagues = new LeagueTestFixtures(owner.tester());
        LeagueGame game = leagueGame(leagues, member, Instant.now().plus(3, ChronoUnit.DAYS));
        Account admin = account("rhu-league-admin");
        leagues.addMember(game.leagueId(), admin.tester(), admin.id());
        leagues.promoteToAdmin(game.leagueId(), admin.id());
        block(member, admin);

        assertRemoved(admin, game.homeId(), hiddenHandle(admin, game.gameId(), "Home"), member);
    }

    @Test
    void groupAdmin_groupGame_removed() {
        Account admin = account("rhu-group-admin");
        GroupTestFixtures groups = new GroupTestFixtures(owner.tester());
        String groupId = groups.createGroup("Hidden Pickup");
        String seriesId = groups.createGameSeries(groupId);
        groups.addGroupMember(groupId, admin.id());
        groups.promoteToGroupAdmin(groupId, admin.id());
        groups.addGroupMember(groupId, member.id());
        String gameId = gameFromSeries(seriesId);
        String homeId = addTeam(gameId, "Home", member);
        block(member, admin);

        assertRemoved(admin, homeId, hiddenHandle(admin, gameId, "Home"), member);
    }

    @Test
    void plainMemberWithTheirOwnHandleForABlockedTeammate_sameErrorAsRemovingThemById_teammateStays() {
        Account plain = account("rhu-plain");
        String gameId = createPublicBasketballGameAndGetId(owner.tester());
        String homeId = addTeam(gameId, "Home", plain);
        addUser(homeId, member);
        block(member, plain);
        String handle = hiddenHandle(plain, gameId, "Home");

        Refusal byHandle = refusal(removeByHandle(plain, homeId, handle), REMOVE);
        Refusal byId = refusal(removeById(plain, homeId, member), "removeUserFromTeamInstance");

        assertThat(byHandle).isEqualTo(byId);
        assertThat(rosterOf(homeId).contains(member.id())).as("teammate stays").isTrue();
    }

    @Test
    void strangerWithTheirOwnHandle_sameErrorAsRemovingById() {
        Account stranger = account("rhu-stranger");
        String gameId = createPublicBasketballGameAndGetId(owner.tester());
        String homeId = addTeam(gameId, "Home", member);
        block(member, stranger);
        String handle = hiddenHandle(stranger, gameId, "Home");

        Refusal byHandle = refusal(removeByHandle(stranger, homeId, handle), REMOVE);
        Refusal byId = refusal(removeById(stranger, homeId, member), "removeUserFromTeamInstance");

        assertThat(byHandle).isEqualTo(byId);
        assertThat(rosterOf(homeId).contains(member.id())).as("member stays").isTrue();
    }

    @Test
    void leftForeignOtherViewerAndMalformedHandles_identicalBodies_nothingChanges() {
        Account leaver = account("rhu-leaver");
        Account stranger = account("rhu-stranger");
        String gameId = createPublicBasketballGameAndGetId(owner.tester());
        String homeId = addTeam(gameId, "Home", member);
        addUser(homeId, leaver);
        String otherGameId = createPublicBasketballGameAndGetId(owner.tester());
        addTeam(otherGameId, "Home", member);
        block(leaver, owner);
        String leftHandle = hiddenHandle(owner, gameId, "Home");
        assertThat(typename(removeById(leaver, homeId, leaver), "removeUserFromTeamInstance"))
                .isEqualTo("RemoveUserFromTeamInstanceResponse");
        block(member, owner);
        block(member, stranger);
        String memberHandle = hiddenHandle(owner, gameId, "Home");
        List<String> handles = List.of(
                leftHandle,
                hiddenHandle(owner, otherGameId, "Home"),
                hiddenHandle(stranger, gameId, "Home"),
                "",
                "not base64!",
                memberHandle.substring(0, 21),
                member.id().toString());

        for (String handle : handles) {
            assertThat(NOT_FOUND_BODY.equals(removeByHandle(owner, homeId, handle)))
                    .as("every unmatched handle gets the identical not-found body")
                    .isTrue();
        }
        assertThat(rosterOf(homeId).equals(List.of(member.id())))
                .as("the roster is unchanged")
                .isTrue();
    }

    @Test
    void awayMembersHandleWithTheHomeTeamsId_notFound_nothingChanges_awayTeamsIdRemoves() {
        Account homePlayer = account("rhu-home-player");
        String gameId = createPublicBasketballGameAndGetId(owner.tester());
        String homeId = addTeam(gameId, "Home", homePlayer);
        String awayId = addTeam(gameId, "Away", member);
        block(member, owner);
        String handle = hiddenHandle(owner, gameId, "Away");
        List<GameSubscriptionEvent> events = new CopyOnWriteArrayList<>();
        Disposable subscription =
                gameEventPublisher.subscribe(Long.parseLong(gameId)).subscribe(events::add);

        try {
            assertThat(NOT_FOUND_BODY.equals(removeByHandle(owner, homeId, handle)))
                    .as("another team's handle gets the fixed not-found body")
                    .isTrue();
            assertThat(rosterOf(homeId).equals(List.of(homePlayer.id())))
                    .as("the Home roster is unchanged")
                    .isTrue();
            assertThat(rosterOf(awayId).equals(List.of(member.id())))
                    .as("the Away roster is unchanged")
                    .isTrue();

            assertRemoved(owner, awayId, handle, member);

            Awaitility.await()
                    .atMost(Duration.ofSeconds(5))
                    .until(() -> events.stream().anyMatch(event -> rosterUpdateOf(event, awayId)));
            assertThat(events.stream().noneMatch(event -> rosterUpdateOf(event, homeId)))
                    .as("the refused call published no roster change")
                    .isTrue();
        } finally {
            subscription.dispose();
        }
    }

    @Test
    void unblockedBetweenReadAndRemoval_handleStillRemoves() {
        String gameId = createPublicBasketballGameAndGetId(owner.tester());
        String homeId = addTeam(gameId, "Home", member);
        block(member, owner);
        String handle = hiddenHandle(owner, gameId, "Home");
        assertThat(mutationTypename(member, "unblockUser(input: { userId: %s })".formatted(owner.id())))
                .isEqualTo("UnblockUserResponse");

        assertRemoved(owner, homeId, handle, member);
    }

    @Test
    void memberLeftWhileTheRemovalWaited_hiddenUserNotFound() throws Exception {
        LeagueGame game = leagueGame(
                new LeagueTestFixtures(owner.tester()), member, Instant.now().plus(3, ChronoUnit.DAYS));
        block(member, owner);
        String handle = hiddenHandle(owner, game.gameId(), "Home");
        Long homeId = Long.parseLong(game.homeId());
        PlaygroundPrincipal leaving = principal(new Caller(member.tester(), member.id(), "rhu-leaving"));

        Map<String, Object> raced;
        try (ExecutorService pool = Executors.newSingleThreadExecutor();
                GameRowLockGate gate = GameRowLockGate.holding(
                        transactionManager,
                        jdbcTemplate,
                        "member leaves",
                        () -> gameParticipantService.removeUserFromTeamInstance(homeId, member.id(), leaving))) {
            gate.hold();
            Future<Map<String, Object>> removal = pool.submit(() -> removeByHandle(owner, game.homeId(), handle));
            gate.awaitWaiters(1);
            gate.release();
            raced = removal.get(WAITER_SECONDS, TimeUnit.SECONDS);
        }

        assertThat(typename(raced, REMOVE)).isEqualTo(NOT_FOUND);
        assertThat(raced.equals(removeByHandle(owner, game.homeId(), handle)))
                .as("the same body as a handle of someone who already left")
                .isTrue();
        assertThat(rosterOf(game.homeId()).contains(member.id()))
                .as("member gone")
                .isFalse();
    }

    @Test
    void missingTeam_teamInstanceNotFound_archivedParent_gameReadOnly() {
        Map<String, Object> missing = field(removeByHandle(owner, "999999999", "aaaaaaaaaaaaaaaaaaaaaa"), REMOVE);
        assertThat(missing)
                .containsEntry("__typename", "TeamInstanceNotFoundError")
                .containsEntry("teamInstanceId", "999999999");

        LeagueGame game = leagueGame(
                new LeagueTestFixtures(owner.tester()), member, Instant.now().minus(1, ChronoUnit.DAYS));
        block(member, owner);
        String handle = hiddenHandle(owner, game.gameId(), "Home");
        assertThat(mutationTypename(owner, "archiveLeague(leagueId: \"%s\")".formatted(game.leagueId())))
                .isEqualTo("ArchiveLeagueResponse");

        Map<String, Object> archived = field(removeByHandle(owner, game.homeId(), handle), REMOVE);

        assertThat(archived).containsEntry("__typename", "GameReadOnlyError").containsEntry("gameId", game.gameId());
        assertThat(rosterOf(game.homeId()).contains(member.id()))
                .as("member stays")
                .isTrue();
    }

    @Test
    void loggedGame_removed_recordedAsALeave() {
        String gameId =
                loggedPublic(owner, BASKETBALL, named("Hoopers", me(), player(member)), named("Rivals", guest("Ann")));
        String hoopersId = new LeagueTestFixtures(owner.tester()).teamInstanceId(gameId, "Hoopers");
        assertThat(tagsOf(gameId, member)).isOne();
        block(member, owner);

        assertRemoved(owner, hoopersId, hiddenHandle(owner, gameId, "Hoopers"), member);

        assertThat(tagsOf(gameId, member))
                .as("the leave clears the member's tag")
                .isZero();
        assertThat(jdbcTemplate.queryForObject(
                        "SELECT count(*) FROM game_self_removal WHERE game_id = ?", Long.class, Long.parseLong(gameId)))
                .as("an organizer's removal is not a self-removal")
                .isZero();
    }

    @Test
    void errors_carryNoAccountIdHandleOrName() {
        Account stranger = account("rhu-stranger");
        String gameId = createPublicBasketballGameAndGetId(owner.tester());
        String homeId = addTeam(gameId, "Home", member);
        block(member, owner);
        block(member, stranger);
        String handle = hiddenHandle(owner, gameId, "Home");
        String strangersHandle = hiddenHandle(stranger, gameId, "Home");
        List<Map<String, Object>> bodies = new ArrayList<>();
        bodies.add(removeByHandle(owner, homeId, handle.substring(0, 21)));
        bodies.add(removeByHandle(stranger, homeId, strangersHandle));
        assertThat(typename(removeById(member, homeId, member), "removeUserFromTeamInstance"))
                .isEqualTo("RemoveUserFromTeamInstanceResponse");
        bodies.add(removeByHandle(owner, homeId, handle));

        List<String> secrets = new ArrayList<>(namesOf(member));
        secrets.add(handle);
        secrets.add(strangersHandle);
        Pattern accountId = Pattern.compile("(?<![0-9])" + member.id() + "(?![0-9])");
        for (Map<String, Object> body : bodies) {
            String text = withoutLocations(body).toString();
            assertThat(secrets.stream().noneMatch(text::contains))
                    .as("the error carries no handle or name")
                    .isTrue();
            assertThat(accountId.matcher(text).find())
                    .as("the error carries no account id")
                    .isFalse();
        }
    }

    @Test
    void outputNamesNoHandleNameOrKey(CapturedOutput output) {
        String gameId = createPublicBasketballGameAndGetId(owner.tester());
        String homeId = addTeam(gameId, "Home", member);
        block(member, owner);
        String handle = hiddenHandle(owner, gameId, "Home");
        loggingSystem.setLogLevel(APP_LOGGER, LogLevel.DEBUG);
        int logStart = output.getAll().length();
        try {
            assertThat(typename(removeByHandle(owner, homeId, handle), REMOVE)).isEqualTo(REMOVED);
            assertThat(typename(removeByHandle(owner, homeId, handle), REMOVE)).isEqualTo(NOT_FOUND);
            assertThat(typename(removeByHandle(owner, homeId, "not base64!"), REMOVE))
                    .isEqualTo(NOT_FOUND);
        } finally {
            loggingSystem.setLogLevel(APP_LOGGER, null);
        }

        String logged = output.getAll().substring(logStart);
        List<String> secrets = new ArrayList<>(namesOf(member));
        secrets.add(handle);
        secrets.add(hiddenUserProperties.handleHmacKey());
        assertThat(secrets.stream().noneMatch(logged::contains))
                .as("no log line carries the handle, the member's name or the key")
                .isTrue();
    }

    private record LeagueGame(String leagueId, String gameId, String homeId) {}

    private record Refusal(Object message, Object classification) {}

    private LeagueGame leagueGame(LeagueTestFixtures leagues, Account rostered, Instant startDate) {
        String leagueId = leagues.createLeague(leagues.createOrganization("Hidden Org"), "Hidden League", "PUBLIC");
        String seasonId = leagues.createSeason(leagueId);
        String homeTeamId = leagues.createTeam(seasonId, "Home");
        String awayTeamId = leagues.createTeam(seasonId, "Away");
        leagues.addMember(leagueId, rostered.tester(), rostered.id());
        leagues.addPlayerToTeam(homeTeamId, leagues.leaguePlayerId(leagueId, rostered.id()));
        String gameId = leagues.scheduleGame(
                leagueId, seasonId, homeTeamId, awayTeamId, "PUBLIC", startDate.truncatedTo(ChronoUnit.SECONDS));
        return new LeagueGame(leagueId, gameId, leagues.teamInstanceId(gameId, "Home"));
    }

    private String gameFromSeries(String seriesId) {
        LocalDate occurrenceDate = jdbcTemplate
                .queryForObject(
                        "select dtstart from game_series where id = ?", Timestamp.class, Long.parseLong(seriesId))
                .toInstant()
                .atZone(GROUP_ZONE)
                .toLocalDate();
        Map<String, Object> created = mutation(
                owner,
                "createGameFromSeriesOccurrence(input: { seriesId: %s, occurrenceDate: \"%s\" })"
                        .formatted(seriesId, occurrenceDate),
                "... on CreateGameFromSeriesOccurrenceResponse { game { id } }");
        assertThat(created.get("__typename")).isEqualTo("CreateGameFromSeriesOccurrenceResponse");
        return (String) map(created.get("game")).get("id");
    }

    private void assertRemoved(Account caller, String teamId, String handle, Account removed) {
        Map<String, Object> payload = field(removeByHandle(caller, teamId, handle), REMOVE);
        assertThat(payload.get("__typename")).isEqualTo(REMOVED);
        List<Map<String, Object>> roster = rosterEntries(map(payload.get("teamInstance")));
        assertThat(roster.stream().noneMatch(entry -> "HiddenUser".equals(entry.get("__typename"))))
                .as("the response roster has no hidden entry")
                .isTrue();
        assertThat(rosterOf(teamId).contains(removed.id()))
                .as("removed from the team")
                .isFalse();
    }

    private String addTeam(String gameId, String name, Account player) {
        Map<String, Object> payload = mutation(
                owner,
                "addGameParticipant(input: { teamInstance: { gameId: %s, name: \"%s\", userIds: [%s] } })"
                        .formatted(gameId, name, player.id()),
                "... on AddGameParticipantResponse { participant { id } }");
        assertThat(payload.get("__typename")).isEqualTo("AddGameParticipantResponse");
        return (String) map(payload.get("participant")).get("id");
    }

    private void addUser(String teamId, Account player) {
        assertThat(mutationTypename(
                        owner,
                        "addUserToTeamInstance(input: { teamInstanceId: %s, userId: %s })"
                                .formatted(teamId, player.id())))
                .isEqualTo("AddUserToTeamInstanceResponse");
    }

    private List<Long> rosterOf(String teamId) {
        return jdbcTemplate.queryForList(
                "SELECT user_id FROM team_instance_members WHERE team_instance_id = ?",
                Long.class,
                Long.parseLong(teamId));
    }

    private static boolean rosterUpdateOf(GameSubscriptionEvent event, String teamId) {
        return event instanceof TeamRosterUpdatedEvent updated
                && updated.teamInstanceId().equals(Long.parseLong(teamId));
    }

    private long tagsOf(String gameId, Account player) {
        return jdbcTemplate.queryForObject(
                "SELECT count(*) FROM game_tag WHERE game_id = ? AND user_id = ?",
                Long.class,
                Long.parseLong(gameId),
                player.id());
    }

    private List<String> namesOf(Account account) {
        Map<String, Object> row = jdbcTemplate.queryForMap(
                "SELECT username, display_name FROM playground_user WHERE id = ?", account.id());
        return row.values().stream()
                .filter(Objects::nonNull)
                .map(String::valueOf)
                .toList();
    }

    private static String hiddenHandle(Account reader, String gameId, String teamName) {
        Map<String, Object> game = field(body(reader, GAME_ROSTERS.formatted(gameId)), "game");
        List<Map<String, Object>> hidden = rosterOfTeamNamed(game, teamName).stream()
                .filter(entry -> "HiddenUser".equals(entry.get("__typename")))
                .toList();
        assertThat(hidden.size()).as("one hidden entry").isEqualTo(1);
        return (String) hidden.getFirst().get("id");
    }

    private static Map<String, Object> removeByHandle(Account caller, String teamId, String handle) {
        return body(caller, REMOVE_DOCUMENT.formatted(teamId, handle, ROSTER));
    }

    private static Map<String, Object> removeById(Account caller, String teamId, Account removed) {
        return body(
                caller,
                "mutation { removeUserFromTeamInstance(input: { teamInstanceId: %s, userId: %s }) { __typename } }"
                        .formatted(teamId, removed.id()));
    }

    private static Map<String, Object> body(Account caller, String document) {
        return caller.tester().document(document).execute().returnResponse().toMap();
    }

    private static Map<String, Object> field(Map<String, Object> body, String name) {
        assertThat(body.get("errors") == null).as("no errors").isTrue();
        return map(map(body.get("data")).get(name));
    }

    private static String typename(Map<String, Object> body, String name) {
        return (String) field(body, name).get("__typename");
    }

    @SuppressWarnings("unchecked")
    private static Refusal refusal(Map<String, Object> body, String name) {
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
    private static Map<String, Object> withoutLocations(Map<String, Object> body) {
        Map<String, Object> copy = new HashMap<>(body);
        List<Map<String, Object>> errors = (List<Map<String, Object>>) body.get("errors");
        if (errors != null) {
            copy.put(
                    "errors",
                    errors.stream()
                            .map(error -> {
                                Map<String, Object> trimmed = new HashMap<>(error);
                                trimmed.remove("locations");
                                return trimmed;
                            })
                            .toList());
        }
        return copy;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> rosterEntries(Map<String, Object> teamInstance) {
        return (List<Map<String, Object>>) teamInstance.get("roster");
    }
}
