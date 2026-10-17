package com.wilton.playground.core.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.domain.Game;
import jakarta.persistence.EntityManager;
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
        Long chatRoomId = id("INSERT INTO chat_room (name, room_type) VALUES ('game-repo', 'GROUP') RETURNING id");
        Long groupId = ((Number) entityManager
                        .createNativeQuery(
                                "INSERT INTO casual_group (slug, name, timezone, chat_room_id, created_by_id) "
                                        + "VALUES ('game-repo', 'Group', 'UTC', :chatRoomId, :userId) RETURNING id")
                        .setParameter("chatRoomId", chatRoomId)
                        .setParameter("userId", USER_ID)
                        .getSingleResult())
                .longValue();
        seriesId = ((Number) entityManager
                        .createNativeQuery("INSERT INTO game_series (group_id, rrule, dtstart, duration_minutes,"
                                + " sport_type, game_defaults) VALUES (:groupId, 'FREQ=WEEKLY;BYDAY=MO',"
                                + " NOW(), 90, 'BASKETBALL', '{}'::jsonb) RETURNING id")
                        .setParameter("groupId", groupId)
                        .getSingleResult())
                .longValue();
        Long orgId = ((Number) entityManager
                        .createNativeQuery("INSERT INTO organization (slug, name, created_by_id) "
                                + "VALUES ('game-repo-org', 'Org', :userId) RETURNING id")
                        .setParameter("userId", USER_ID)
                        .getSingleResult())
                .longValue();
        leagueId = ((Number) entityManager
                        .createNativeQuery(
                                "INSERT INTO league (organization_id, slug, name, sport_type, timezone, created_by_id) "
                                        + "VALUES (:orgId, 'game-repo-league', 'League', 'BASKETBALL', 'UTC', :userId)"
                                        + " RETURNING id")
                        .setParameter("orgId", orgId)
                        .setParameter("userId", USER_ID)
                        .getSingleResult())
                .longValue();
    }

    @Nested
    class StartingInWindow {

        @Test
        void seriesGames_lowerBoundExclusive_upperBoundInclusive_scheduledOnly() {
            Long atUpperBound = insertGame(WINDOW_END, "SCHEDULED", "source_series_id", seriesId);
            insertGame(NOW, "SCHEDULED", "source_series_id", seriesId);
            insertGame(WINDOW_END.plusSeconds(1), "SCHEDULED", "source_series_id", seriesId);
            insertGame(NOW.plus(Duration.ofHours(1)), "CANCELLED", "source_series_id", seriesId);
            insertGame(NOW.plus(Duration.ofHours(1)), "SCHEDULED", "league_id", leagueId);

            assertThat(
                            gameRepository
                                    .findBySourceSeriesIdIsNotNullAndGameStatusAndStartDateGreaterThanAndStartDateLessThanEqual(
                                            GameStatus.SCHEDULED, NOW, WINDOW_END))
                    .extracting(Game::getId)
                    .containsExactly(atUpperBound);
        }

        @Test
        void leagueGames_onlyGamesWithALeague() {
            Long leagueGame = insertGame(NOW.plus(Duration.ofHours(1)), "SCHEDULED", "league_id", leagueId);
            insertGame(NOW.plus(Duration.ofHours(1)), "SCHEDULED", "source_series_id", seriesId);
            insertGame(NOW.plus(Duration.ofHours(1)), "IN_PROGRESS", "league_id", leagueId);

            assertThat(
                            gameRepository
                                    .findByLeagueIdIsNotNullAndGameStatusAndStartDateGreaterThanAndStartDateLessThanEqual(
                                            GameStatus.SCHEDULED, NOW, WINDOW_END))
                    .extracting(Game::getId)
                    .containsExactly(leagueGame);
        }
    }

    private Long insertGame(Instant startDate, String status, String ownerColumn, Long ownerId) {
        String sourceDate = "source_series_id".equals(ownerColumn) ? ", source_occurrence_date" : "";
        String sourceDateValue =
                "source_series_id".equals(ownerColumn) ? ", DATE '2026-01-01' + " + occurrenceDay++ : "";
        return ((Number) entityManager
                        .createNativeQuery("INSERT INTO game (sport_type, game_status, start_date, " + ownerColumn
                                + sourceDate + ") VALUES ('BASKETBALL', :status, :startDate, :ownerId"
                                + sourceDateValue + ") RETURNING id")
                        .setParameter("status", status)
                        .setParameter("startDate", Timestamp.from(startDate))
                        .setParameter("ownerId", ownerId)
                        .getSingleResult())
                .longValue();
    }

    private Long id(String sql) {
        return ((Number) entityManager.createNativeQuery(sql).getSingleResult()).longValue();
    }
}
