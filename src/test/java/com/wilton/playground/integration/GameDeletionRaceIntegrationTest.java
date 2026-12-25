package com.wilton.playground.integration;

import static com.wilton.playground.integration.ArchiveRaceSupport.DONE;
import static com.wilton.playground.integration.ArchiveRaceSupport.outcome;
import static com.wilton.playground.integration.ArchiveRaceSupport.principal;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.service.GameInvitationService;
import com.wilton.playground.core.service.GameMediaService;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.integration.ArchiveRaceSupport.Caller;
import com.wilton.playground.league.casual.service.OccurrenceRsvpService;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

class GameDeletionRaceIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private GameService gameService;

    @Autowired
    private GameParticipantService gameParticipantService;

    @Autowired
    private GameMediaService gameMediaService;

    @Autowired
    private GameInvitationService gameInvitationService;

    @Autowired
    private OccurrenceRsvpService occurrenceRsvpService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbc;

    private HttpGraphQlTester adminTester;
    private PlaygroundPrincipal admin;
    private PlaygroundPrincipal player;

    @BeforeEach
    void setUp() {
        adminTester = authenticatedTester("game-delete-admin");
        admin = principal(new Caller(adminTester, getCurrentUserId(adminTester), "game-delete-admin"));
        HttpGraphQlTester playerTester = authenticatedTester("game-delete-player");
        player = principal(new Caller(playerTester, getCurrentUserId(playerTester), "game-delete-player"));
    }

    @ParameterizedTest
    @EnumSource
    void deletingATeamWhileItsGameIsDeleted_doesNotDeadlock(Parent parent) throws Exception {
        TeamGame game = teamGame(parent);

        List<String> outcomes = behindTheGameDelete(
                game, () -> gameParticipantService.deleteTeamInstance(game.teamInstanceId(), admin));

        assertThat(outcomes).containsExactly(DONE, DONE);
        assertThat(gameRows(game.id())).isZero();
    }

    @ParameterizedTest
    @EnumSource
    void removingAMemberWhileTheGameIsDeleted_doesNotDeadlock(Parent parent) throws Exception {
        TeamGame game = teamGame(parent);

        List<String> outcomes = behindTheGameDelete(
                game,
                () -> gameParticipantService.removeUserFromTeamInstance(game.teamInstanceId(), player.id(), admin));

        assertThat(outcomes).containsExactly(DONE, "ResourceNotFoundException");
        assertThat(gameRows(game.id())).isZero();
    }

    @ParameterizedTest
    @EnumSource
    void deletingAMediaItemWhileItsGameIsDeleted_answersNotFound(Parent parent) throws Exception {
        TeamGame game = teamGame(parent);
        Long mediaId = video(game.id());

        List<String> outcomes =
                whileTheGameDeleteWaitsForAMember(game, () -> gameMediaService.deleteGameMedia(mediaId, admin));

        assertThat(outcomes).containsExactly(DONE, "ResourceNotFoundException");
        assertThat(gameRows(game.id())).isZero();
    }

    @ParameterizedTest
    @EnumSource
    void decliningAnInvitationWhileTheGameIsDeleted_answersNotFound(Parent parent) throws Exception {
        TeamGame game = teamGame(parent);
        Long invitationId = invitation(game.id());

        List<String> outcomes = whileTheGameDeleteWaitsForAMember(
                game, () -> gameInvitationService.declineInvitation(invitationId, player));

        assertThat(outcomes).containsExactly(DONE, "ResourceNotFoundException");
        assertThat(gameRows(game.id())).isZero();
    }

    @ParameterizedTest
    @EnumSource
    void deletingAPlayerWhileTheirGameIsDeleted_findsNothingToDelete(PlayerDelete playerDelete) throws Exception {
        SinglesGame game = groupSinglesGame();
        Long invitationId = invitation(game.id());

        try (GameRowLockGate gate = holding("game_invitation", invitationId)) {
            assertThat(gate.runSecondWhileFirstWaits(
                            () -> outcome(() -> gameService.deleteGame(game.id(), admin)),
                            () -> deletedPlayers(playerDelete, game)))
                    .containsExactly(DONE, playerDelete.answerWhenGone);
        }
        assertThat(gameRows(game.id())).isZero();
    }

    @ParameterizedTest
    @EnumSource
    void deletingAGameWhileItsPlayerIsDeleted_doesNotDeadlock(PlayerDelete playerDelete) throws Exception {
        SinglesGame game = groupSinglesGame();

        try (GameRowLockGate gate = holding("individual_participant", game.participantId())) {
            assertThat(gate.runInQueueOrder(
                            () -> deletedPlayers(playerDelete, game),
                            () -> outcome(() -> gameService.deleteGame(game.id(), admin))))
                    .containsExactly("1", DONE);
        }
        assertThat(gameRows(game.id())).isZero();
    }

    @Test
    void withdrawingFromAGameWhileItIsDeleted_answersNotMaterialized() throws Exception {
        TeamGame game = groupGameWithTheAdminOnTheTeam();
        Occurrence occurrence = occurrence(game.id());

        List<String> outcomes = behindTheGameDelete(
                game,
                () -> occurrenceRsvpService.withdrawFromOccurrence(occurrence.seriesId(), occurrence.date(), admin));

        assertThat(outcomes).containsExactly(DONE, "OccurrenceNotMaterializedException");
        assertThat(gameRows(game.id())).isZero();
    }

    @Test
    void leavingAGroupWhileOneOfItsGamesIsDeleted_doesNotDeadlock() throws Exception {
        TeamGame game = groupGameWithTheAdminOnTheTeam();
        Long groupId = groupId(game.id());

        List<String> outcomes =
                behindTheGameDelete(game, () -> occurrenceRsvpService.dropRsvpsForDepartedMember(groupId, admin.id()));

        assertThat(outcomes).containsExactly(DONE, DONE);
        assertThat(gameRows(game.id())).isZero();
    }

    @ParameterizedTest
    @CsvSource({"WITHDRAW,SINGLE", "WITHDRAW,BATCH", "LEAVE_GROUP,SINGLE", "LEAVE_GROUP,BATCH"})
    void deletingAGuestWhileTheirHostGoes_findsThemGone(Departure departure, PlayerDelete playerDelete)
            throws Exception {
        HostedGame game = hostedGame();

        try (GameRowLockGate gate = holding("individual_participant", game.hostId())) {
            assertThat(gate.runInQueueOrder(
                            () -> departed(departure, game), () -> deletedPlayers(playerDelete, game.guest())))
                    .containsExactly(DONE, playerDelete.answerWhenGone);
        }
        assertHostAndGuestAreGone(game);
    }

    @ParameterizedTest
    @CsvSource({"WITHDRAW,SINGLE", "WITHDRAW,BATCH", "LEAVE_GROUP,SINGLE", "LEAVE_GROUP,BATCH"})
    void goingWhileTheirGuestIsDeleted_leavesNoTraceOfTheGuest(Departure departure, PlayerDelete playerDelete)
            throws Exception {
        HostedGame game = hostedGame();

        try (GameRowLockGate gate = holding("individual_participant", game.guestId())) {
            assertThat(gate.runInQueueOrder(
                            () -> deletedPlayers(playerDelete, game.guest()), () -> departed(departure, game)))
                    .containsExactly("1", DONE);
        }
        assertHostAndGuestAreGone(game);
    }

    private String departed(Departure departure, HostedGame game) {
        return outcome(() -> {
            switch (departure) {
                case WITHDRAW -> {
                    Occurrence occurrence = occurrence(game.id());
                    occurrenceRsvpService.withdrawFromOccurrence(occurrence.seriesId(), occurrence.date(), admin);
                }
                case LEAVE_GROUP -> occurrenceRsvpService.dropRsvpsForDepartedMember(groupId(game.id()), admin.id());
            }
        });
    }

    private void assertHostAndGuestAreGone(HostedGame game) {
        assertThat(jdbc.queryForObject(
                        "SELECT count(*) FROM individual_participant WHERE game_id = ?", Integer.class, game.id()))
                .isZero();
        assertThat(jdbc.queryForObject(
                        "SELECT count(*) FROM occurrence_rsvp WHERE resolved_to_game_id = ? AND status = 'NO'"
                                + " AND promoted_guest_participant_id IS NULL",
                        Integer.class,
                        game.id()))
                .isOne();
    }

    private Long groupId(Long gameId) {
        return jdbc.queryForObject("SELECT group_id FROM game WHERE id = ?", Long.class, gameId);
    }

    private TeamGame groupGameWithTheAdminOnTheTeam() {
        TeamGame game = teamGame(Parent.GROUP);
        jdbc.update(
                "INSERT INTO team_instance_members (team_instance_id, user_id) VALUES (?, ?)",
                game.teamInstanceId(),
                admin.id());
        return game;
    }

    private Occurrence occurrence(Long gameId) {
        return jdbc.queryForObject(
                "SELECT source_series_id, source_occurrence_date FROM game WHERE id = ?",
                (rs, row) -> new Occurrence(rs.getLong(1), rs.getObject(2, LocalDate.class)),
                gameId);
    }

    private String deletedPlayers(PlayerDelete playerDelete, SinglesGame game) {
        AtomicLong deleted = new AtomicLong();
        String outcome = outcome(() -> deleted.set(
                switch (playerDelete) {
                    case SINGLE ->
                        gameParticipantService.deleteIndividualParticipant(game.participantId(), admin).stream()
                                .count();
                    case BATCH ->
                        gameParticipantService
                                .deleteIndividualParticipants(Set.of(game.participantId()), admin)
                                .size();
                }));
        return DONE.equals(outcome) ? String.valueOf(deleted.get()) : outcome;
    }

    private List<String> behindTheGameDelete(TeamGame game, Runnable rosterAction) throws Exception {
        try (GameRowLockGate gate = holding("game_invitation", invitation(game.id()))) {
            return gate.runInQueueOrder(
                    () -> outcome(() -> gameService.deleteGame(game.id(), admin)), () -> outcome(rosterAction));
        }
    }

    private List<String> whileTheGameDeleteWaitsForAMember(TeamGame game, Runnable call) throws Exception {
        try (GameRowLockGate gate = GameRowLockGate.holding(
                transactionManager,
                jdbc,
                "team member",
                () -> jdbc.queryForObject(
                        "SELECT user_id FROM team_instance_members WHERE team_instance_id = ? FOR UPDATE",
                        Long.class,
                        game.teamInstanceId()))) {
            return gate.runSecondWhileFirstWaits(
                    () -> outcome(() -> gameService.deleteGame(game.id(), admin)), () -> outcome(call));
        }
    }

    private GameRowLockGate holding(String table, Long id) {
        return GameRowLockGate.holding(
                transactionManager,
                jdbc,
                table,
                () -> jdbc.queryForObject("SELECT id FROM " + table + " WHERE id = ? FOR UPDATE", Long.class, id));
    }

    private Long invitation(Long gameId) {
        return jdbc.queryForObject(
                "INSERT INTO game_invitation (game_id, inviter_id, invitee_id, status)"
                        + " VALUES (?, ?, ?, 'PENDING') RETURNING id",
                Long.class,
                gameId,
                admin.id(),
                player.id());
    }

    private Long video(Long gameId) {
        return jdbc.queryForObject(
                "INSERT INTO game_media (game_id, user_id, created_by, media_type, media_source, url)"
                        + " VALUES (?, ?, ?, 'VIDEO', 'YOUTUBE', 'https://example.test/media') RETURNING id",
                Long.class,
                gameId,
                admin.id(),
                admin.id());
    }

    private int gameRows(Long gameId) {
        return jdbc.queryForObject("SELECT count(*) FROM game WHERE id = ?", Integer.class, gameId);
    }

    private TeamGame teamGame(Parent parent) {
        TeamGame game =
                switch (parent) {
                    case LEAGUE -> leagueGame();
                    case GROUP -> groupGame();
                };
        jdbc.update(
                "INSERT INTO team_instance_members (team_instance_id, user_id) VALUES (?, ?)",
                game.teamInstanceId(),
                player.id());
        return game;
    }

    private TeamGame leagueGame() {
        LeagueTestFixtures leagues = new LeagueTestFixtures(adminTester);
        String leagueId = leagues.createLeague(leagues.createOrganization("Delete Org"), "Delete League", "PUBLIC");
        String seasonId = leagues.createSeason(leagueId);
        String gameId = leagues.scheduleGame(
                leagueId,
                seasonId,
                leagues.createTeam(seasonId, "Home"),
                leagues.createTeam(seasonId, "Away"),
                "PUBLIC");
        return new TeamGame(Long.valueOf(gameId), Long.valueOf(leagues.teamInstanceId(gameId, "Home")));
    }

    private TeamGame groupGame() {
        GroupTestFixtures groups = new GroupTestFixtures(adminTester);
        Long gameId = gameWithTheAdminsYes(groups.createGameSeries(groups.createGroup("Delete Group")));
        Long teamInstanceId = adminTester
                .document("""
                        mutation { addGameParticipant(input: { teamInstance: { requestId: "%s", gameId: %d, name: "Home" } }) {
                          ... on AddGameParticipantResponse { participant { ... on TeamInstance { id } } }
                        } }
                        """.formatted(UUID.randomUUID(), gameId))
                .execute()
                .path("addGameParticipant.participant.id")
                .entity(Long.class)
                .get();
        return new TeamGame(gameId, teamInstanceId);
    }

    private SinglesGame groupSinglesGame() {
        GroupTestFixtures groups = new GroupTestFixtures(adminTester);
        Long gameId = gameWithTheAdminsYes(groups.createSinglesSeries(groups.createGroup("Delete Group")));
        return new SinglesGame(
                gameId,
                jdbc.queryForObject("SELECT id FROM individual_participant WHERE game_id = ?", Long.class, gameId));
    }

    private HostedGame hostedGame() {
        GroupTestFixtures groups = new GroupTestFixtures(adminTester);
        Long gameId = gameWithTheAdminsAnswer(
                groups.createSinglesSeries(groups.createGroup("Delete Group")), "YES, guestName: \"Guest\"");
        return new HostedGame(
                gameId,
                jdbc.queryForObject(
                        "SELECT id FROM individual_participant WHERE game_id = ? AND user_id = ?",
                        Long.class,
                        gameId,
                        admin.id()),
                jdbc.queryForObject(
                        "SELECT promoted_guest_participant_id FROM occurrence_rsvp WHERE resolved_to_game_id = ?",
                        Long.class,
                        gameId));
    }

    private Long gameWithTheAdminsYes(String seriesId) {
        return gameWithTheAdminsAnswer(seriesId, "YES");
    }

    private Long gameWithTheAdminsAnswer(String seriesId, String answer) {
        LocalDate date = jdbc.queryForObject(
                        "SELECT dtstart FROM game_series WHERE id = ?", Timestamp.class, Long.valueOf(seriesId))
                .toInstant()
                .atZone(ZoneId.of("America/New_York"))
                .toLocalDate();
        String occurrence = "input: { seriesId: %s, occurrenceDate: \"%s\"".formatted(seriesId, date);
        adminTester
                .document("mutation { upsertOccurrenceRsvp(%s, answer: %s }) { __typename } }"
                        .formatted(occurrence, answer))
                .execute()
                .path("upsertOccurrenceRsvp.__typename")
                .entity(String.class)
                .isEqualTo("UpsertOccurrenceRsvpResponse");
        return adminTester
                .document("""
                        mutation { createGameFromSeriesOccurrence(%s }) {
                          ... on CreateGameFromSeriesOccurrenceResponse { game { id } }
                        } }
                        """.formatted(occurrence))
                .execute()
                .path("createGameFromSeriesOccurrence.game.id")
                .entity(Long.class)
                .get();
    }

    private enum Parent {
        LEAGUE,
        GROUP
    }

    private enum PlayerDelete {
        SINGLE("0"),
        BATCH("ResourceNotFoundException");

        private final String answerWhenGone;

        PlayerDelete(String answerWhenGone) {
            this.answerWhenGone = answerWhenGone;
        }
    }

    private enum Departure {
        WITHDRAW,
        LEAVE_GROUP
    }

    private record TeamGame(Long id, Long teamInstanceId) {}

    private record SinglesGame(Long id, Long participantId) {}

    private record HostedGame(Long id, Long hostId, Long guestId) {

        SinglesGame guest() {
            return new SinglesGame(id, guestId);
        }
    }

    private record Occurrence(Long seriesId, LocalDate date) {}
}
