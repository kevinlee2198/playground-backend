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
                .createNativeQuery("INSERT INTO playground_user (id, username, first_name, last_name, locale) "
                        + "VALUES ('user-test', 'testuser', 'Test', 'User', 'en')")
                .executeUpdate();

        playerId = ((Number) entityManager
                        .createNativeQuery("INSERT INTO player (first_name, last_name, user_id) "
                                + "VALUES ('Test', 'Player', 'user-test') RETURNING id")
                        .getSingleResult())
                .longValue();

        entityManager.flush();
        entityManager.clear();
    }

    @Nested
    class FindUserIdByPlayerId {

        @Test
        void withExistingPlayer_returnsUserId() {
            Optional<String> result = playerRepository.findUserIdByPlayerId(playerId);

            assertThat(result).isPresent();
            assertThat(result.get()).isEqualTo("user-test");
        }

        @Test
        void withNonExistentPlayer_returnsEmpty() {
            Optional<String> result = playerRepository.findUserIdByPlayerId(-1L);

            assertThat(result).isEmpty();
        }
    }

    @Nested
    class FindByPlaygroundUserId {

        @Test
        void withExistingUser_returnsPlayer() {
            Optional<Player> result = playerRepository.findByPlaygroundUserId("user-test");

            assertThat(result).isPresent();
            assertThat(result.get().getId()).isEqualTo(playerId);
            assertThat(result.get().getFirstName()).isEqualTo("Test");
            assertThat(result.get().getLastName()).isEqualTo("Player");
        }

        @Test
        void withNonExistentUser_returnsEmpty() {
            Optional<Player> result = playerRepository.findByPlaygroundUserId("user-does-not-exist");

            assertThat(result).isEmpty();
        }
    }
}
