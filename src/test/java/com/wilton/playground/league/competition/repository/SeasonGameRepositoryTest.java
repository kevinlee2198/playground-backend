package com.wilton.playground.league.competition.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;
import static org.assertj.core.api.Assertions.tuple;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.common.repository.CommunityRows;
import jakarta.persistence.EntityManager;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class SeasonGameRepositoryTest extends AbstractDataJpaTest {

    private static final Long REPORTER_ID = 30L;

    @Autowired
    private SeasonGameRepository seasonGameRepository;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private EntityManager entityManager;

    @BeforeEach
    void setUp() {
        insertUser(REPORTER_ID);
        entityManager.flush();
        entityManager.clear();
    }

    @Nested
    class FindStandingsRawRows {

        @Test
        void emptySeason_returnsEmpty() {
            Long seasonId = insertSeason();
            entityManager.flush();
            entityManager.clear();

            List<StandingsRawRow> rows = seasonGameRepository.findStandingsRawRows(seasonId);

            assertThat(rows).isEmpty();
        }

        @Test
        void forfeitedGameOnly_isIncluded() {
            Long seasonId = insertSeason();
            Long forfeitedGameId = insertGameWithSeason(seasonId, "COMPLETE");
            Long winnerSideId = insertSide(forfeitedGameId);
            insertSide(forfeitedGameId);
            insertGameResult(forfeitedGameId, true, winnerSideId);
            entityManager.flush();
            entityManager.clear();

            List<StandingsRawRow> rows = seasonGameRepository.findStandingsRawRows(seasonId);

            assertThat(rows).hasSize(2);
            assertThat(rows).allMatch(StandingsRawRow::getForfeit);
            assertThat(rows).extracting(StandingsRawRow::getStatedWinnerSideId).containsOnly(winnerSideId);
        }

        @Test
        void confirmedGameWithResult_isIncluded() {
            Long seasonId = insertSeason();
            Long completeGameId = insertGameWithSeason(seasonId, "COMPLETE");
            insertSide(completeGameId);
            insertSide(completeGameId);
            insertGameResult(completeGameId, true, null);
            entityManager.flush();
            entityManager.clear();

            List<StandingsRawRow> rows = seasonGameRepository.findStandingsRawRows(seasonId);

            assertThat(rows).hasSize(2);
            assertThat(rows).allMatch(r -> completeGameId.equals(r.getGameId()) && !r.getForfeit());
        }

        @Test
        void unconfirmedReport_isExcluded() {
            Long seasonId = insertSeason();
            Long completeGameId = insertGameWithSeason(seasonId, "COMPLETE");
            insertSide(completeGameId);
            insertGameResult(completeGameId, false, null);
            entityManager.flush();
            entityManager.clear();

            List<StandingsRawRow> rows = seasonGameRepository.findStandingsRawRows(seasonId);

            assertThat(rows).isEmpty();
        }

        @Test
        void noGameResultRow_isExcluded() {
            Long seasonId = insertSeason();
            Long completeGameId = insertGameWithSeason(seasonId, "COMPLETE");
            insertSide(completeGameId);
            entityManager.flush();
            entityManager.clear();

            List<StandingsRawRow> rows = seasonGameRepository.findStandingsRawRows(seasonId);

            assertThat(rows).isEmpty();
        }

        @Test
        void otherSeasonGames_excluded() {
            Long seasonId = insertSeason();
            Long otherSeasonId = insertSeason();
            Long otherGame = insertGameWithSeason(otherSeasonId, "COMPLETE");
            insertSide(otherGame);
            insertGameResult(otherGame, true, null);
            entityManager.flush();
            entityManager.clear();

            List<StandingsRawRow> rows = seasonGameRepository.findStandingsRawRows(seasonId);

            assertThat(rows).isEmpty();
        }

        @Test
        void mixed_forfeitedAndConfirmedIncluded_unconfirmedExcluded() {
            Long seasonId = insertSeason();

            Long forfeitedGame = insertGameWithSeason(seasonId, "COMPLETE");
            insertSide(forfeitedGame);
            insertGameResult(forfeitedGame, true, insertSide(forfeitedGame));

            Long confirmedGame = insertGameWithSeason(seasonId, "COMPLETE");
            insertSide(confirmedGame);
            insertSide(confirmedGame);
            insertGameResult(confirmedGame, true, null);

            Long unconfirmedGame = insertGameWithSeason(seasonId, "COMPLETE");
            insertSide(unconfirmedGame);
            insertGameResult(unconfirmedGame, false, null);

            entityManager.flush();
            entityManager.clear();

            List<StandingsRawRow> rows = seasonGameRepository.findStandingsRawRows(seasonId);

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
            Long gameD = insertLeagueGame(leagueL, "COMPLETE", tomorrow);
            insertGameResult(gameD, true, null);
            insertLeagueGame(leagueL, "SCHEDULED", yesterday);
            Long gameF = insertLeagueGame(leagueL, "COMPLETE", yesterday);
            insertGameResult(gameF, false, null);
            insertLeagueGame(leagueL, "COMPLETE", yesterday);
            Long gameK = insertLeagueGame(leagueL, "COMPLETE", yesterday);
            insertGameResult(gameK, false, null);
            insertLeagueGame(leagueL, "CANCELLED", tomorrow);
            Long gameH2 = insertLeagueGame(leagueL, "CANCELLED", tomorrow);
            insertGameResult(gameH2, false, null);
            insertLeagueGame(leagueL, "CANCELLED", yesterday);
            insertLeagueGame(leagueL, "IN_PROGRESS", now.minus(1, ChronoUnit.HOURS));
            Long gameJ = insertLeagueGame(leagueL, "COMPLETE", yesterday);
            insertGameResult(gameJ, true, insertSide(gameJ));

            leagueMGame = insertLeagueGame(leagueM, "SCHEDULED", tomorrow);
            groupGame = insertGroupGame(insertGroup(), tomorrow);
            Long leaguePGame = insertLeagueGame(leagueP, "SCHEDULED", tomorrow);
            insertGameResult(leaguePGame, false, null);

            entityManager.flush();
            entityManager.clear();
        }

        @Test
        void findIdsToCancelAtArchive_upcomingGames_reportedOrNot_inIdOrder() {
            List<Long> ids = seasonGameRepository.findIdsToCancelAtArchive(leagueL, now);

            assertThat(ids).containsExactly(gameB, gameA, gameC).doesNotContain(leagueMGame, groupGame);
        }

        @Test
        void findIdsToCancelAtArchive_startingExactlyNow_isNotUpcoming() {
            Long startingNow = insertLeagueGame(leagueL, "SCHEDULED", now);
            entityManager.flush();

            List<Long> ids = seasonGameRepository.findIdsToCancelAtArchive(leagueL, now);

            assertThat(ids).doesNotContain(startingNow);
        }

        @Test
        void countArchivePreview_startingExactlyNow_isPastNotUpcoming() {
            insertLeagueGame(leagueL, "SCHEDULED", now);
            entityManager.flush();

            List<ArchivePreviewCountsRow> rows = seasonGameRepository.countArchivePreview(List.of(leagueL), now);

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

            List<ArchivePreviewCountsRow> rows = seasonGameRepository.countArchivePreview(List.of(leagueN), now);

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
                    seasonGameRepository.countArchivePreview(List.of(leagueL, leagueM, leagueN), now);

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
                    seasonGameRepository.countArchivePreview(List.of(leagueL, leagueP), now).stream()
                            .collect(Collectors.toMap(
                                    ArchivePreviewCountsRow::getLeagueId,
                                    row -> row.getGamesToCancel()
                                            + row.getUnconfirmedResults()
                                            + row.getUnreportedPastGames()));

            assertThat(bucketTotals).containsOnly(entry(leagueP, 1L), entry(leagueL, 8L));
        }

        @Test
        void countArchivePreview_gamesToCancelEqualsTheIdsTheArchiveWouldCancel() {
            ArchivePreviewCountsRow row = seasonGameRepository
                    .countArchivePreview(List.of(leagueL), now)
                    .getFirst();

            assertThat(row.getGamesToCancel())
                    .isEqualTo(seasonGameRepository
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
                                    "INSERT INTO game (id, sport_type, game_status, start_date, time_zone, season_id, kind, stat_entry_mode) "
                                            + "VALUES (:id, 'BASKETBALL', :status, :startDate, 'UTC', :seasonId, 'REGULAR', NULL) RETURNING id")
                            .setParameter("id", id)
                            .setParameter("status", gameStatus)
                            .setParameter("startDate", startDate)
                            .setParameter("seasonId", new CommunityRows(jdbc).season(leagueId, "Season of " + id))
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
            return new CommunityRows(jdbc).group(REPORTER_ID, "Test Group");
        }
    }

    @Test
    void findIdsWithAnUnansweredScore_theOneThatWaitedLongestFirst_andNoMoreThanAskedFor() {
        Instant now = Instant.parse("2026-06-01T12:00:00Z");
        Long seasonId = insertSeason();
        Long sentLater = insertScoreSentAt(seasonId, now.minus(1, ChronoUnit.DAYS));
        Long sentFirst = insertScoreSentAt(seasonId, now.minus(3, ChronoUnit.DAYS));
        Long sentSecond = insertScoreSentAt(seasonId, now.minus(2, ChronoUnit.DAYS));

        assertThat(seasonGameRepository.findIdsWithAnUnansweredScore(now, 2)).containsExactly(sentFirst, sentSecond);
        assertThat(seasonGameRepository.findIdsWithAnUnansweredScore(now, 3))
                .containsExactly(sentFirst, sentSecond, sentLater);
    }

    private Long insertScoreSentAt(Long seasonId, Instant sentAt) {
        Long gameId = insertGameWithSeason(seasonId, "COMPLETE");
        insertGameResult(gameId, false, null);
        jdbc.update("UPDATE game_result SET reported_at = ? WHERE id = ?", Timestamp.from(sentAt), gameId);
        return gameId;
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

    private Long insertGameWithSeason(Long seasonId, String gameStatus) {
        return ((Number) entityManager
                        .createNativeQuery(
                                "INSERT INTO game (sport_type, game_status, start_date, time_zone, season_id, kind, stat_entry_mode) "
                                        + "VALUES ('BASKETBALL', :status, NOW(), 'UTC', :seasonId, 'REGULAR', NULL) RETURNING id")
                        .setParameter("status", gameStatus)
                        .setParameter("seasonId", seasonId)
                        .getSingleResult())
                .longValue();
    }

    private Long insertSide(Long aGameId) {
        return ((Number) entityManager
                        .createNativeQuery("INSERT INTO game_side (game_id, side_number) VALUES (:gameId, 1 + "
                                + "(SELECT count(*) FROM game_side WHERE game_id = :gameId)) RETURNING id")
                        .setParameter("gameId", aGameId)
                        .getSingleResult())
                .longValue();
    }

    private void insertGameResult(Long aGameId, boolean confirmed, Long forfeitWinnerSideId) {
        if (confirmed) {
            jdbc.update(
                    "INSERT INTO game_result (id, confirmed_at, stated, stated_winner_side_id) VALUES (?, NOW(), ?, ?)",
                    aGameId,
                    forfeitWinnerSideId == null ? null : "FORFEIT",
                    forfeitWinnerSideId);
        } else {
            jdbc.update(
                    "INSERT INTO game_result (id, reported_by_id, reported_side_id, reported_at) VALUES (?, ?, ?, NOW())",
                    aGameId,
                    REPORTER_ID,
                    insertSide(aGameId));
        }
    }

    private Long insertSeason() {
        Long orgId = insertOrganization();
        Long leagueId = insertLeague(orgId);
        return new CommunityRows(jdbc).season(leagueId, "Test Season");
    }

    private Long insertOrganization() {
        return new CommunityRows(jdbc).organization(REPORTER_ID, "Test Org");
    }

    private Long insertLeague(Long orgId) {
        return new CommunityRows(jdbc).league(orgId, REPORTER_ID, "Test League");
    }
}
