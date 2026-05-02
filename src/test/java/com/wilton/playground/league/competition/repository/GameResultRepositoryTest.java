package com.wilton.playground.league.competition.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.league.competition.domain.GameResult;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.List;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class GameResultRepositoryTest extends AbstractDataJpaTest {

    private static final Long REPORTER_ID = 30L;

    @Autowired
    private GameResultRepository gameResultRepository;

    @Autowired
    private EntityManager entityManager;

    private Long gameId;

    @BeforeEach
    void setUp() {
        insertUser(REPORTER_ID);
        gameId = insertGame();
        entityManager.flush();
        entityManager.clear();
    }

    @Nested
    class PersistableContract {

        @Test
        void saveOfNewEntityIssuesSingleInsertNoSelect() {
            Statistics stats = entityManager
                    .getEntityManagerFactory()
                    .unwrap(org.hibernate.SessionFactory.class)
                    .getStatistics();
            boolean statsWereEnabled = stats.isStatisticsEnabled();
            stats.setStatisticsEnabled(true);
            stats.clear();
            try {
                gameResultRepository.save(newResult(gameId));
                entityManager.flush();

                assertThat(stats.getEntityInsertCount()).isEqualTo(1);
                assertThat(stats.getEntityLoadCount()).isZero();
            } finally {
                stats.setStatisticsEnabled(statsWereEnabled);
            }
        }

        @Test
        void isNewFlipsToFalseAfterPersist() {
            GameResult result = newResult(gameId);

            assertThat(result.isNew()).isTrue();

            gameResultRepository.save(result);
            entityManager.flush();

            assertThat(result.isNew()).isFalse();
        }

        @Test
        void reloadedEntityHasIsNewFalse() {
            gameResultRepository.save(newResult(gameId));
            entityManager.flush();
            entityManager.clear();

            GameResult reloaded = gameResultRepository.findById(gameId).orElseThrow();

            assertThat(reloaded.isNew()).isFalse();
        }
    }

    @Nested
    class SharedPrimaryKey {

        @Test
        void idEqualsGameId() {
            GameResult result = gameResultRepository.save(newResult(gameId));
            entityManager.flush();

            assertThat(result.getId()).isEqualTo(gameId);
        }

        @Test
        void deletingGameCascadesToGameResult() {
            gameResultRepository.save(newResult(gameId));
            entityManager.flush();
            entityManager.clear();

            entityManager
                    .createNativeQuery("DELETE FROM game WHERE id = :id")
                    .setParameter("id", gameId)
                    .executeUpdate();

            assertThat(gameResultRepository.findById(gameId)).isEmpty();
        }
    }

    @Nested
    class FindAllByIdIn {

        @Test
        void returnsOnlyMatchingIds() {
            Long otherGameId = insertGame();
            Long thirdGameId = insertGame();
            entityManager.flush();

            gameResultRepository.save(newResult(gameId));
            gameResultRepository.save(newResult(otherGameId));
            gameResultRepository.save(newResult(thirdGameId));
            entityManager.flush();
            entityManager.clear();

            List<GameResult> results = gameResultRepository.findAllByIdIn(List.of(gameId, thirdGameId));

            assertThat(results).extracting(GameResult::getId).containsExactlyInAnyOrder(gameId, thirdGameId);
        }
    }

    @Nested
    class FindStandingsRawRows {

        @Test
        void emptySeason_returnsEmpty() {
            Long seasonId = insertSeason();
            entityManager.flush();
            entityManager.clear();

            List<StandingsRawRow> rows = gameResultRepository.findStandingsRawRows(seasonId);

            assertThat(rows).isEmpty();
        }

        @Test
        void forfeitedGameOnly_isIncluded() {
            Long seasonId = insertSeason();
            Long forfeitedGameId = insertGameWithSeason(seasonId, "FORFEITED");
            Long ti1 = insertTeamInstance(forfeitedGameId);
            Long ti2 = insertTeamInstance(forfeitedGameId);
            insertGameResult(forfeitedGameId, false, ti1);
            entityManager.flush();
            entityManager.clear();

            List<StandingsRawRow> rows = gameResultRepository.findStandingsRawRows(seasonId);

            assertThat(rows).hasSize(2);
            assertThat(rows).allMatch(r -> "FORFEITED".equals(r.getGameStatus()));
            assertThat(rows)
                    .extracting(StandingsRawRow::getForfeitWinnerTeamInstanceId)
                    .containsOnly(ti1);
        }

        @Test
        void confirmedGameWithResult_isIncluded() {
            Long seasonId = insertSeason();
            Long completeGameId = insertGameWithSeason(seasonId, "COMPLETE");
            insertTeamInstance(completeGameId);
            insertTeamInstance(completeGameId);
            insertGameResult(completeGameId, true, null);
            entityManager.flush();
            entityManager.clear();

            List<StandingsRawRow> rows = gameResultRepository.findStandingsRawRows(seasonId);

            assertThat(rows).hasSize(2);
            assertThat(rows).allMatch(r -> completeGameId.equals(r.getGameId()));
        }

        @Test
        void unconfirmedReport_isExcluded() {
            Long seasonId = insertSeason();
            Long completeGameId = insertGameWithSeason(seasonId, "COMPLETE");
            insertTeamInstance(completeGameId);
            insertGameResult(completeGameId, false, null);
            entityManager.flush();
            entityManager.clear();

            List<StandingsRawRow> rows = gameResultRepository.findStandingsRawRows(seasonId);

            assertThat(rows).isEmpty();
        }

        @Test
        void noGameResultRow_isExcluded() {
            Long seasonId = insertSeason();
            Long completeGameId = insertGameWithSeason(seasonId, "COMPLETE");
            insertTeamInstance(completeGameId);
            entityManager.flush();
            entityManager.clear();

            List<StandingsRawRow> rows = gameResultRepository.findStandingsRawRows(seasonId);

            assertThat(rows).isEmpty();
        }

        @Test
        void otherSeasonGames_excluded() {
            Long seasonId = insertSeason();
            Long otherSeasonId = insertSeason();
            Long otherGame = insertGameWithSeason(otherSeasonId, "COMPLETE");
            insertTeamInstance(otherGame);
            insertGameResult(otherGame, true, null);
            entityManager.flush();
            entityManager.clear();

            List<StandingsRawRow> rows = gameResultRepository.findStandingsRawRows(seasonId);

            assertThat(rows).isEmpty();
        }

        @Test
        void mixed_forfeitedAndConfirmedIncluded_unconfirmedExcluded() {
            Long seasonId = insertSeason();

            Long forfeitedGame = insertGameWithSeason(seasonId, "FORFEITED");
            insertTeamInstance(forfeitedGame);
            insertTeamInstance(forfeitedGame);
            insertGameResult(forfeitedGame, false, null);

            Long confirmedGame = insertGameWithSeason(seasonId, "COMPLETE");
            insertTeamInstance(confirmedGame);
            insertTeamInstance(confirmedGame);
            insertGameResult(confirmedGame, true, null);

            Long unconfirmedGame = insertGameWithSeason(seasonId, "COMPLETE");
            insertTeamInstance(unconfirmedGame);
            insertGameResult(unconfirmedGame, false, null);

            entityManager.flush();
            entityManager.clear();

            List<StandingsRawRow> rows = gameResultRepository.findStandingsRawRows(seasonId);

            assertThat(rows).hasSize(4);
            long distinctGameCount =
                    rows.stream().map(StandingsRawRow::getGameId).distinct().count();
            assertThat(distinctGameCount).isEqualTo(2);
        }
    }

    private GameResult newResult(Long id) {
        GameResult result = new GameResult();
        result.setId(id);
        result.setReportedById(REPORTER_ID);
        result.setReportedAt(Instant.parse("2026-04-19T18:00:00Z"));
        return result;
    }

    private void insertUser(Long id) {
        entityManager
                .createNativeQuery(
                        "INSERT INTO playground_user (id, keycloak_sub, username, first_name, last_name, locale) "
                                + "VALUES (:id, :sub, :username, 'Test', 'User', 'en')")
                .setParameter("id", id)
                .setParameter("sub", "gr-sub-" + id)
                .setParameter("username", "gruser" + id)
                .executeUpdate();
    }

    private Long insertGame() {
        return ((Number) entityManager
                        .createNativeQuery("INSERT INTO game (sport_type, game_status, start_date) "
                                + "VALUES ('BASKETBALL', 'SCHEDULED', NOW()) RETURNING id")
                        .getSingleResult())
                .longValue();
    }

    private Long insertGameWithSeason(Long seasonId, String gameStatus) {
        return ((Number) entityManager
                        .createNativeQuery("INSERT INTO game (sport_type, game_status, start_date, season_id) "
                                + "VALUES ('BASKETBALL', :status, NOW(), :seasonId) RETURNING id")
                        .setParameter("status", gameStatus)
                        .setParameter("seasonId", seasonId)
                        .getSingleResult())
                .longValue();
    }

    private Long insertTeamInstance(Long aGameId) {
        return ((Number) entityManager
                        .createNativeQuery("INSERT INTO team_instance (game_id) VALUES (:gameId) RETURNING id")
                        .setParameter("gameId", aGameId)
                        .getSingleResult())
                .longValue();
    }

    private void insertGameResult(Long aGameId, boolean confirmed, Long forfeitWinnerTiId) {
        if (forfeitWinnerTiId != null) {
            entityManager
                    .createNativeQuery("INSERT INTO game_result "
                            + "(id, reported_by_id, reported_at, confirmed_at, forfeit_winner_team_instance_id) "
                            + "VALUES (:id, :reporterId, NOW(), "
                            + (confirmed ? "NOW()" : "NULL")
                            + ", :tiId)")
                    .setParameter("id", aGameId)
                    .setParameter("reporterId", REPORTER_ID)
                    .setParameter("tiId", forfeitWinnerTiId)
                    .executeUpdate();
        } else {
            entityManager
                    .createNativeQuery("INSERT INTO game_result (id, reported_by_id, reported_at, confirmed_at) "
                            + "VALUES (:id, :reporterId, NOW(), "
                            + (confirmed ? "NOW()" : "NULL")
                            + ")")
                    .setParameter("id", aGameId)
                    .setParameter("reporterId", REPORTER_ID)
                    .executeUpdate();
        }
    }

    private Long insertSeason() {
        Long orgId = insertOrganization();
        Long leagueId = insertLeague(orgId);
        return ((Number) entityManager
                        .createNativeQuery(
                                "INSERT INTO season (league_id, name) VALUES (:leagueId, 'Test Season') RETURNING id")
                        .setParameter("leagueId", leagueId)
                        .getSingleResult())
                .longValue();
    }

    private Long insertOrganization() {
        return ((Number) entityManager
                        .createNativeQuery("INSERT INTO organization (slug, name, created_by_id) "
                                + "VALUES (gen_random_uuid()::text, 'Test Org', :userId) RETURNING id")
                        .setParameter("userId", REPORTER_ID)
                        .getSingleResult())
                .longValue();
    }

    private Long insertLeague(Long orgId) {
        return ((Number) entityManager
                        .createNativeQuery(
                                "INSERT INTO league (organization_id, slug, name, sport_type, timezone, created_by_id) "
                                        + "VALUES (:orgId, gen_random_uuid()::text, 'Test League', "
                                        + "'BASKETBALL', 'UTC', :userId) RETURNING id")
                        .setParameter("orgId", orgId)
                        .setParameter("userId", REPORTER_ID)
                        .getSingleResult())
                .longValue();
    }
}
