package com.wilton.playground.league.casual.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.sport.BasketballFormat;
import com.wilton.playground.core.service.dto.sport.BasketballGameMetadataRequest;
import com.wilton.playground.league.casual.domain.GameSeries;
import com.wilton.playground.notification.domain.NotificationTemplate;
import jakarta.persistence.EntityManager;
import java.time.LocalDate;
import java.time.LocalDateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class OccurrenceNotificationSentRepositoryTest extends AbstractDataJpaTest {

    private static final Long CREATOR_ID = 10L;
    private static final LocalDate DATE = LocalDate.of(2026, 5, 4);
    private static final String UPCOMING = NotificationTemplate.GAME_SERIES_OCCURRENCE_UPCOMING.name();
    private static final String REMINDER = NotificationTemplate.GAME_SERIES_OCCURRENCE_REMINDER.name();

    @Autowired
    private OccurrenceNotificationSentRepository repository;

    @Autowired
    private GameSeriesRepository gameSeriesRepository;

    @Autowired
    private EntityManager entityManager;

    private Long seriesId;

    @BeforeEach
    void setUp() {
        entityManager
                .createNativeQuery(
                        "INSERT INTO playground_user (id, keycloak_sub, username, first_name, last_name, locale) "
                                + "VALUES (:id, 'claim-sub', 'claimuser', 'Test', 'User', 'en')")
                .setParameter("id", CREATOR_ID)
                .executeUpdate();
        Long chatRoomId = ((Number) entityManager
                        .createNativeQuery(
                                "INSERT INTO chat_room (name, room_type, last_message_date) VALUES ('claim-room', 'GROUP', now()) RETURNING id")
                        .getSingleResult())
                .longValue();
        Long groupId = ((Number) entityManager
                        .createNativeQuery(
                                "INSERT INTO casual_group (slug, name, timezone, chat_room_id, created_by_id) "
                                        + "VALUES ('claim-group', 'Claim Group', 'UTC', :chatRoomId, :createdById) RETURNING id")
                        .setParameter("chatRoomId", chatRoomId)
                        .setParameter("createdById", CREATOR_ID)
                        .getSingleResult())
                .longValue();

        GameSeries series = new GameSeries();
        series.setGroupId(groupId);
        series.setRrule("FREQ=WEEKLY;BYDAY=MO");
        series.setDtstart(LocalDateTime.parse("2026-04-20T18:00"));
        series.setDurationMinutes(90);
        series.setSportType(SportType.BASKETBALL);
        series.setGameDefaults(new BasketballGameMetadataRequest(BasketballFormat.FIVE_ON_FIVE, 4));
        seriesId = gameSeriesRepository.save(series).getId();
        entityManager.flush();
        entityManager.clear();
    }

    @Nested
    class Claim {

        @Test
        void firstClaim_returnsOne_secondReturnsZero() {
            assertThat(repository.claim(seriesId, DATE, REMINDER)).isEqualTo(1);
            assertThat(repository.claim(seriesId, DATE, REMINDER)).isZero();
            assertThat(repository.count()).isEqualTo(1);
        }

        @Test
        void otherTemplateOrDate_claimsIndependently() {
            assertThat(repository.claim(seriesId, DATE, REMINDER)).isEqualTo(1);
            assertThat(repository.claim(seriesId, DATE, UPCOMING)).isEqualTo(1);
            assertThat(repository.claim(seriesId, DATE.plusWeeks(1), REMINDER)).isEqualTo(1);
            assertThat(repository.count()).isEqualTo(3);
        }

        @Test
        void claimedRow_readsBackAsEntity() {
            repository.claim(seriesId, DATE, UPCOMING);
            entityManager.clear();

            assertThat(repository.findAll()).singleElement().satisfies(sent -> {
                assertThat(sent.getSeriesId()).isEqualTo(seriesId);
                assertThat(sent.getLocalOccurrenceDate()).isEqualTo(DATE);
                assertThat(sent.getTemplate()).isEqualTo(NotificationTemplate.GAME_SERIES_OCCURRENCE_UPCOMING);
                assertThat(sent.getSentAt()).isNotNull();
            });
        }
    }
}
