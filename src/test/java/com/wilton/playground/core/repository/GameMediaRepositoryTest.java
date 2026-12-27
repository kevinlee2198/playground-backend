package com.wilton.playground.core.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.core.domain.GameMedia;
import com.wilton.playground.core.domain.MediaSource;
import com.wilton.playground.core.domain.MediaType;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceException;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class GameMediaRepositoryTest extends AbstractDataJpaTest {

    @Autowired
    private GameMediaRepository gameMediaRepository;

    @Autowired
    private EntityManager entityManager;

    private Long gameId;
    private Long game2Id;

    @BeforeEach
    void setUp() {
        insertUser(1L, "alice", "Alice", "Smith");
        insertUser(2L, "bob", "Bob", "Jones");

        gameId = insertGame();
        game2Id = insertGame();

        entityManager.flush();
        entityManager.clear();
    }

    @Nested
    class DerivedQueries {

        @Test
        void findByUrlAndGame_Id_whenExists_returnsEntity() {
            insertGameMedia(gameId, 1L, MediaType.VIDEO, MediaSource.YOUTUBE, "https://youtube.com/watch?v=abc123");
            entityManager.flush();
            entityManager.clear();

            Optional<GameMedia> result =
                    gameMediaRepository.findByUrlAndGame_Id("https://youtube.com/watch?v=abc123", gameId);

            assertThat(result).isPresent();
            assertThat(result.get().getUrl()).isEqualTo("https://youtube.com/watch?v=abc123");
            assertThat(result.get().getGame().getId()).isEqualTo(gameId);
        }

        @Test
        void findByUrlAndGame_Id_whenNotExists_returnsEmpty() {
            Optional<GameMedia> result =
                    gameMediaRepository.findByUrlAndGame_Id("https://youtube.com/watch?v=nonexistent", gameId);

            assertThat(result).isEmpty();
        }
    }

    @Nested
    class UniqueConstraints {

        @Test
        void game_media_url_game_uniq_onDuplicateUrlAndGame_throwsDataIntegrityViolationException() {
            insertGameMedia(gameId, 1L, MediaType.VIDEO, MediaSource.YOUTUBE, "https://youtube.com/watch?v=duplicate");
            entityManager.flush();
            entityManager.clear();

            assertThatThrownBy(() -> {
                        insertGameMedia(
                                gameId,
                                2L,
                                MediaType.VIDEO,
                                MediaSource.YOUTUBE,
                                "https://youtube.com/watch?v=duplicate");
                        entityManager.flush();
                    })
                    .isInstanceOf(PersistenceException.class)
                    .hasMessageContaining("game_media_url_game_uniq");
        }

        @Test
        void sameUrlInDifferentGames_isAllowed() {
            insertGameMedia(gameId, 1L, MediaType.VIDEO, MediaSource.YOUTUBE, "https://youtube.com/watch?v=shared");
            insertGameMedia(game2Id, 1L, MediaType.VIDEO, MediaSource.YOUTUBE, "https://youtube.com/watch?v=shared");

            entityManager.flush();
            entityManager.clear();

            Optional<GameMedia> inGame1 =
                    gameMediaRepository.findByUrlAndGame_Id("https://youtube.com/watch?v=shared", gameId);
            Optional<GameMedia> inGame2 =
                    gameMediaRepository.findByUrlAndGame_Id("https://youtube.com/watch?v=shared", game2Id);

            assertThat(inGame1).isPresent();
            assertThat(inGame2).isPresent();
            assertThat(inGame1.get().getId()).isNotEqualTo(inGame2.get().getId());
        }
    }

    private void insertUser(Long id, String username, String firstName, String lastName) {
        entityManager
                .createNativeQuery(
                        "INSERT INTO playground_user (id, keycloak_sub, username, first_name, last_name, locale) "
                                + "VALUES (:id, :keycloakSub, :username, :firstName, :lastName, 'en')")
                .setParameter("id", id)
                .setParameter("keycloakSub", "test-sub-" + id)
                .setParameter("username", username)
                .setParameter("firstName", firstName)
                .setParameter("lastName", lastName)
                .executeUpdate();
    }

    private long insertGame() {
        return ((Number) entityManager
                        .createNativeQuery("INSERT INTO game (sport_type, game_status, start_date, time_zone) "
                                + "VALUES ('BASKETBALL', 'SCHEDULED', NOW(), 'UTC') RETURNING id")
                        .getSingleResult())
                .longValue();
    }

    private void insertGameMedia(Long gameId, Long userId, MediaType type, MediaSource source, String url) {
        entityManager
                .createNativeQuery("INSERT INTO game_media "
                        + "(game_id, user_id, media_type, media_source, url, created_date) "
                        + "VALUES (:gameId, :userId, :type, :source, :url, NOW())")
                .setParameter("gameId", gameId)
                .setParameter("userId", userId)
                .setParameter("type", type.name())
                .setParameter("source", source.name())
                .setParameter("url", url)
                .executeUpdate();
    }
}
