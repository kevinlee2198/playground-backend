package com.wilton.playground.core.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import jakarta.persistence.EntityManager;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class TeamInstanceRepositoryTest extends AbstractDataJpaTest {

    @Autowired
    private TeamInstanceRepository teamInstanceRepository;

    @Autowired
    private EntityManager entityManager;

    private Long player1Id;
    private Long player2Id;
    private Long player3Id;
    private Long gameId;
    private Long teamId;

    @BeforeEach
    void setUp() {
        insertUser("user-1", "alice", "Alice", "Smith");
        insertUser("user-2", "bob", "Bob", "Jones");
        insertUser("user-3", "charlie", "Charlie", "Brown");

        player1Id = insertPlayer("user-1", "Alice", "Smith");
        player2Id = insertPlayer("user-2", "Bob", "Jones");
        player3Id = insertPlayer("user-3", "Charlie", "Brown");

        gameId = insertGame();
        teamId = insertTeam(gameId, "Team A");

        entityManager.flush();
        entityManager.clear();
    }

    @Nested
    class AddPlayerToTeamInstance {

        @Test
        void addPlayerToEmptyTeam_returnsOne() {
            int result = teamInstanceRepository.addPlayerToTeamInstance(teamId, player1Id, 5);

            assertThat(result).isEqualTo(1);
        }

        @Test
        void addPlayerWhenTeamAtCapacity_returnsZero() {
            teamInstanceRepository.addPlayerToTeamInstance(teamId, player1Id, 1);
            entityManager.flush();
            entityManager.clear();

            int result = teamInstanceRepository.addPlayerToTeamInstance(teamId, player2Id, 1);

            assertThat(result).isEqualTo(0);
        }

        @Test
        void addDuplicatePlayer_onConflictReturnsZero() {
            teamInstanceRepository.addPlayerToTeamInstance(teamId, player1Id, 5);
            entityManager.flush();
            entityManager.clear();

            int result = teamInstanceRepository.addPlayerToTeamInstance(teamId, player1Id, 5);

            assertThat(result).isEqualTo(0);
        }
    }

    @Nested
    class AddPlayersToTeamInstance {

        @Test
        void addPlayersWithinCapacity_addsAll() {
            Set<Long> playerIds = Set.of(player1Id, player2Id, player3Id);

            int result = teamInstanceRepository.addPlayersToTeamInstance(teamId, playerIds, 3);

            assertThat(result).isEqualTo(3);

            Number count = (Number) entityManager
                    .createNativeQuery("SELECT COUNT(*) FROM team_player WHERE team_id = :teamId")
                    .setParameter("teamId", teamId)
                    .getSingleResult();
            assertThat(count.intValue()).isEqualTo(3);
        }

        @Test
        void addPlayersExceedingCapacity_addsNone() {
            Set<Long> playerIds = Set.of(player1Id, player2Id, player3Id);

            int result = teamInstanceRepository.addPlayersToTeamInstance(teamId, playerIds, 2);

            assertThat(result).isEqualTo(0);

            Number count = (Number) entityManager
                    .createNativeQuery("SELECT COUNT(*) FROM team_player WHERE team_id = :teamId")
                    .setParameter("teamId", teamId)
                    .getSingleResult();
            assertThat(count.intValue()).isEqualTo(0);
        }
    }

    @Nested
    class RemovePlayerFromTeamInstance {

        @BeforeEach
        void addPlayers() {
            insertTeamPlayer(teamId, player1Id);
            entityManager.flush();
            entityManager.clear();
        }

        @Test
        void removePlayerThatExists_returnsOne() {
            int result = teamInstanceRepository.removePlayerFromTeamInstance(teamId, player1Id);

            assertThat(result).isEqualTo(1);
        }

        @Test
        void removePlayerNotOnTeam_returnsZero() {
            int result = teamInstanceRepository.removePlayerFromTeamInstance(teamId, player2Id);

            assertThat(result).isEqualTo(0);
        }
    }

    @Nested
    class RemovePlayersFromTeamInstance {

        @BeforeEach
        void addPlayers() {
            insertTeamPlayer(teamId, player1Id);
            insertTeamPlayer(teamId, player2Id);
            entityManager.flush();
            entityManager.clear();
        }

        @Test
        void removePlayersAllExist_returnsCount() {
            Set<Long> playerIds = Set.of(player1Id, player2Id);

            int result = teamInstanceRepository.removePlayersFromTeamInstance(teamId, playerIds);

            assertThat(result).isEqualTo(2);
        }

        @Test
        void removePlayersSomeExist_returnsPartialCount() {
            Set<Long> playerIds = Set.of(player1Id, player3Id);

            int result = teamInstanceRepository.removePlayersFromTeamInstance(teamId, playerIds);

            assertThat(result).isEqualTo(1);
        }
    }

    @Nested
    class FindPlayerIdsInGame {

        @BeforeEach
        void addPlayer1ToTeam() {
            insertTeamPlayer(teamId, player1Id);
            entityManager.flush();
            entityManager.clear();
        }

        @Test
        void playersOnTeam_returnsMatchingIds() {
            Set<Long> queryIds = Set.of(player1Id, player2Id);

            Set<Long> result = teamInstanceRepository.findPlayerIdsInGame(gameId, queryIds);

            assertThat(result).containsExactly(player1Id);
        }

        @Test
        void noPlayersOnTeamMatchQuery_returnsEmpty() {
            Set<Long> queryIds = Set.of(player2Id, player3Id);

            Set<Long> result = teamInstanceRepository.findPlayerIdsInGame(gameId, queryIds);

            assertThat(result).isEmpty();
        }
    }

    @Nested
    class FindUserIdsByGameId {

        @BeforeEach
        void addPlayersToTeam() {
            insertTeamPlayer(teamId, player1Id);
            insertTeamPlayer(teamId, player2Id);
            entityManager.flush();
            entityManager.clear();
        }

        @Test
        void playersOnTeam_returnsUserIds() {
            Set<String> result = teamInstanceRepository.findUserIdsByGameId(gameId);

            assertThat(result).containsExactlyInAnyOrder("user-1", "user-2");
        }

        @Test
        void noPlayersOnTeam_returnsEmpty() {
            entityManager
                    .createNativeQuery("DELETE FROM team_player WHERE team_id = :teamId")
                    .setParameter("teamId", teamId)
                    .executeUpdate();
            entityManager.flush();
            entityManager.clear();

            Set<String> result = teamInstanceRepository.findUserIdsByGameId(gameId);

            assertThat(result).isEmpty();
        }
    }

    private void insertUser(String id, String username, String firstName, String lastName) {
        entityManager
                .createNativeQuery("INSERT INTO playground_user (id, username, first_name, last_name, locale) "
                        + "VALUES (:id, :username, :firstName, :lastName, 'en')")
                .setParameter("id", id)
                .setParameter("username", username)
                .setParameter("firstName", firstName)
                .setParameter("lastName", lastName)
                .executeUpdate();
    }

    private long insertPlayer(String userId, String firstName, String lastName) {
        return ((Number) entityManager
                        .createNativeQuery("INSERT INTO player (first_name, last_name, user_id) "
                                + "VALUES (:firstName, :lastName, :userId) RETURNING id")
                        .setParameter("firstName", firstName)
                        .setParameter("lastName", lastName)
                        .setParameter("userId", userId)
                        .getSingleResult())
                .longValue();
    }

    private long insertGame() {
        return ((Number) entityManager
                        .createNativeQuery("INSERT INTO game (sport_type, game_status, start_date) "
                                + "VALUES ('BASKETBALL', 'SCHEDULED', NOW()) RETURNING id")
                        .getSingleResult())
                .longValue();
    }

    private long insertTeam(long gameId, String name) {
        return ((Number) entityManager
                        .createNativeQuery(
                                "INSERT INTO team_instance (game_id, name) VALUES (:gameId, :name) RETURNING id")
                        .setParameter("gameId", gameId)
                        .setParameter("name", name)
                        .getSingleResult())
                .longValue();
    }

    private void insertTeamPlayer(long teamId, long playerId) {
        entityManager
                .createNativeQuery("INSERT INTO team_player (team_id, player_id) VALUES (:teamId, :playerId)")
                .setParameter("teamId", teamId)
                .setParameter("playerId", playerId)
                .executeUpdate();
    }
}
