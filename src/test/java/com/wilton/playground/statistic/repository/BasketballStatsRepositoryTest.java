package com.wilton.playground.statistic.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.statistic.domain.InternalPointBasedGameTeamScore;
import jakarta.persistence.EntityManager;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class BasketballStatsRepositoryTest extends AbstractDataJpaTest {

    @Autowired
    private BasketballStatsRepository basketballStatsRepository;

    @Autowired
    private EntityManager entityManager;

    private long gameId;
    private long teamAId;
    private long teamBId;

    private static final long USER1 = 1L;
    private static final long USER2 = 2L;
    private static final long USER3 = 3L;

    @BeforeEach
    void setUp() {
        insertUser(USER1, "alice", "Alice", "Smith");
        insertUser(USER2, "bob", "Bob", "Jones");
        insertUser(USER3, "carol", "Carol", "White");

        gameId = insertGame();

        teamAId = insertTeam(gameId, "Team A");
        teamBId = insertTeam(gameId, "Team B");

        insertTeamMember(teamAId, USER1);
        insertTeamMember(teamAId, USER2);
        insertTeamMember(teamBId, USER3);

        insertStats(gameId, USER1, 20);
        insertStats(gameId, USER2, 15);
        insertStats(gameId, USER3, 25);

        entityManager.flush();
        entityManager.clear();
    }

    @Test
    void findAllGameScores_computesTeamTotals() {
        Set<InternalPointBasedGameTeamScore> scores = basketballStatsRepository.findAllGameScores(Set.of(gameId));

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
    void findAllGameScores_noStats_returnsEmpty() {
        long emptyGameId = insertGame();
        long emptyTeamId = insertTeam(emptyGameId, "Empty Team");
        insertTeamMember(emptyTeamId, USER1);
        entityManager.flush();
        entityManager.clear();

        Set<InternalPointBasedGameTeamScore> scores = basketballStatsRepository.findAllGameScores(Set.of(emptyGameId));

        assertThat(scores).isEmpty();
    }

    @Test
    void findAllGameScores_multipleGames_returnsSeparateScores() {
        long game2Id = insertGame();

        long team2AId = insertTeam(game2Id, "Team A");
        long team2BId = insertTeam(game2Id, "Team B");

        insertTeamMember(team2AId, USER1);
        insertTeamMember(team2BId, USER2);

        insertStats(game2Id, USER1, 30);
        insertStats(game2Id, USER2, 10);

        entityManager.flush();
        entityManager.clear();

        Set<InternalPointBasedGameTeamScore> scores =
                basketballStatsRepository.findAllGameScores(Set.of(gameId, game2Id));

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

    @Test
    void deleteForGameAndUsers_deletesThoseUsersRowsOnThatGameOnly() {
        long user7 = 7L;
        long user8 = 8L;
        insertUser(user7, "gina", "Gina", "Green");
        insertUser(user8, "hank", "Hank", "Hill");
        long game1Id = insertGame();
        long game2Id = insertGame();
        insertStats(game1Id, user7, 4);
        insertStats(game1Id, user8, 6);
        insertStats(game2Id, user7, 8);
        entityManager.flush();
        entityManager.clear();

        int deleted = basketballStatsRepository.deleteForGameAndUsers(game1Id, Set.of(user7));

        assertThat(deleted).isEqualTo(1);
        assertThat(basketballStatsRepository.findByGame_IdAndUser_Id(game1Id, user7))
                .isEmpty();
        assertThat(basketballStatsRepository.findByGame_IdAndUser_Id(game1Id, user8))
                .isPresent();
        assertThat(basketballStatsRepository.findByGame_IdAndUser_Id(game2Id, user7))
                .isPresent();
        assertThat(basketballStatsRepository.findByGame_IdAndUser_Id(gameId, USER1))
                .isPresent();
    }

    private void insertUser(Long id, String username, String firstName, String lastName) {
        entityManager
                .createNativeQuery(
                        "INSERT INTO playground_user (id, keycloak_sub, username, first_name, last_name, locale) "
                                + "VALUES (:id, :keycloakSub, :username, :firstName, :lastName, 'en')")
                .setParameter("id", id)
                .setParameter("keycloakSub", "test-sub-" + id)
                .setParameter("username", username)
                .setParameter("firstName", firstName)
                .setParameter("lastName", lastName)
                .executeUpdate();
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

    private void insertTeamMember(long teamInstanceId, long userId) {
        entityManager
                .createNativeQuery(
                        "INSERT INTO team_instance_members (team_instance_id, user_id) VALUES (:teamInstanceId, :userId)")
                .setParameter("teamInstanceId", teamInstanceId)
                .setParameter("userId", userId)
                .executeUpdate();
    }

    private void insertStats(long gameId, long userId, int points) {
        entityManager
                .createNativeQuery("INSERT INTO basketball_stats (game_id, user_id, points) "
                        + "VALUES (:gameId, :userId, :points)")
                .setParameter("gameId", gameId)
                .setParameter("userId", userId)
                .setParameter("points", points)
                .executeUpdate();
    }
}
