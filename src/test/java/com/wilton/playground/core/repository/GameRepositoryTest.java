package com.wilton.playground.core.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.domain.Game;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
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

    /** Series games need distinct source dates (game_series_occurrence_uidx). */
    private int occurrenceDay;

    @BeforeEach
    void setUp() {
        entityManager
                .createNativeQuery(
                        "INSERT INTO playground_user (id, keycloak_sub, username, first_name, last_name, locale) "
                                + "VALUES (:id, 'game-repo-sub', 'gamerepo', 'Test', 'User', 'en')")
                .setParameter("id", USER_ID)
                .executeUpdate();
        Long chatRoomId = id(entityManager.createNativeQuery(
                "INSERT INTO chat_room (name, room_type) VALUES ('game-repo', 'GROUP') RETURNING id"));
        Long groupId = id(entityManager
                .createNativeQuery("INSERT INTO casual_group (slug, name, timezone, chat_room_id, created_by_id) "
                        + "VALUES ('game-repo', 'Group', 'UTC', :chatRoomId, :userId) RETURNING id")
                .setParameter("chatRoomId", chatRoomId)
                .setParameter("userId", USER_ID));
        seriesId = id(entityManager
                .createNativeQuery("INSERT INTO game_series (group_id, rrule, dtstart, duration_minutes,"
                        + " sport_type, game_defaults) VALUES (:groupId, 'FREQ=WEEKLY;BYDAY=MO',"
                        + " NOW(), 90, 'BASKETBALL', '{}'::jsonb) RETURNING id")
                .setParameter("groupId", groupId));
        Long orgId = id(entityManager
                .createNativeQuery("INSERT INTO organization (slug, name, created_by_id) "
                        + "VALUES ('game-repo-org', 'Org', :userId) RETURNING id")
                .setParameter("userId", USER_ID));
        leagueId = id(entityManager
                .createNativeQuery(
                        "INSERT INTO league (organization_id, slug, name, sport_type, timezone, created_by_id) "
                                + "VALUES (:orgId, 'game-repo-league', 'League', 'BASKETBALL', 'UTC', :userId)"
                                + " RETURNING id")
                .setParameter("orgId", orgId)
                .setParameter("userId", USER_ID));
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
        return id(entityManager
                .createNativeQuery("INSERT INTO game (sport_type, game_status, start_date, league_id)"
                        + " VALUES ('BASKETBALL', :status, :startDate, :leagueId) RETURNING id")
                .setParameter("status", status)
                .setParameter("startDate", Timestamp.from(startDate))
                .setParameter("leagueId", leagueId));
    }

    private static Long id(Query query) {
        return ((Number) query.getSingleResult()).longValue();
    }
}
