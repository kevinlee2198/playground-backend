package com.wilton.playground.league.casual.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.common.repository.CommunityRows;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.sport.BasketballFormat;
import com.wilton.playground.core.service.dto.sport.BasketballGameMetadataRequest;
import com.wilton.playground.league.casual.domain.GameSeries;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.TimeZone;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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

    @Test
    void theDaysAndTheSkippedDates_areReadBack() {
        GameSeries series = buildSeries();
        series.setDays(new DayOfWeek[] {DayOfWeek.MONDAY, DayOfWeek.THURSDAY});
        series.setSkipDates(new LocalDate[] {LocalDate.of(2026, 5, 1), LocalDate.of(2026, 6, 15)});
        stored(series);

        GameSeries reloaded = gameSeriesRepository.findById(series.getId()).orElseThrow();
        assertThat(reloaded.getDays()).containsExactly(DayOfWeek.MONDAY, DayOfWeek.THURSDAY);
        assertThat(reloaded.getSkipDates()).containsExactly(LocalDate.of(2026, 5, 1), LocalDate.of(2026, 6, 15));
        assertThat(jdbc.queryForObject("SELECT days::text FROM game_series WHERE id = ?", String.class, series.getId()))
                .isEqualTo("{MONDAY,THURSDAY}");
    }

    @Test
    void aSeriesWithoutSkippedDates_hasNone() {
        GameSeries series = stored(buildSeries());

        assertThat(gameSeriesRepository.findById(series.getId()).orElseThrow().getSkipDates())
                .isEmpty();
    }

    @Test
    void theClockTime_isStoredAsTyped_whereverTheServerStands() {
        TimeZone before = TimeZone.getDefault();
        TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"));
        try {
            GameSeries series = buildSeries();
            series.setStartTime(LocalTime.of(2, 30));
            stored(series);

            assertThat(gameSeriesRepository
                            .findById(series.getId())
                            .orElseThrow()
                            .getStartTime())
                    .isEqualTo(LocalTime.of(2, 30));
            assertThat(jdbc.queryForObject(
                            "SELECT start_time::text FROM game_series WHERE id = ?", String.class, series.getId()))
                    .isEqualTo("02:30:00");
        } finally {
            TimeZone.setDefault(before);
        }
    }

    @Test
    void oneRequest_makesOneSeriesInAGroup() {
        GameSeries first = stored(buildSeries());
        GameSeries again = buildSeries();
        again.setRequestId(first.getRequestId());

        assertThat(gameSeriesRepository.findByGroupIdAndRequestId(groupId, first.getRequestId()))
                .hasValueSatisfying(found -> assertThat(found.getId()).isEqualTo(first.getId()));
        assertThatThrownBy(() -> stored(again))
                .isInstanceOf(PersistenceException.class)
                .hasStackTraceContaining("game_series_request_key");
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{Monday}"})
    void aSeriesWithoutDays_orWithADayNobodyKnows_isRefusedByTheDatabase(String days) {
        GameSeries series = stored(buildSeries());

        assertThatThrownBy(
                        () -> jdbc.update("UPDATE game_series SET days = ?::text[] WHERE id = ?", days, series.getId()))
                .hasStackTraceContaining("game_series_days");
    }

    @Test
    void theRunningSeries_areThoseWithoutALastDay_orWithOneFromTheGivenDayOn() {
        LocalDate day = LocalDate.of(2026, 5, 11);
        GameSeries endless = stored(buildSeries());
        GameSeries endsThatDay = stored(endingOn(day));
        stored(endingOn(day.minusDays(1)));

        assertThat(gameSeriesRepository.findIdsWithoutALastDayBefore(day))
                .containsExactly(endless.getId(), endsThatDay.getId());
    }

    @Test
    void findByGroupIdOrderByIdAsc_returnsThatGroupsSeries_endedOnesToo() {
        GameSeries first = stored(buildSeries());
        GameSeries ended = stored(endingOn(LocalDate.of(2026, 4, 20)));
        GameSeries ofAnotherGroup = buildSeries();
        ofAnotherGroup.setGroupId(new CommunityRows(jdbc).group(CREATOR_ID, "Other Group"));
        stored(ofAnotherGroup);

        assertThat(gameSeriesRepository.findByGroupIdOrderByIdAsc(groupId))
                .extracting(GameSeries::getId)
                .containsExactly(first.getId(), ended.getId());
    }

    @Test
    void findByIdForUpdate_returnsTheSeries() {
        GameSeries series = stored(buildSeries());

        assertThat(gameSeriesRepository.findByIdForUpdate(series.getId()))
                .hasValueSatisfying(locked -> assertThat(locked.getId()).isEqualTo(series.getId()));
    }

    @Nested
    class FindGroupIdById {

        @Test
        void returnsTheGroupIdWithoutManagingTheEntity() {
            GameSeries series = stored(buildSeries());

            assertThat(gameSeriesRepository.findGroupIdById(series.getId())).contains(groupId);
            assertThat(entityManager.contains(series)).isFalse();
        }

        @Test
        void missing_isEmpty() {
            assertThat(gameSeriesRepository.findGroupIdById(-1L)).isEmpty();
        }
    }

    @Test
    void findByIdAndGroupId_returnsTheSeriesOfThatGroupOnly() {
        GameSeries series = stored(buildSeries());
        Long otherGroupId = new CommunityRows(jdbc).group(CREATOR_ID, "Other Group");

        assertThat(gameSeriesRepository.findByIdAndGroupId(series.getId(), groupId))
                .hasValueSatisfying(found -> assertThat(found.getId()).isEqualTo(series.getId()));
        assertThat(gameSeriesRepository.findByIdAndGroupId(series.getId(), otherGroupId))
                .isEmpty();
    }

    private GameSeries stored(GameSeries series) {
        entityManager.persist(series);
        entityManager.flush();
        entityManager.clear();
        return series;
    }

    private GameSeries endingOn(LocalDate lastDay) {
        GameSeries series = buildSeries();
        series.setLastDay(lastDay);
        return series;
    }

    private GameSeries buildSeries() {
        GameSeries series = new GameSeries();
        series.setRequestId(UUID.randomUUID());
        series.setGroupId(groupId);
        series.setEveryWeeks(1);
        series.setDays(new DayOfWeek[] {DayOfWeek.MONDAY});
        series.setFirstDay(LocalDate.of(2026, 4, 20));
        series.setStartTime(LocalTime.of(18, 0));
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
