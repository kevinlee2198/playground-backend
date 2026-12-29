package com.wilton.playground.league.casual.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.common.repository.CommunityRows;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.sport.BasketballFormat;
import com.wilton.playground.core.service.dto.sport.BasketballGameMetadataRequest;
import com.wilton.playground.league.casual.domain.GameSeries;
import com.wilton.playground.league.casual.domain.GameSeriesStatus;
import jakarta.persistence.EntityManager;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.TimeZone;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class GameSeriesRepositoryTest extends AbstractDataJpaTest {

    private static final Long CREATOR_ID = 10L;

    @Autowired
    private GameSeriesRepository gameSeriesRepository;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private EntityManager entityManager;

    private Long groupId;

    @BeforeEach
    void setUp() {
        insertUser(CREATOR_ID);
        groupId = new CommunityRows(jdbc).group(CREATOR_ID, "Series Test Group");
        entityManager.flush();
        entityManager.clear();
    }

    @Nested
    class SkipDatesRoundTrip {

        @Test
        void withMultipleSkipDates_persistsAndReloadsArray() {
            GameSeries series = buildSeries();
            series.setSkipDates(new LocalDate[] {LocalDate.of(2026, 5, 1), LocalDate.of(2026, 6, 15)});
            gameSeriesRepository.save(series);

            entityManager.flush();
            entityManager.clear();

            GameSeries reloaded = gameSeriesRepository.findById(series.getId()).orElseThrow();
            assertThat(reloaded.getSkipDates()).containsExactly(LocalDate.of(2026, 5, 1), LocalDate.of(2026, 6, 15));
        }

        @Test
        void withEmptySkipDates_persistsEmptyArray() {
            GameSeries series = buildSeries();
            gameSeriesRepository.save(series);

            entityManager.flush();
            entityManager.clear();

            GameSeries reloaded = gameSeriesRepository.findById(series.getId()).orElseThrow();
            assertThat(reloaded.getSkipDates()).isEmpty();
        }
    }

    @Test
    void clockTimeInAnHourTheServersOwnZoneSkips_isStoredAsTyped() {
        TimeZone before = TimeZone.getDefault();
        TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"));
        try {
            GameSeries series = buildSeries();
            series.setDtstart(LocalDateTime.parse("2027-03-14T02:30"));
            gameSeriesRepository.save(series);
            entityManager.flush();
            entityManager.clear();

            assertThat(gameSeriesRepository
                            .findById(series.getId())
                            .orElseThrow()
                            .getDtstart())
                    .isEqualTo(LocalDateTime.parse("2027-03-14T02:30"));
            assertThat(entityManager
                            .createNativeQuery("SELECT dtstart::text FROM game_series WHERE id = :id")
                            .setParameter("id", series.getId())
                            .getSingleResult())
                    .isEqualTo("2027-03-14 02:30:00");
        } finally {
            TimeZone.setDefault(before);
        }
    }

    @Nested
    class FindByGroupIdAndStatus {

        @Test
        void returnsOnlyMatchingStatus() {
            GameSeries active = gameSeriesRepository.save(buildSeries());
            GameSeries ended = buildSeries();
            ended.setStatus(GameSeriesStatus.ENDED);
            gameSeriesRepository.save(ended);

            entityManager.flush();
            entityManager.clear();

            List<GameSeries> activeResults =
                    gameSeriesRepository.findByGroupIdAndStatus(groupId, GameSeriesStatus.ACTIVE);
            assertThat(activeResults).extracting(GameSeries::getId).containsExactly(active.getId());
        }
    }

    @Nested
    class FindByGroupIdAndStatusOrderByIdAsc {

        @Test
        void locksActiveSeriesInAscendingIdOrder() {
            GameSeries second = gameSeriesRepository.save(buildSeries());
            GameSeries first = gameSeriesRepository.save(buildSeries());
            GameSeries ended = buildSeries();
            ended.setStatus(GameSeriesStatus.ENDED);
            gameSeriesRepository.save(ended);
            entityManager.flush();
            entityManager.clear();

            List<GameSeries> locked =
                    gameSeriesRepository.findByGroupIdAndStatusOrderByIdAsc(groupId, GameSeriesStatus.ACTIVE);

            List<Long> expected =
                    List.of(second.getId(), first.getId()).stream().sorted().toList();
            assertThat(locked).extracting(GameSeries::getId).containsExactlyElementsOf(expected);
        }
    }

    @Nested
    class FindByIdForUpdate {

        @Test
        void returnsEntityWithPessimisticLock() {
            GameSeries series = gameSeriesRepository.save(buildSeries());
            entityManager.flush();
            entityManager.clear();

            Optional<GameSeries> locked = gameSeriesRepository.findByIdForUpdate(series.getId());
            assertThat(locked).isPresent();
            assertThat(locked.get().getId()).isEqualTo(series.getId());
        }
    }

    @Nested
    class FindGroupIdById {

        @Test
        void returnsTheGroupIdWithoutManagingTheEntity() {
            GameSeries series = gameSeriesRepository.save(buildSeries());
            entityManager.flush();
            entityManager.clear();

            assertThat(gameSeriesRepository.findGroupIdById(series.getId())).contains(groupId);
            assertThat(entityManager.contains(series)).isFalse();
        }

        @Test
        void missing_isEmpty() {
            assertThat(gameSeriesRepository.findGroupIdById(-1L)).isEmpty();
        }
    }

    @Nested
    class FindByIdAndGroupId {

        @Test
        void returnsSeriesOfThatGroup() {
            GameSeries series = gameSeriesRepository.save(buildSeries());
            entityManager.flush();
            entityManager.clear();

            assertThat(gameSeriesRepository.findByIdAndGroupId(series.getId(), groupId))
                    .hasValueSatisfying(found -> assertThat(found.getId()).isEqualTo(series.getId()));
        }

        @Test
        void returnsEmptyForAnotherGroupsSeries() {
            Long otherGroupId = new CommunityRows(jdbc).group(CREATOR_ID, "Other Group");
            GameSeries series = buildSeries();
            series.setGroupId(otherGroupId);
            gameSeriesRepository.save(series);
            entityManager.flush();
            entityManager.clear();

            assertThat(gameSeriesRepository.findByIdAndGroupId(series.getId(), groupId))
                    .isEmpty();
        }
    }

    private GameSeries buildSeries() {
        GameSeries series = new GameSeries();
        series.setGroupId(groupId);
        series.setRrule("FREQ=WEEKLY;BYDAY=MO");
        series.setDtstart(LocalDateTime.parse("2026-04-20T18:00"));
        series.setDurationMinutes(90);
        series.setSportType(SportType.BASKETBALL);
        series.setGameDefaults(new BasketballGameMetadataRequest(BasketballFormat.FIVE_ON_FIVE, 4));
        return series;
    }

    private void insertUser(Long id) {
        entityManager
                .createNativeQuery(
                        "INSERT INTO playground_user (id, keycloak_sub, username, first_name, last_name, locale) "
                                + "VALUES (:id, :sub, :username, 'Test', 'User', 'en')")
                .setParameter("id", id)
                .setParameter("sub", "series-sub-" + id)
                .setParameter("username", "seriesuser" + id)
                .executeUpdate();
    }
}
