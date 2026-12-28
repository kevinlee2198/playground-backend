package com.wilton.playground.league.competition.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;
import static org.assertj.core.api.Assertions.tuple;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.league.competition.domain.GameResult;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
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
    class FindIdsByIdIn {

        @Test
        void returnsTheAskedIdsThatHaveAResult_confirmedOrNot() {
            Long confirmedGameId = insertGame();
            Long withoutResultGameId = insertGame();
            Long notAskedGameId = insertGame();
            insertGameResult(gameId, false, null);
            insertGameResult(confirmedGameId, true, null);
            insertGameResult(notAskedGameId, true, null);

            assertThat(gameResultRepository.findIdsByIdIn(List.of(gameId, confirmedGameId, withoutResultGameId)))
                    .containsExactlyInAnyOrder(gameId, confirmedGameId);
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

    @Nested
    class ArchiveBooks {

        private final Instant now = Instant.parse("2026-06-01T12:00:00Z");
        private final Instant tomorrow = now.plus(1, ChronoUnit.DAYS);
        private final Instant yesterday = now.minus(1, ChronoUnit.DAYS);

        private Long leagueL;
        private Long leagueM;
        private Long leagueN;
        private Long leagueP;
        private Long gameB;
        private Long gameA;
        private Long gameC;
        private Long leagueMGame;
        private Long groupGame;

        @BeforeEach
        void setUpBooks() {
            Long orgId = insertOrganization();
            leagueL = insertLeague(orgId);
            leagueM = insertLeague(orgId);
            leagueN = insertLeague(orgId);
            leagueP = insertLeague(orgId);

            // League L, inserted in this order so ids ascend, except that B's id is taken before A's row is written
            // and B's row after it: heap order is then not id order.
            gameB = nextGameId();
            gameA = insertLeagueGame(leagueL, "SCHEDULED", tomorrow);
            insertLeagueGame(gameB, leagueL, "SCHEDULED", tomorrow);
            gameC = insertLeagueGame(leagueL, "SCHEDULED", tomorrow);
            insertGameResult(gameC, false, null);
            Long gameD = insertLeagueGame(leagueL, "FINALIZED", tomorrow);
            insertGameResult(gameD, true, null);
            insertLeagueGame(leagueL, "SCHEDULED", yesterday);
            Long gameF = insertLeagueGame(leagueL, "COMPLETE", yesterday);
            insertGameResult(gameF, false, null);
            insertLeagueGame(leagueL, "FINALIZED", yesterday);
            Long gameK = insertLeagueGame(leagueL, "FINALIZED", yesterday);
            insertGameResult(gameK, false, null);
            insertLeagueGame(leagueL, "CANCELLED", tomorrow);
            Long gameH2 = insertLeagueGame(leagueL, "CANCELLED", tomorrow);
            insertGameResult(gameH2, false, null);
            insertLeagueGame(leagueL, "CANCELLED", yesterday);
            insertLeagueGame(leagueL, "IN_PROGRESS", now.minus(1, ChronoUnit.HOURS));
            Long gameJ = insertLeagueGame(leagueL, "FORFEITED", yesterday);
            insertGameResult(gameJ, true, insertTeamInstance(gameJ));

            leagueMGame = insertLeagueGame(leagueM, "SCHEDULED", tomorrow);
            groupGame = insertGroupGame(insertGroup(), tomorrow);
            Long leaguePGame = insertLeagueGame(leagueP, "SCHEDULED", tomorrow);
            insertGameResult(leaguePGame, false, null);

            entityManager.flush();
            entityManager.clear();
        }

        @Test
        void findIdsToCancelAtArchive_upcomingGames_reportedOrNot_inIdOrder() {
            List<Long> ids = gameResultRepository.findIdsToCancelAtArchive(leagueL, now);

            assertThat(ids).containsExactly(gameB, gameA, gameC).doesNotContain(leagueMGame, groupGame);
        }

        @Test
        void findIdsToCancelAtArchive_startingExactlyNow_isNotUpcoming() {
            Long startingNow = insertLeagueGame(leagueL, "SCHEDULED", now);
            entityManager.flush();

            List<Long> ids = gameResultRepository.findIdsToCancelAtArchive(leagueL, now);

            assertThat(ids).doesNotContain(startingNow);
        }

        @Test
        void countArchivePreview_startingExactlyNow_isPastNotUpcoming() {
            insertLeagueGame(leagueL, "SCHEDULED", now);
            entityManager.flush();

            List<ArchivePreviewCountsRow> rows = gameResultRepository.countArchivePreview(List.of(leagueL), now);

            assertThat(rows)
                    .extracting(
                            ArchivePreviewCountsRow::getGamesToCancel,
                            ArchivePreviewCountsRow::getUnconfirmedResults,
                            ArchivePreviewCountsRow::getUnreportedPastGames)
                    .containsExactly(tuple(3L, 2L, 4L));
        }

        @Test
        void countArchivePreview_startedBeforeItsPlannedStart_isWithoutAResult() {
            insertLeagueGame(leagueN, "IN_PROGRESS", tomorrow);
            insertLeagueGame(leagueN, "COMPLETE", tomorrow);
            entityManager.flush();

            List<ArchivePreviewCountsRow> rows = gameResultRepository.countArchivePreview(List.of(leagueN), now);

            assertThat(rows)
                    .extracting(
                            ArchivePreviewCountsRow::getGamesToCancel,
                            ArchivePreviewCountsRow::getUnconfirmedResults,
                            ArchivePreviewCountsRow::getUnreportedPastGames)
                    .containsExactly(tuple(0L, 0L, 2L));
        }

        @Test
        void countArchivePreview_countsEachBucketPerLeague() {
            List<ArchivePreviewCountsRow> rows =
                    gameResultRepository.countArchivePreview(List.of(leagueL, leagueM, leagueN), now);

            assertThat(rows)
                    .extracting(
                            ArchivePreviewCountsRow::getLeagueId,
                            ArchivePreviewCountsRow::getGamesToCancel,
                            ArchivePreviewCountsRow::getUnconfirmedResults,
                            ArchivePreviewCountsRow::getUnreportedPastGames)
                    .containsExactlyInAnyOrder(tuple(leagueL, 3L, 2L, 3L), tuple(leagueM, 1L, 0L, 0L));
        }

        @Test
        void countArchivePreview_bucketsAreDisjoint() {
            Map<Long, Long> bucketTotals =
                    gameResultRepository.countArchivePreview(List.of(leagueL, leagueP), now).stream()
                            .collect(Collectors.toMap(
                                    ArchivePreviewCountsRow::getLeagueId,
                                    row -> row.getGamesToCancel()
                                            + row.getUnconfirmedResults()
                                            + row.getUnreportedPastGames()));

            assertThat(bucketTotals).containsOnly(entry(leagueP, 1L), entry(leagueL, 8L));
        }

        @Test
        void countArchivePreview_gamesToCancelEqualsTheIdsTheArchiveWouldCancel() {
            ArchivePreviewCountsRow row = gameResultRepository
                    .countArchivePreview(List.of(leagueL), now)
                    .getFirst();

            assertThat(row.getGamesToCancel())
                    .isEqualTo(gameResultRepository
                            .findIdsToCancelAtArchive(leagueL, now)
                            .size());
        }

        private Long nextGameId() {
            return ((Number) entityManager
                            .createNativeQuery("SELECT nextval('game_seq')")
                            .getSingleResult())
                    .longValue();
        }

        private Long insertLeagueGame(Long leagueId, String gameStatus, Instant startDate) {
            return insertLeagueGame(nextGameId(), leagueId, gameStatus, startDate);
        }

        private Long insertLeagueGame(Long id, Long leagueId, String gameStatus, Instant startDate) {
            return ((Number) entityManager
                            .createNativeQuery(
                                    "INSERT INTO game (id, sport_type, game_status, start_date, time_zone, league_id) "
                                            + "VALUES (:id, 'BASKETBALL', :status, :startDate, 'UTC', :leagueId) RETURNING id")
                            .setParameter("id", id)
                            .setParameter("status", gameStatus)
                            .setParameter("startDate", startDate)
                            .setParameter("leagueId", leagueId)
                            .getSingleResult())
                    .longValue();
        }

        private Long insertGroupGame(Long groupId, Instant startDate) {
            return ((Number) entityManager
                            .createNativeQuery(
                                    "INSERT INTO game (sport_type, game_status, start_date, time_zone, group_id) "
                                            + "VALUES ('BASKETBALL', 'SCHEDULED', :startDate, 'UTC', :groupId) RETURNING id")
                            .setParameter("startDate", startDate)
                            .setParameter("groupId", groupId)
                            .getSingleResult())
                    .longValue();
        }

        private Long insertGroup() {
            return ((Number) entityManager
                            .createNativeQuery("INSERT INTO casual_group (slug, name, timezone, created_by_id) "
                                    + "VALUES (gen_random_uuid()::text, 'Test Group', 'UTC', :userId) RETURNING id")
                            .setParameter("userId", REPORTER_ID)
                            .getSingleResult())
                    .longValue();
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
                        .createNativeQuery("INSERT INTO game (sport_type, game_status, start_date, time_zone) "
                                + "VALUES ('BASKETBALL', 'SCHEDULED', NOW(), 'UTC') RETURNING id")
                        .getSingleResult())
                .longValue();
    }

    private Long insertGameWithSeason(Long seasonId, String gameStatus) {
        return ((Number) entityManager
                        .createNativeQuery(
                                "INSERT INTO game (sport_type, game_status, start_date, time_zone, season_id) "
                                        + "VALUES ('BASKETBALL', :status, NOW(), 'UTC', :seasonId) RETURNING id")
                        .setParameter("status", gameStatus)
                        .setParameter("seasonId", seasonId)
                        .getSingleResult())
                .longValue();
    }

    private Long insertTeamInstance(Long aGameId) {
        return ((Number) entityManager
                        .createNativeQuery("INSERT INTO team_instance (game_id, side_number) VALUES (:gameId, 1 + "
                                + "(SELECT count(*) FROM team_instance WHERE game_id = :gameId)) RETURNING id")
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
