package com.wilton.playground.statistic.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.statistic.domain.InternalPointBasedGameTeamScore;
import jakarta.persistence.EntityManager;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class BasketballBoxScoreRepositoryTest extends AbstractDataJpaTest {

    @Autowired
    private BasketballBoxScoreRepository basketballBoxScoreRepository;

    @Autowired
    private EntityManager entityManager;

    private long gameId;
    private long teamAId;
    private long teamBId;
    private long player1Id;
    private long player2Id;
    private long player3Id;

    @BeforeEach
    void setUp() {
        insertUser("user-1", "alice", "Alice", "Smith");
        insertUser("user-2", "bob", "Bob", "Jones");
        insertUser("user-3", "carol", "Carol", "White");

        player1Id = insertPlayer("user-1", "Alice", "Smith");
        player2Id = insertPlayer("user-2", "Bob", "Jones");
        player3Id = insertPlayer("user-3", "Carol", "White");

        gameId = insertGame();

        teamAId = insertTeam(gameId, "Team A");
        teamBId = insertTeam(gameId, "Team B");

        insertTeamPlayer(teamAId, player1Id);
        insertTeamPlayer(teamAId, player2Id);
        insertTeamPlayer(teamBId, player3Id);

        insertBoxScore(gameId, player1Id, 20);
        insertBoxScore(gameId, player2Id, 15);
        insertBoxScore(gameId, player3Id, 25);

        entityManager.flush();
        entityManager.clear();
    }

    @Test
    void findAllGameScores_computesTeamTotals() {
        Set<InternalPointBasedGameTeamScore> scores = basketballBoxScoreRepository.findAllGameScores(Set.of(gameId));

        assertThat(scores).hasSize(2);

        InternalPointBasedGameTeamScore teamAScore = scores.stream()
                .filter(s -> s.teamId().equals(teamAId))
                .findFirst()
                .orElseThrow();
        assertThat(teamAScore.gameId()).isEqualTo(gameId);
        assertThat(teamAScore.totalPoints()).isEqualTo(35L);

        InternalPointBasedGameTeamScore teamBScore = scores.stream()
                .filter(s -> s.teamId().equals(teamBId))
                .findFirst()
                .orElseThrow();
        assertThat(teamBScore.gameId()).isEqualTo(gameId);
        assertThat(teamBScore.totalPoints()).isEqualTo(25L);
    }

    @Test
    void findAllGameScores_noBoxScores_returnsEmpty() {
        long emptyGameId = insertGame();
        long emptyTeamId = insertTeam(emptyGameId, "Empty Team");
        insertTeamPlayer(emptyTeamId, player1Id);
        entityManager.flush();
        entityManager.clear();

        Set<InternalPointBasedGameTeamScore> scores =
                basketballBoxScoreRepository.findAllGameScores(Set.of(emptyGameId));

        assertThat(scores).isEmpty();
    }

    @Test
    void findAllGameScores_multipleGames_returnsSeparateScores() {
        long game2Id = insertGame();

        long team2AId = insertTeam(game2Id, "Team A");
        long team2BId = insertTeam(game2Id, "Team B");

        insertTeamPlayer(team2AId, player1Id);
        insertTeamPlayer(team2BId, player2Id);

        insertBoxScore(game2Id, player1Id, 30);
        insertBoxScore(game2Id, player2Id, 10);

        entityManager.flush();
        entityManager.clear();

        Set<InternalPointBasedGameTeamScore> scores =
                basketballBoxScoreRepository.findAllGameScores(Set.of(gameId, game2Id));

        assertThat(scores).hasSize(4);

        InternalPointBasedGameTeamScore game1TeamA = scores.stream()
                .filter(s -> s.gameId().equals(gameId) && s.teamId().equals(teamAId))
                .findFirst()
                .orElseThrow();
        assertThat(game1TeamA.totalPoints()).isEqualTo(35L);

        InternalPointBasedGameTeamScore game1TeamB = scores.stream()
                .filter(s -> s.gameId().equals(gameId) && s.teamId().equals(teamBId))
                .findFirst()
                .orElseThrow();
        assertThat(game1TeamB.totalPoints()).isEqualTo(25L);

        InternalPointBasedGameTeamScore game2TeamA = scores.stream()
                .filter(s -> s.gameId().equals(game2Id) && s.teamId().equals(team2AId))
                .findFirst()
                .orElseThrow();
        assertThat(game2TeamA.totalPoints()).isEqualTo(30L);

        InternalPointBasedGameTeamScore game2TeamB = scores.stream()
                .filter(s -> s.gameId().equals(game2Id) && s.teamId().equals(team2BId))
                .findFirst()
                .orElseThrow();
        assertThat(game2TeamB.totalPoints()).isEqualTo(10L);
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
                                "INSERT INTO team_instance (game_id, name) " + "VALUES (:gameId, :name) RETURNING id")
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

    private void insertBoxScore(long gameId, long playerId, int points) {
        entityManager
                .createNativeQuery("INSERT INTO basketball_box_score (game_id, player_id, points) "
                        + "VALUES (:gameId, :playerId, :points)")
                .setParameter("gameId", gameId)
                .setParameter("playerId", playerId)
                .setParameter("points", points)
                .executeUpdate();
    }
}
