package com.wilton.playground.core.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.core.domain.GameReminderKind;
import com.wilton.playground.core.domain.GameReminderSentId;
import jakarta.persistence.EntityManager;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class GameReminderSentRepositoryTest extends AbstractDataJpaTest {

    private static final Instant NOW = Instant.parse("2026-06-01T12:00:00Z");
    private static final Instant IN_THREE_DAYS = NOW.plus(Duration.ofDays(3));
    private static final Instant TOMORROW = NOW.plus(Duration.ofDays(1));

    @Autowired
    private GameReminderSentRepository repository;

    @Autowired
    private EntityManager entityManager;

    @Test
    void aKindIsClaimedOnceForAGame_andAgainAfterItsMarksWereDeleted() {
        Long gameId = insertGame(TOMORROW, "SCHEDULED");
        Long otherGameId = insertGame(TOMORROW, "SCHEDULED");

        assertThat(repository.claim(gameId, "QUESTION")).isEqualTo(1);
        assertThat(repository.claim(gameId, "QUESTION")).isZero();
        assertThat(repository.claim(gameId, "DAY_BEFORE")).isEqualTo(1);
        assertThat(repository.claim(otherGameId, "QUESTION")).isEqualTo(1);

        repository.deleteByGameId(gameId);
        assertThat(repository.claim(gameId, "QUESTION")).isEqualTo(1);
        assertThat(repository.findById(new GameReminderSentId(gameId, GameReminderKind.DAY_BEFORE)))
                .isEmpty();
        assertThat(repository.findById(new GameReminderSentId(otherGameId, GameReminderKind.QUESTION)))
                .isPresent();
    }

    @Test
    void aGameIsDue_fromEachLineUntilItsStart_untilThatKindIsMarked() {
        Long atTheFirstLine = insertGame(IN_THREE_DAYS, "SCHEDULED");
        insertGame(IN_THREE_DAYS.plusSeconds(1), "SCHEDULED");
        insertGame(NOW, "SCHEDULED");
        insertGame(TOMORROW, "CANCELLED");
        insertGame(TOMORROW, "IN_PROGRESS");
        Long asked = insertGame(TOMORROW, "SCHEDULED");
        Long askedBeforeTheSecondLine = insertGame(TOMORROW.plusSeconds(1), "SCHEDULED");
        Long askedAndReminded = insertGame(TOMORROW, "SCHEDULED");
        for (Long gameId : List.of(asked, askedBeforeTheSecondLine, askedAndReminded)) {
            repository.claim(gameId, "QUESTION");
        }
        repository.claim(askedAndReminded, "DAY_BEFORE");

        assertThat(repository.findDueGameIds(NOW, IN_THREE_DAYS, TOMORROW)).containsExactly(asked, atTheFirstLine);
    }

    private Long insertGame(Instant start, String status) {
        return ((Number) entityManager
                        .createNativeQuery("INSERT INTO game (sport_type, game_status, start_date, time_zone) "
                                + "VALUES ('BASKETBALL', :status, :start, 'UTC') RETURNING id")
                        .setParameter("status", status)
                        .setParameter("start", start)
                        .getSingleResult())
                .longValue();
    }
}
