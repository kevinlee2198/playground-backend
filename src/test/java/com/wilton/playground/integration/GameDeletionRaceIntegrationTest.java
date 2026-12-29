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
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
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

    @Test
    void deletingAPlayerWhileTheirGameIsDeleted_findsNothingToDelete() throws Exception {
        SinglesGame game = groupSinglesGame();
        Long invitationId = invitation(game.id());

        try (GameRowLockGate gate = holding("game_invitation", invitationId)) {
            assertThat(gate.runSecondWhileFirstWaits(
                            () -> outcome(() -> gameService.deleteGame(game.id(), admin)), () -> deletedPlayers(game)))
                    .containsExactly(DONE, "0");
        }
        assertThat(gameRows(game.id())).isZero();
    }

    @Test
    void deletingAGameWhileItsPlayerIsDeleted_doesNotDeadlock() throws Exception {
        SinglesGame game = groupSinglesGame();

        try (GameRowLockGate gate = holdingSinglesSide(game.participantId())) {
            assertThat(gate.runInQueueOrder(
                            () -> deletedPlayers(game), () -> outcome(() -> gameService.deleteGame(game.id(), admin))))
                    .containsExactly("1", DONE);
        }
        assertThat(gameRows(game.id())).isZero();
    }

    private String deletedPlayers(SinglesGame game) {
        AtomicLong deleted = new AtomicLong();
        String outcome = outcome(() ->
                deleted.set(gameParticipantService.deleteIndividualParticipant(game.participantId(), admin).stream()
                        .count()));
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
                transactionManager, jdbc, "team member", () -> rosters.lockTheOnlyMemberOf(game.teamInstanceId()))) {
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

    private GameRowLockGate holdingSinglesSide(Long sideId) {
        return GameRowLockGate.holding(transactionManager, jdbc, "singles side", () -> rosters.lockSinglesSide(sideId));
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
        rosters.putOnTeam(player.id(), game.teamInstanceId());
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
        Long gameId = gameOnTheFirstDate(groups.createGameSeries(groups.createGroup("Delete Group")));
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
        Long gameId = gameOnTheFirstDate(groups.createSinglesSeries(groups.createGroup("Delete Group")));
        adminTester
                .document("""
                        mutation { addGameParticipant(input: { individual: { gameId: %d, userId: %d } }) { __typename } }
                        """.formatted(gameId, admin.id()))
                .execute()
                .path("addGameParticipant.__typename")
                .entity(String.class)
                .isEqualTo("AddGameParticipantResponse");
        return new SinglesGame(gameId, rosters.sideOrNull(admin.id(), gameId));
    }

    private Long gameOnTheFirstDate(String seriesId) {
        LocalDate date = jdbc.queryForObject(
                "SELECT dtstart::date FROM game_series WHERE id = ?", LocalDate.class, Long.valueOf(seriesId));
        return adminTester
                .document("""
                        mutation { createGameFromSeriesOccurrence(input: { seriesId: %s, occurrenceDate: "%s" }) {
                          ... on CreateGameFromSeriesOccurrenceResponse { game { id } }
                        } }
                        """.formatted(seriesId, date))
                .execute()
                .path("createGameFromSeriesOccurrence.game.id")
                .entity(Long.class)
                .get();
    }

    private enum Parent {
        LEAGUE,
        GROUP
    }

    private record TeamGame(Long id, Long teamInstanceId) {}

    private record SinglesGame(Long id, Long participantId) {}
}
