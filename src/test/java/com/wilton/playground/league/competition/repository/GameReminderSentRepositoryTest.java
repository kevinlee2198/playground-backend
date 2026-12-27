package com.wilton.playground.league.competition.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class GameReminderSentRepositoryTest extends AbstractDataJpaTest {

    @Autowired
    private GameReminderSentRepository repository;

    @Autowired
    private EntityManager entityManager;

    private Long gameId;

    @BeforeEach
    void setUp() {
        gameId = insertGame();
    }

    @Nested
    class Claim {

        @Test
        void firstClaim_returnsOne_secondReturnsZero() {
            assertThat(repository.claim(gameId)).isEqualTo(1);
            assertThat(repository.claim(gameId)).isZero();
            assertThat(repository.findById(gameId)).isPresent();
        }

        @Test
        void otherGame_claimsIndependently() {
            Long otherGameId = insertGame();

            assertThat(repository.claim(gameId)).isEqualTo(1);
            assertThat(repository.claim(otherGameId)).isEqualTo(1);
        }
    }

    private Long insertGame() {
        return ((Number) entityManager
                        .createNativeQuery("INSERT INTO game (sport_type, game_status, start_date, time_zone) "
                                + "VALUES ('BASKETBALL', 'SCHEDULED', NOW(), 'UTC') RETURNING id")
                        .getSingleResult())
                .longValue();
    }
}
