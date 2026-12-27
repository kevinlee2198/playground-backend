package com.wilton.playground.league.casual.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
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

class GameSeriesRepositoryTest extends AbstractDataJpaTest {

    private static final Long CREATOR_ID = 10L;

    @Autowired
    private GameSeriesRepository gameSeriesRepository;

    @Autowired
    private EntityManager entityManager;

    private Long groupId;

    @BeforeEach
    void setUp() {
        insertUser(CREATOR_ID);
        Long chatRoomId = insertChatRoom("series-test-room");
        groupId = insertCasualGroup(chatRoomId, CREATOR_ID, "series-test-group");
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
    class FindByGroupIdOrderByIdAsc {

        @Test
        void returnsTheGroupsSeriesOfEveryStatus_inAscendingIdOrder() {
            GameSeries ended = buildSeries();
            ended.setStatus(GameSeriesStatus.ENDED);
            gameSeriesRepository.save(ended);
            GameSeries active = gameSeriesRepository.save(buildSeries());
            GameSeries ofAnotherGroup = buildSeries();
            ofAnotherGroup.setGroupId(
                    insertCasualGroup(insertChatRoom("other-series-room"), CREATOR_ID, "other-series-group"));
            gameSeriesRepository.save(ofAnotherGroup);
            entityManager.flush();
            entityManager.clear();

            assertThat(gameSeriesRepository.findByGroupIdOrderByIdAsc(groupId))
                    .extracting(GameSeries::getId)
                    .containsExactly(ended.getId(), active.getId());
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
            Long otherGroupId = insertCasualGroup(insertChatRoom("series-test-room-2"), CREATOR_ID, "series-group-2");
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

    private Long insertChatRoom(String name) {
        return ((Number) entityManager
                        .createNativeQuery(
                                "INSERT INTO chat_room (name, room_type, last_message_date) VALUES (:name, 'GROUP', now()) RETURNING id")
                        .setParameter("name", name)
                        .getSingleResult())
                .longValue();
    }

    private Long insertCasualGroup(Long chatRoomId, Long createdById, String slug) {
        return ((Number) entityManager
                        .createNativeQuery(
                                "INSERT INTO casual_group (slug, name, timezone, chat_room_id, created_by_id) "
                                        + "VALUES (:slug, :name, 'America/Los_Angeles', :chatRoomId, :createdById) RETURNING id")
                        .setParameter("slug", slug)
                        .setParameter("name", "Series Test Group")
                        .setParameter("chatRoomId", chatRoomId)
                        .setParameter("createdById", createdById)
                        .getSingleResult())
                .longValue();
    }
}
