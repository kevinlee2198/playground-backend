package com.wilton.playground.core.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.core.domain.Player;
import jakarta.persistence.EntityManager;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class PlayerRepositoryTest extends AbstractDataJpaTest {

    @Autowired
    private PlayerRepository playerRepository;

    @Autowired
    private EntityManager entityManager;

    private Long playerId;

    @BeforeEach
    void setUp() {
        entityManager
                .createNativeQuery(
                        "INSERT INTO playground_user (id, keycloak_sub, username, first_name, last_name, locale) "
                                + "VALUES (1, 'test-sub-1', 'testuser', 'Test', 'User', 'en')")
                .executeUpdate();

        playerId = ((Number) entityManager
                        .createNativeQuery("INSERT INTO player (user_id) VALUES (1) RETURNING id")
                        .getSingleResult())
                .longValue();

        entityManager.flush();
        entityManager.clear();
    }

    @Nested
    class FindUserIdByPlayerId {

        @Test
        void withExistingPlayer_returnsUserId() {
            Optional<Long> result = playerRepository.findUserIdByPlayerId(playerId);

            assertThat(result).isPresent();
            assertThat(result.get()).isEqualTo(1L);
        }

        @Test
        void withNonExistentPlayer_returnsEmpty() {
            Optional<Long> result = playerRepository.findUserIdByPlayerId(-1L);

            assertThat(result).isEmpty();
        }
    }

    @Nested
    class FindByPlaygroundUserId {

        @Test
        void withExistingUser_returnsPlayer() {
            Optional<Player> result = playerRepository.findByPlaygroundUserId(1L);

            assertThat(result).isPresent();
            assertThat(result.get().getId()).isEqualTo(playerId);
        }

        @Test
        void withNonExistentUser_returnsEmpty() {
            Optional<Player> result = playerRepository.findByPlaygroundUserId(-1L);

            assertThat(result).isEmpty();
        }
    }
}
