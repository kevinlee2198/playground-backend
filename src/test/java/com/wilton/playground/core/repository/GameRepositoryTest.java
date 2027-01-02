package com.wilton.playground.core.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.common.repository.CommunityRows;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameAudience;
import com.wilton.playground.core.domain.GameOrigin;
import com.wilton.playground.core.domain.sport.BaseballGameMetadata;
import com.wilton.playground.core.domain.sport.BasketballGameMetadata;
import com.wilton.playground.core.domain.sport.FootballGameMetadata;
import com.wilton.playground.core.domain.sport.GameMetadataEntity;
import com.wilton.playground.core.domain.sport.PickleballGameMetadata;
import com.wilton.playground.core.domain.sport.SoccerGameMetadata;
import com.wilton.playground.core.domain.sport.TennisGameMetadata;
import com.wilton.playground.core.domain.sport.VolleyballGameMetadata;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class GameRepositoryTest extends AbstractDataJpaTest {

    private static final Long USER_ID = 10L;
    private static final Instant NOW = Instant.parse("2026-06-01T12:00:00Z");

    @Autowired
    private GameRepository gameRepository;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private EntityManager entityManager;

    private Long seriesId;
    private Long leagueId;
    private Long seasonId;
    private Long groupId;
    private Long orgId;

    private int occurrenceDay;

    @BeforeEach
    void setUp() {
        entityManager
                .createNativeQuery(
                        "INSERT INTO playground_user (id, keycloak_sub, username, first_name, last_name, locale) "
                                + "VALUES (:id, 'game-repo-sub', 'gamerepo', 'Test', 'User', 'en')")
                .setParameter("id", USER_ID)
                .executeUpdate();
        groupId = insertGroup("game-repo");
        seriesId = new CommunityRows(jdbc).gameSeries(groupId, "BASKETBALL");
        orgId = new CommunityRows(jdbc).organization(USER_ID, "Org");
        leagueId = insertLeague("game-repo-league");
        seasonId = new CommunityRows(jdbc).season(leagueId, "Season");
    }

    @Nested
    class DeletingAGameWhoseSettingsWereRead {

        static Stream<Arguments> theSettingsOfEverySport() {
            return Stream.of(
                    Arguments.of(BaseballGameMetadata.class, "baseball_game_metadata (game_id) VALUES (:id)"),
                    Arguments.of(
                            BasketballGameMetadata.class,
                            "basketball_game_metadata (game_id, format) VALUES (:id, 'FIVE_ON_FIVE')"),
                    Arguments.of(
                            FootballGameMetadata.class,
                            "football_game_metadata (game_id, format) VALUES (:id, 'FLAG_FOOTBALL')"),
                    Arguments.of(
                            PickleballGameMetadata.class,
                            "pickleball_game_metadata (game_id, format) VALUES (:id, 'DOUBLES')"),
                    Arguments.of(
                            SoccerGameMetadata.class,
                            "soccer_game_metadata (game_id, format) VALUES (:id, 'SEVEN_ON_SEVEN')"),
                    Arguments.of(
                            TennisGameMetadata.class, "tennis_game_metadata (game_id, format) VALUES (:id, 'DOUBLES')"),
                    Arguments.of(
                            VolleyballGameMetadata.class,
                            "volleyball_game_metadata (game_id, format) VALUES (:id, 'INDOOR')"));
        }

        @ParameterizedTest
        @MethodSource("theSettingsOfEverySport")
        void deletesBoth(Class<? extends GameMetadataEntity> settings, String row) {
            Long gameId = insertLeagueGame(NOW, "SCHEDULED");
            entityManager
                    .createNativeQuery("INSERT INTO " + row)
                    .setParameter("id", gameId)
                    .executeUpdate();
            assertThat(entityManager.find(Game.class, gameId)).isNotNull();
            assertThat(entityManager.find(settings, gameId)).isNotNull();

            gameRepository.deleteById(gameId);
            entityManager.flush();
            entityManager.clear();

            assertThat(entityManager.find(Game.class, gameId)).isNull();
            assertThat(entityManager.find(settings, gameId)).isNull();
        }

        @Test
        @Tag("conventions")
        void theListAboveNamesEverySport() {
            assertThat(theSettingsOfEverySport().map(row -> row.get()[0]))
                    .containsExactlyInAnyOrder((Object[]) GameMetadataEntity.class.getPermittedSubclasses());
        }
    }

    @Nested
    class FeedWindow {

        private final Instant from = NOW.minus(Duration.ofDays(90));
        private final Instant to = NOW.plus(Duration.ofDays(90));

        @Test
        void group_boundsInclusive_otherGroupExcluded() {
            Long atFrom = insertGame("group_id", groupId, from, "SCHEDULED");
            Long atTo = insertGame("group_id", groupId, to, "CANCELLED");
            insertGame("group_id", groupId, to.plusSeconds(1), "SCHEDULED");
            Long otherGroup = insertGroup("game-repo-other");
            insertGame("group_id", otherGroup, NOW, "SCHEDULED");
            insertLeagueGame(NOW, "SCHEDULED");

            assertThat(gameRepository.findByGroupIdAndStartDateBetweenOrderByStartDateAscIdAsc(groupId, from, to))
                    .extracting(Game::getId)
                    .containsExactly(atFrom, atTo);
        }
    }

    @Nested
    class GroupArchiveIds {

        @Test
        void upcomingScheduledGamesOfTheGroupOnly_inIdOrder() {
            // B's id is taken before A's row is written and B's row after it, so heap order is not id order.
            Long gameB = nextGameId();
            Long gameA = insertGame("group_id", groupId, NOW.plus(Duration.ofDays(1)), "SCHEDULED");
            insertGame(gameB, "group_id", groupId, NOW.plus(Duration.ofDays(2)), "SCHEDULED");
            insertGame("group_id", groupId, NOW.minus(Duration.ofDays(1)), "SCHEDULED");
            insertGame("group_id", groupId, NOW, "SCHEDULED");
            insertGame("group_id", groupId, NOW.plus(Duration.ofDays(1)), "IN_PROGRESS");
            insertGame("group_id", insertGroup("game-repo-other"), NOW.plus(Duration.ofDays(1)), "SCHEDULED");

            assertThat(gameRepository.findComingIdsByGroupId(groupId, NOW)).containsExactly(gameB, gameA);
        }
    }

    @Nested
    class LeagueIdLookup {

        @Test
        void findLeagueIdById_leagueGame_returnsItsLeague_seriesAndMissingGame_empty() {
            Long leagueGame = insertLeagueGame(NOW, "SCHEDULED");
            Long seriesGame = insertSeriesGame(NOW, "SCHEDULED");

            assertThat(gameRepository.findLeagueIdById(leagueGame)).contains(leagueId);
            assertThat(gameRepository.findLeagueIdById(seriesGame)).isEmpty();
            assertThat(gameRepository.findLeagueIdById(999_999L)).isEmpty();
        }
    }

    @Nested
    class ParentLookup {

        @Test
        void findParentsByIdIn_leagueSeriesAndParentlessGames_missingIdAbsent() {
            Long leagueGame = insertLeagueGame(NOW, "SCHEDULED");
            Long seriesGame = insertSeriesGame(NOW, "SCHEDULED");
            Long groupGame = insertGame("group_id", groupId, NOW, "SCHEDULED");
            Long parentlessGame = id(entityManager
                    .createNativeQuery("INSERT INTO game (sport_type, game_status, start_date, time_zone)"
                            + " VALUES ('BASKETBALL', 'SCHEDULED', :startDate, 'UTC') RETURNING id")
                    .setParameter("startDate", Timestamp.from(NOW)));

            List<GameParentRow> rows = gameRepository.findParentsByIdIn(
                    List.of(leagueGame, seriesGame, groupGame, parentlessGame, 999_999L));

            assertThat(rows)
                    .extracting(GameParentRow::getId, GameParentRow::getLeagueId, GameParentRow::getGroupId)
                    .containsExactlyInAnyOrder(
                            tuple(leagueGame, leagueId, null),
                            tuple(seriesGame, null, groupId),
                            tuple(groupGame, null, groupId),
                            tuple(parentlessGame, null, null));
        }
    }

    @Nested
    class Audience {

        @ParameterizedTest
        @CsvSource({"PUBLIC, PUBLIC", "PUBLIC, PRIVATE", "UNLISTED, PUBLIC", "UNLISTED, PRIVATE"})
        void aGameOfALeague_isPrivateWhileTheLeagueIsClosed_andAsChosenOtherwise(String league, String chosen) {
            Long game = insertLeagueGame(NOW, "SCHEDULED");
            change("league", league, leagueId);
            change("game", chosen, game);

            GameVisibility expected =
                    "UNLISTED".equals(league) ? GameVisibility.PRIVATE : GameVisibility.valueOf(chosen);
            assertThat(gameRepository.findById(game)).map(Game::getAudience).contains(expected);
            assertThat(audienceInSql(game)).isEqualTo(expected.name());
        }

        @ParameterizedTest
        @ValueSource(strings = {"PUBLIC", "PROTECTED", "PRIVATE"})
        void anyOtherGame_isAsChosen(String chosen) {
            Long game = id(entityManager
                    .createNativeQuery("INSERT INTO game (sport_type, game_status, start_date, time_zone)"
                            + " VALUES ('BASKETBALL', 'SCHEDULED', :startDate, 'UTC') RETURNING id")
                    .setParameter("startDate", Timestamp.from(NOW)));
            change("league", "UNLISTED", leagueId);
            change("game", chosen, game);

            assertThat(gameRepository.findById(game)).map(Game::getAudience).contains(GameVisibility.valueOf(chosen));
            assertThat(audienceInSql(game)).isEqualTo(chosen);
        }

        private void change(String table, String visibility, Long id) {
            entityManager
                    .createNativeQuery("UPDATE " + table + " SET visibility = :visibility WHERE id = :id")
                    .setParameter("visibility", visibility)
                    .setParameter("id", id)
                    .executeUpdate();
        }

        private Object audienceInSql(Long game) {
            return entityManager
                    .createNativeQuery("SELECT " + GameAudience.SQL + " FROM game g WHERE g.id = :id")
                    .setParameter("id", game)
                    .getSingleResult();
        }
    }

    @Nested
    class AuthRowLookup {

        @Test
        void findAuthRowsByIdIn_returnsWhetherTheResultIsConfirmed_audienceAndParents() {
            Long leagueGame = insertLeagueGame(NOW, "SCHEDULED");
            Long disputedGame = insertLeagueGame(NOW, "SCHEDULED");
            Long groupGame = insertGame("group_id", groupId, NOW, "COMPLETE");
            jdbc.update("INSERT INTO game_result (id, objected_at) VALUES (?, NOW())", disputedGame);
            jdbc.update("INSERT INTO game_result (id, confirmed_at) VALUES (?, NOW())", groupGame);
            entityManager
                    .createNativeQuery("UPDATE game SET visibility = 'PRIVATE' WHERE id = :id")
                    .setParameter("id", groupGame)
                    .executeUpdate();

            List<GameAuthRow> rows =
                    gameRepository.findAuthRowsByIdIn(List.of(leagueGame, disputedGame, groupGame, 999_999L));

            assertThat(rows)
                    .extracting(
                            GameAuthRow::getId,
                            GameAuthRow::getResultConfirmed,
                            GameAuthRow::getAudience,
                            GameAuthRow::getLeagueId,
                            GameAuthRow::getGroupId)
                    .containsExactlyInAnyOrder(
                            tuple(leagueGame, false, GameVisibility.PUBLIC, leagueId, null),
                            tuple(disputedGame, false, GameVisibility.PUBLIC, leagueId, null),
                            tuple(groupGame, true, GameVisibility.PRIVATE, null, groupId));
        }
    }

    @Nested
    class Recordings {

        private static final Long OTHER_USER_ID = 11L;
        private static final UUID REQUEST_ID = UUID.fromString("5f3c9a1e-2b7d-4e8f-a6c1-9d0e2f4b6a83");

        @BeforeEach
        void insertOtherUser() {
            entityManager
                    .createNativeQuery(
                            "INSERT INTO playground_user (id, keycloak_sub, username, first_name, last_name, locale) "
                                    + "VALUES (:id, 'game-repo-other-sub', 'gamerepoother', 'Other', 'User', 'en')")
                    .setParameter("id", OTHER_USER_ID)
                    .executeUpdate();
        }

        @Test
        void findByResultRecordedByIdAndRecordRequestId_findsOnlyThatRecorder() {
            Long mine = insertRecordedGame(USER_ID, "LOGGED", REQUEST_ID, NOW);
            Long theirs = insertRecordedGame(OTHER_USER_ID, "LOGGED", REQUEST_ID, NOW);

            assertThat(gameRepository.findByResultRecordedByIdAndRecordRequestId(USER_ID, REQUEST_ID))
                    .map(Game::getId)
                    .contains(mine);
            assertThat(gameRepository.findByResultRecordedByIdAndRecordRequestId(OTHER_USER_ID, REQUEST_ID))
                    .map(Game::getId)
                    .contains(theirs);
            assertThat(gameRepository.findByResultRecordedByIdAndRecordRequestId(USER_ID, UUID.randomUUID()))
                    .isEmpty();
        }

        @Test
        void countByResultRecordedByIdAndOriginAndResultRecordedAtAfter_excludesPlannedGamesAndOlderThanTheBound() {
            Instant bound = NOW.minus(Duration.ofHours(1));
            insertRecordedGame(USER_ID, "LOGGED", UUID.randomUUID(), bound.plusSeconds(1));
            insertRecordedGame(USER_ID, "LOGGED", UUID.randomUUID(), NOW);
            insertRecordedGame(USER_ID, "LOGGED", UUID.randomUUID(), bound);
            insertRecordedGame(USER_ID, "LOGGED", UUID.randomUUID(), bound.minus(Duration.ofHours(1)));
            insertRecordedGame(USER_ID, "PLANNED", UUID.randomUUID(), NOW);
            insertRecordedGame(OTHER_USER_ID, "LOGGED", UUID.randomUUID(), NOW);

            assertThat(gameRepository.countByResultRecordedByIdAndOriginAndResultRecordedAtAfter(
                            USER_ID, GameOrigin.LOGGED, bound))
                    .isEqualTo(2);
        }

        @Test
        void countByResultRecordedByIdAndOriginAndResultRecordedAtAfter_excludesALeagueGameTheRecorderSettled() {
            insertRecordedGame(USER_ID, "LOGGED", UUID.randomUUID(), NOW);
            insertSettledGame(USER_ID);
            new CommunityRows(jdbc)
                    .putInLeague(insertRecordedGame(USER_ID, "LOGGED", UUID.randomUUID(), NOW), leagueId);
            new CommunityRows(jdbc).putInLeague(insertSettledGame(OTHER_USER_ID), leagueId);
            new CommunityRows(jdbc).putInLeague(insertSettledGame(USER_ID), leagueId);

            assertThat(gameRepository.countByResultRecordedByIdAndOriginAndResultRecordedAtAfter(
                            USER_ID, GameOrigin.LOGGED, NOW.minus(Duration.ofHours(1))))
                    .isEqualTo(4);
        }

        private Long insertSettledGame(Long confirmedById) {
            Long gameId = insertRecordedGame(USER_ID, "LOGGED", UUID.randomUUID(), NOW);
            jdbc.update(
                    "INSERT INTO game_result (id, confirmed_by_id, confirmed_at) VALUES (?, ?, now())",
                    gameId,
                    confirmedById);
            return gameId;
        }

        @Test
        void theLink_isSavedWithTheAudience_andGoesWithIt() {
            Long gameId = insertRecordedGame(USER_ID, "LOGGED", REQUEST_ID, NOW);
            Game game = gameRepository.findById(gameId).orElseThrow();

            game.setVisibility(GameVisibility.LINK);
            entityManager.flush();
            String first = shareTokenColumn(gameId);
            game.setVisibility(GameVisibility.LINK);
            entityManager.flush();
            boolean kept = first.equals(shareTokenColumn(gameId));
            game.setVisibility(GameVisibility.PRIVATE);
            entityManager.flush();
            boolean gone = shareTokenColumn(gameId) == null;
            game.setVisibility(GameVisibility.LINK);
            entityManager.flush();

            assertThat(kept).isTrue();
            assertThat(gone).isTrue();
            assertThat(first.equals(shareTokenColumn(gameId))).isFalse();
        }

        @Test
        void findIdsPlannedForTheLinkAmong_leavesOutLoggedAndPrivateGames() {
            Long planned = forTheLink(insertRecordedGame(USER_ID, "PLANNED", REQUEST_ID, NOW));
            Long logged = forTheLink(insertRecordedGame(USER_ID, "LOGGED", UUID.randomUUID(), NOW));
            Long privateGame = insertRecordedGame(USER_ID, "PLANNED", UUID.randomUUID(), NOW);

            assertThat(gameRepository.findIdsPlannedForTheLinkAmong(List.of(planned, logged, privateGame)))
                    .containsExactly(planned);
        }

        private Long forTheLink(Long gameId) {
            gameRepository.findById(gameId).orElseThrow().setVisibility(GameVisibility.LINK);
            entityManager.flush();
            return gameId;
        }

        private String shareTokenColumn(Long gameId) {
            return (String) entityManager
                    .createNativeQuery("SELECT share_token FROM game WHERE id = :id")
                    .setParameter("id", gameId)
                    .getSingleResult();
        }

        private Long insertRecordedGame(Long recorderId, String origin, UUID requestId, Instant recordedAt) {
            return id(entityManager
                    .createNativeQuery("INSERT INTO game (sport_type, game_status, start_date, visibility,"
                            + " stat_entry_mode, origin, result_recorded_at, result_recorded_by_id,"
                            + " record_request_id, time_zone) VALUES ('TENNIS', 'COMPLETE', :startDate,"
                            + " 'PRIVATE', 'SELF_REPORT', :origin, :recordedAt, :recorderId, :requestId, 'UTC')"
                            + " RETURNING id")
                    .setParameter("startDate", Timestamp.from(NOW.minus(Duration.ofDays(1))))
                    .setParameter("origin", origin)
                    .setParameter("recordedAt", Timestamp.from(recordedAt))
                    .setParameter("recorderId", recorderId)
                    .setParameter("requestId", requestId));
        }
    }

    private Long insertGame(String ownerColumn, Long ownerId, Instant startDate, String status) {
        return insertGame(nextGameId(), ownerColumn, ownerId, startDate, status);
    }

    private Long nextGameId() {
        return id(entityManager.createNativeQuery("SELECT nextval('game_seq')"));
    }

    private Long insertGame(Long id, String ownerColumn, Long ownerId, Instant startDate, String status) {
        return id(entityManager
                .createNativeQuery("INSERT INTO game (id, sport_type, game_status, start_date, time_zone, "
                        + ownerColumn + ", kind, stat_entry_mode)"
                        + " VALUES (:id, 'BASKETBALL', :status, :startDate, 'UTC', :ownerId, "
                        + (ownerColumn.equals("season_id") ? "'REGULAR', NULL" : "NULL, 'OPEN'") + ") RETURNING id")
                .setParameter("id", id)
                .setParameter("status", status)
                .setParameter("startDate", Timestamp.from(startDate))
                .setParameter("ownerId", ownerId));
    }

    private Long insertLeague(String name) {
        return new CommunityRows(jdbc).league(orgId, USER_ID, name);
    }

    private Long insertGroup(String name) {
        return new CommunityRows(jdbc).group(USER_ID, name);
    }

    private Long insertSeriesGame(Instant startDate, String status) {
        return id(entityManager
                .createNativeQuery("INSERT INTO game (sport_type, game_status, start_date, time_zone, group_id,"
                        + " source_series_id, source_occurrence_date) VALUES ('BASKETBALL', :status, :startDate, 'UTC',"
                        + " :groupId, :seriesId, DATE '2026-01-01' + " + occurrenceDay++ + ") RETURNING id")
                .setParameter("groupId", groupId)
                .setParameter("status", status)
                .setParameter("startDate", Timestamp.from(startDate))
                .setParameter("seriesId", seriesId));
    }

    private Long insertLeagueGame(Instant startDate, String status) {
        return insertGame("season_id", seasonId, startDate, status);
    }

    private static Long id(Query query) {
        return ((Number) query.getSingleResult()).longValue();
    }
}
