package com.wilton.playground.core.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameOrigin;
import com.wilton.playground.core.domain.sport.BaseballGameMetadata;
import com.wilton.playground.core.domain.sport.BasketballGameMetadata;
import com.wilton.playground.core.domain.sport.FootballGameMetadata;
import com.wilton.playground.core.domain.sport.GameMetadataEntity;
import com.wilton.playground.core.domain.sport.PickleballGameMetadata;
import com.wilton.playground.core.domain.sport.TennisGameMetadata;
import com.wilton.playground.core.domain.sport.VolleyballGameMetadata;
import com.wilton.playground.core.security.ShareTokens;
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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;

class GameRepositoryTest extends AbstractDataJpaTest {

    private static final Long USER_ID = 10L;
    private static final Instant NOW = Instant.parse("2026-06-01T12:00:00Z");
    private static final Instant WINDOW_END = NOW.plus(Duration.ofHours(2));

    @Autowired
    private GameRepository gameRepository;

    @Autowired
    private EntityManager entityManager;

    private Long seriesId;
    private Long leagueId;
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
        seriesId = id(entityManager
                .createNativeQuery("INSERT INTO game_series (group_id, rrule, dtstart, duration_minutes,"
                        + " sport_type, game_defaults) VALUES (:groupId, 'FREQ=WEEKLY;BYDAY=MO',"
                        + " NOW(), 90, 'BASKETBALL', '{}'::jsonb) RETURNING id")
                .setParameter("groupId", groupId));
        orgId = id(entityManager
                .createNativeQuery("INSERT INTO organization (slug, name, created_by_id) "
                        + "VALUES ('game-repo-org', 'Org', :userId) RETURNING id")
                .setParameter("userId", USER_ID));
        leagueId = insertLeague("game-repo-league");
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
        void theListAboveNamesEverySport() {
            assertThat(theSettingsOfEverySport().map(row -> row.get()[0]))
                    .containsExactlyInAnyOrder((Object[]) GameMetadataEntity.class.getPermittedSubclasses());
        }
    }

    @Nested
    class StartingInWindow {

        @Test
        void seriesGames_lowerBoundExclusive_upperBoundInclusive_scheduledOnly() {
            Long atUpperBound = insertSeriesGame(WINDOW_END, "SCHEDULED");
            insertSeriesGame(NOW, "SCHEDULED");
            insertSeriesGame(WINDOW_END.plusSeconds(1), "SCHEDULED");
            insertSeriesGame(NOW.plus(Duration.ofHours(1)), "CANCELLED");
            insertLeagueGame(NOW.plus(Duration.ofHours(1)), "SCHEDULED");

            assertThat(
                            gameRepository
                                    .findBySourceSeriesIdIsNotNullAndGameStatusAndStartDateGreaterThanAndStartDateLessThanEqual(
                                            GameStatus.SCHEDULED, NOW, WINDOW_END))
                    .extracting(Game::getId)
                    .containsExactly(atUpperBound);
        }

        @Test
        void leagueGames_onlyGamesWithALeague() {
            Long leagueGame = insertLeagueGame(NOW.plus(Duration.ofHours(1)), "SCHEDULED");
            insertSeriesGame(NOW.plus(Duration.ofHours(1)), "SCHEDULED");
            insertLeagueGame(NOW.plus(Duration.ofHours(1)), "IN_PROGRESS");

            assertThat(
                            gameRepository
                                    .findByLeagueIdIsNotNullAndGameStatusAndStartDateGreaterThanAndStartDateLessThanEqual(
                                            GameStatus.SCHEDULED, NOW, WINDOW_END))
                    .extracting(Game::getId)
                    .containsExactly(leagueGame);
        }
    }

    @Nested
    class FeedWindow {

        private final Instant from = NOW.minus(Duration.ofDays(90));
        private final Instant to = NOW.plus(Duration.ofDays(90));

        @Test
        void league_boundsInclusive_orderedByStartThenId_allStatuses_otherLeagueExcluded() {
            Long nowFirstId = insertLeagueGame(NOW, "CANCELLED");
            Long atTo = insertLeagueGame(to, "SCHEDULED");
            Long atFrom = insertLeagueGame(from, "FINALIZED");
            Long nowSecondId = insertLeagueGame(NOW, "SCHEDULED");
            insertLeagueGame(from.minusSeconds(1), "SCHEDULED");
            insertLeagueGame(to.plusSeconds(1), "SCHEDULED");
            Long otherLeague = insertLeague("game-repo-other");
            insertGame("league_id", otherLeague, NOW, "SCHEDULED");

            assertThat(gameRepository.findWithLocationByLeagueIdAndStartDateBetweenOrderByStartDateAscIdAsc(
                            leagueId, from, to))
                    .extracting(Game::getId)
                    .containsExactly(atFrom, nowFirstId, nowSecondId, atTo);
        }

        @Test
        void group_boundsInclusive_otherGroupExcluded() {
            Long atFrom = insertGame("group_id", groupId, from, "SCHEDULED");
            Long atTo = insertGame("group_id", groupId, to, "CANCELLED");
            insertGame("group_id", groupId, to.plusSeconds(1), "SCHEDULED");
            Long otherGroup = insertGroup("game-repo-other");
            insertGame("group_id", otherGroup, NOW, "SCHEDULED");
            insertLeagueGame(NOW, "SCHEDULED");

            assertThat(gameRepository.findWithLocationByGroupIdAndStartDateBetweenOrderByStartDateAscIdAsc(
                            groupId, from, to))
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

            assertThat(gameRepository.findIdsByGroupIdAndGameStatusAndStartDateAfter(
                            groupId, GameStatus.SCHEDULED, NOW))
                    .containsExactly(gameB, gameA);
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
                    .createNativeQuery("INSERT INTO game (sport_type, game_status, start_date)"
                            + " VALUES ('BASKETBALL', 'SCHEDULED', :startDate) RETURNING id")
                    .setParameter("startDate", Timestamp.from(NOW)));

            List<GameParentRow> rows = gameRepository.findParentsByIdIn(
                    List.of(leagueGame, seriesGame, groupGame, parentlessGame, 999_999L));

            assertThat(rows)
                    .extracting(GameParentRow::getId, GameParentRow::getLeagueId, GameParentRow::getGroupId)
                    .containsExactlyInAnyOrder(
                            tuple(leagueGame, leagueId, null),
                            tuple(seriesGame, null, null),
                            tuple(groupGame, null, groupId),
                            tuple(parentlessGame, null, null));
        }
    }

    @Nested
    class AuthRowLookup {

        @Test
        void findAuthRowsByIdIn_returnsStatusVisibilityAndParents() {
            Long leagueGame = insertLeagueGame(NOW, "SCHEDULED");
            Long groupGame = insertGame("group_id", groupId, NOW, "COMPLETE");
            entityManager
                    .createNativeQuery("UPDATE game SET visibility = 'PRIVATE' WHERE id = :id")
                    .setParameter("id", groupGame)
                    .executeUpdate();

            List<GameAuthRow> rows = gameRepository.findAuthRowsByIdIn(List.of(leagueGame, groupGame, 999_999L));

            assertThat(rows)
                    .extracting(
                            GameAuthRow::getId,
                            GameAuthRow::getGameStatus,
                            GameAuthRow::getVisibility,
                            GameAuthRow::getLeagueId,
                            GameAuthRow::getGroupId)
                    .containsExactlyInAnyOrder(
                            tuple(leagueGame, GameStatus.SCHEDULED, GameVisibility.PUBLIC, leagueId, null),
                            tuple(groupGame, GameStatus.COMPLETE, GameVisibility.PRIVATE, null, groupId));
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
        void managedEntityWithAChangedToken_flushDoesNotWriteIt() {
            Long gameId = insertRecordedGame(USER_ID, "LOGGED", REQUEST_ID, NOW);
            String before = shareTokenColumn(gameId);
            Game game = gameRepository.findById(gameId).orElseThrow();

            game.setShareToken(ShareTokens.newToken());
            entityManager.flush();

            String after = shareTokenColumn(gameId);
            assertThat(before).isNotNull();
            assertThat(after.equals(before)).isTrue();
        }

        @Test
        void rotateShareToken_changesOnlyThatRow_andPassesTheFormatCheck() {
            Long rotated = insertRecordedGame(USER_ID, "LOGGED", REQUEST_ID, NOW);
            Long untouched = insertRecordedGame(USER_ID, "LOGGED", UUID.randomUUID(), NOW);
            String untouchedBefore = shareTokenColumn(untouched);
            String newToken = ShareTokens.newToken();

            gameRepository.rotateShareToken(rotated, newToken);

            assertThat(shareTokenColumn(rotated).equals(newToken)).isTrue();
            assertThat(shareTokenColumn(untouched).equals(untouchedBefore)).isTrue();
        }

        @Test
        void rotateShareToken_thenAnotherFieldOnTheManagedGame_flushKeepsTheRotatedToken() {
            Long gameId = insertRecordedGame(USER_ID, "LOGGED", REQUEST_ID, NOW);
            Game game = gameRepository.findById(gameId).orElseThrow();
            String newToken = ShareTokens.newToken();

            gameRepository.rotateShareToken(gameId, newToken);
            game.setDescription("Rematch");
            entityManager.flush();

            assertThat(entityManager.contains(game)).isTrue();
            assertThat(newToken.equals(game.getShareToken())).isFalse();
            assertThat(shareTokenColumn(gameId).equals(newToken)).isTrue();
            assertThat(entityManager
                            .createNativeQuery("SELECT description FROM game WHERE id = :id")
                            .setParameter("id", gameId)
                            .getSingleResult())
                    .isEqualTo("Rematch");
        }

        @Test
        void findPublicShareTokenRowsByIdIn_privateGameInTheDatabase_yieldsNoRow() {
            Long publicGame = insertRecordedGame(USER_ID, "LOGGED", REQUEST_ID, NOW);
            entityManager
                    .createNativeQuery("UPDATE game SET visibility = 'PUBLIC' WHERE id = :id")
                    .setParameter("id", publicGame)
                    .executeUpdate();
            Long privateGame = insertRecordedGame(USER_ID, "LOGGED", UUID.randomUUID(), NOW);
            Long plannedGame = insertRecordedGame(USER_ID, "PLANNED", UUID.randomUUID(), NOW);

            List<GameShareTokenRow> rows =
                    gameRepository.findPublicShareTokenRowsByIdIn(List.of(publicGame, privateGame, plannedGame));

            assertThat(rows).extracting(GameShareTokenRow::getId).containsExactly(publicGame);
            assertThat(rows.getFirst().getShareToken().equals(shareTokenColumn(publicGame)))
                    .isTrue();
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
                            + " record_request_id, share_token) VALUES ('TENNIS', 'COMPLETE', :startDate, 'PRIVATE',"
                            + " 'SELF_REPORT', :origin, :recordedAt, :recorderId, :requestId, :shareToken)"
                            + " RETURNING id")
                    .setParameter("startDate", Timestamp.from(NOW.minus(Duration.ofDays(1))))
                    .setParameter("origin", origin)
                    .setParameter("recordedAt", Timestamp.from(recordedAt))
                    .setParameter("recorderId", recorderId)
                    .setParameter("requestId", requestId)
                    .setParameter("shareToken", "LOGGED".equals(origin) ? ShareTokens.newToken() : null));
        }
    }

    @Nested
    class Membership {

        private static final Long OTHER_USER_ID = 12L;

        @BeforeEach
        void insertOtherUser() {
            entityManager
                    .createNativeQuery(
                            "INSERT INTO playground_user (id, keycloak_sub, username, first_name, last_name, locale) "
                                    + "VALUES (:id, 'game-repo-member-sub', 'gamerepomember', 'Other', 'User', 'en')")
                    .setParameter("id", OTHER_USER_ID)
                    .executeUpdate();
        }

        @Test
        void findMemberGameIds_ownerEditorTeamMemberAndSinglesPlayer_onlyThoseIds() {
            Long owned = plainGame();
            addMember(owned, USER_ID, "OWNER");
            Long edited = plainGame();
            addMember(edited, OTHER_USER_ID, "OWNER");
            addMember(edited, USER_ID, "EDITOR");
            Long onATeam = plainGame();
            addTeamMember(onATeam, USER_ID);
            Long singles = plainGame();
            addSinglesPlayer(singles, USER_ID);
            Long everyRole = plainGame();
            addMember(everyRole, USER_ID, "OWNER");
            addTeamMember(everyRole, USER_ID);
            addSinglesPlayer(everyRole, USER_ID);
            Long someoneElses = plainGame();
            addMember(someoneElses, OTHER_USER_ID, "OWNER");
            addTeamMember(someoneElses, OTHER_USER_ID);
            addSinglesPlayer(someoneElses, OTHER_USER_ID);
            Long notAsked = plainGame();
            addMember(notAsked, USER_ID, "OWNER");

            List<Long> ids = gameRepository.findMemberGameIds(
                    List.of(owned, edited, onATeam, singles, everyRole, someoneElses), USER_ID);

            assertThat(ids).containsExactlyInAnyOrder(owned, edited, onATeam, singles, everyRole);
        }

        private Long plainGame() {
            return id(entityManager
                    .createNativeQuery("INSERT INTO game (sport_type, game_status, start_date)"
                            + " VALUES ('BASKETBALL', 'SCHEDULED', :startDate) RETURNING id")
                    .setParameter("startDate", Timestamp.from(NOW)));
        }

        private void addMember(Long gameId, Long userId, String role) {
            entityManager
                    .createNativeQuery(
                            "INSERT INTO game_member (game_id, user_id, role) VALUES (:gameId, :userId, :role)")
                    .setParameter("gameId", gameId)
                    .setParameter("userId", userId)
                    .setParameter("role", role)
                    .executeUpdate();
        }

        private void addTeamMember(Long gameId, Long userId) {
            Long teamId = id(entityManager
                    .createNativeQuery(
                            "INSERT INTO team_instance (game_id, name) VALUES (:gameId, 'Team') RETURNING id")
                    .setParameter("gameId", gameId));
            entityManager
                    .createNativeQuery("INSERT INTO team_instance_members (team_instance_id, user_id)"
                            + " VALUES (:teamId, :userId)")
                    .setParameter("teamId", teamId)
                    .setParameter("userId", userId)
                    .executeUpdate();
        }

        private void addSinglesPlayer(Long gameId, Long userId) {
            entityManager
                    .createNativeQuery(
                            "INSERT INTO individual_participant (game_id, user_id) VALUES (:gameId, :userId)")
                    .setParameter("gameId", gameId)
                    .setParameter("userId", userId)
                    .executeUpdate();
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
                .createNativeQuery("INSERT INTO game (id, sport_type, game_status, start_date, " + ownerColumn + ")"
                        + " VALUES (:id, 'BASKETBALL', :status, :startDate, :ownerId) RETURNING id")
                .setParameter("id", id)
                .setParameter("status", status)
                .setParameter("startDate", Timestamp.from(startDate))
                .setParameter("ownerId", ownerId));
    }

    private Long insertLeague(String slug) {
        return id(entityManager
                .createNativeQuery(
                        "INSERT INTO league (organization_id, slug, name, sport_type, timezone, created_by_id) "
                                + "VALUES (:orgId, :slug, 'League', 'BASKETBALL', 'UTC', :userId) RETURNING id")
                .setParameter("orgId", orgId)
                .setParameter("slug", slug)
                .setParameter("userId", USER_ID));
    }

    private Long insertGroup(String slug) {
        Long chatRoomId = id(entityManager
                .createNativeQuery("INSERT INTO chat_room (name, room_type) VALUES (:name, 'GROUP') RETURNING id")
                .setParameter("name", slug));
        return id(entityManager
                .createNativeQuery("INSERT INTO casual_group (slug, name, timezone, chat_room_id, created_by_id) "
                        + "VALUES (:slug, 'Group', 'UTC', :chatRoomId, :userId) RETURNING id")
                .setParameter("slug", slug)
                .setParameter("chatRoomId", chatRoomId)
                .setParameter("userId", USER_ID));
    }

    private Long insertSeriesGame(Instant startDate, String status) {
        return id(entityManager
                .createNativeQuery("INSERT INTO game (sport_type, game_status, start_date, source_series_id,"
                        + " source_occurrence_date) VALUES ('BASKETBALL', :status, :startDate, :seriesId,"
                        + " DATE '2026-01-01' + " + occurrenceDay++ + ") RETURNING id")
                .setParameter("status", status)
                .setParameter("startDate", Timestamp.from(startDate))
                .setParameter("seriesId", seriesId));
    }

    private Long insertLeagueGame(Instant startDate, String status) {
        return insertGame("league_id", leagueId, startDate, status);
    }

    private static Long id(Query query) {
        return ((Number) query.getSingleResult()).longValue();
    }
}
