package com.wilton.playground.core.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.common.core.MediaSource;
import com.wilton.playground.common.core.MediaType;
import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.core.domain.GameMedia;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;

class GameMediaRepositoryTest extends AbstractDataJpaTest {

    @Autowired
    private GameMediaRepository gameMediaRepository;

    @Autowired
    private EntityManager entityManager;

    private Long gameId;
    private Long game2Id;
    private Long resourceId;

    @BeforeEach
    void setUp() {
        insertUser("user-1", "alice", "Alice", "Smith");
        insertUser("user-2", "bob", "Bob", "Jones");

        gameId = insertGame();
        game2Id = insertGame();
        resourceId = insertResource("user-1");

        entityManager.flush();
        entityManager.clear();
    }

    @Nested
    class DerivedQueries {

        @Test
        void findByUrlAndGame_Id_whenExists_returnsEntity() {
            insertGameMedia(
                    gameId, "user-1", MediaType.VIDEO, MediaSource.YOUTUBE, "https://youtube.com/watch?v=abc123", null);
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

        @Test
        void findByGame_Id_returnsPaginatedResults() {
            insertGameMedia(
                    gameId, "user-1", MediaType.VIDEO, MediaSource.YOUTUBE, "https://youtube.com/watch?v=first", null);
            insertGameMedia(
                    gameId, "user-1", MediaType.IMAGE, MediaSource.UPLOAD, "https://example.com/image.jpg", null);
            insertGameMedia(gameId, "user-2", MediaType.LINK, MediaSource.CUSTOM_URL, "https://example.com/link", null);
            entityManager.flush();
            entityManager.clear();

            Window<GameMedia> result = gameMediaRepository.findByGame_Id(
                    gameId, ScrollPosition.offset(), Limit.of(10), Sort.by(Sort.Direction.DESC, "id"));

            assertThat(result.getContent()).hasSize(3);
        }

        @Test
        void findByGame_Id_withDescSort_returnsNewestFirst() {
            insertGameMedia(
                    gameId, "user-1", MediaType.VIDEO, MediaSource.YOUTUBE, "https://youtube.com/watch?v=first", null);
            insertGameMedia(
                    gameId, "user-1", MediaType.IMAGE, MediaSource.UPLOAD, "https://example.com/image.jpg", null);
            entityManager.flush();
            entityManager.clear();

            Window<GameMedia> result = gameMediaRepository.findByGame_Id(
                    gameId, ScrollPosition.offset(), Limit.of(10), Sort.by(Sort.Direction.DESC, "id"));

            List<GameMedia> content = result.getContent();
            assertThat(content).hasSize(2);
            assertThat(content.get(0).getId()).isGreaterThan(content.get(1).getId());
        }

        @Test
        void findByGame_Id_withLimit_returnsPaginatedResults() {
            insertGameMedia(
                    gameId, "user-1", MediaType.VIDEO, MediaSource.YOUTUBE, "https://youtube.com/watch?v=first", null);
            insertGameMedia(
                    gameId, "user-1", MediaType.IMAGE, MediaSource.UPLOAD, "https://example.com/image.jpg", null);
            insertGameMedia(gameId, "user-2", MediaType.LINK, MediaSource.CUSTOM_URL, "https://example.com/link", null);
            entityManager.flush();
            entityManager.clear();

            Window<GameMedia> result = gameMediaRepository.findByGame_Id(
                    gameId, ScrollPosition.offset(), Limit.of(2), Sort.by(Sort.Direction.DESC, "id"));

            assertThat(result.getContent()).hasSize(2);
            assertThat(result.hasNext()).isTrue();
        }

        @Test
        void findByGame_IdAndType_returnsOnlyLivestreamItems() {
            insertGameMedia(
                    gameId, "user-1", MediaType.LIVESTREAM, MediaSource.TWITCH, "https://twitch.tv/stream1", null);
            insertGameMedia(
                    gameId, "user-1", MediaType.VIDEO, MediaSource.YOUTUBE, "https://youtube.com/watch?v=video1", null);
            insertGameMedia(
                    gameId, "user-2", MediaType.IMAGE, MediaSource.UPLOAD, "https://example.com/image.jpg", null);
            entityManager.flush();
            entityManager.clear();

            Window<GameMedia> result = gameMediaRepository.findByGame_IdAndType(
                    gameId,
                    MediaType.LIVESTREAM,
                    ScrollPosition.offset(),
                    Limit.of(10),
                    Sort.by(Sort.Direction.DESC, "id"));

            assertThat(result.getContent()).hasSize(1);
            assertThat(result.getContent().getFirst().getType()).isEqualTo(MediaType.LIVESTREAM);
            assertThat(result.getContent().getFirst().getUrl()).isEqualTo("https://twitch.tv/stream1");
        }

        @Test
        void findByAddedBy_IdAndGame_IdAndType_returnsEntityForSpecificUserGameType() {
            insertGameMedia(
                    gameId, "user-1", MediaType.LIVESTREAM, MediaSource.TWITCH, "https://twitch.tv/user1stream", null);
            insertGameMedia(
                    gameId,
                    "user-2",
                    MediaType.VIDEO,
                    MediaSource.YOUTUBE,
                    "https://youtube.com/watch?v=user2video",
                    null);
            entityManager.flush();
            entityManager.clear();

            Optional<GameMedia> result =
                    gameMediaRepository.findByAddedBy_IdAndGame_IdAndType("user-1", gameId, MediaType.LIVESTREAM);

            assertThat(result).isPresent();
            assertThat(result.get().getAddedBy().getId()).isEqualTo("user-1");
            assertThat(result.get().getGame().getId()).isEqualTo(gameId);
            assertThat(result.get().getType()).isEqualTo(MediaType.LIVESTREAM);
        }

        @Test
        void findByAddedBy_IdAndGame_IdAndType_whenNotExists_returnsEmpty() {
            Optional<GameMedia> result =
                    gameMediaRepository.findByAddedBy_IdAndGame_IdAndType("user-1", gameId, MediaType.LIVESTREAM);

            assertThat(result).isEmpty();
        }

        @Test
        void findByResource_Id_returnsEntityLinkedToResource() {
            insertGameMediaWithResource(
                    gameId,
                    "user-1",
                    MediaType.IMAGE,
                    MediaSource.UPLOAD,
                    "https://s3.example.com/image.jpg",
                    resourceId);
            entityManager.flush();
            entityManager.clear();

            Optional<GameMedia> result = gameMediaRepository.findByResource_Id(resourceId);

            assertThat(result).isPresent();
            assertThat(result.get().getResource()).isPresent();
            assertThat(result.get().getResource().get().getId()).isEqualTo(resourceId);
        }

        @Test
        void findByResource_Id_whenNoResourceLinked_returnsEmpty() {
            Optional<GameMedia> result = gameMediaRepository.findByResource_Id(-1L);

            assertThat(result).isEmpty();
        }
    }

    @Nested
    class UniqueConstraints {

        @Test
        void game_media_url_game_uniq_onDuplicateUrlAndGame_throwsDataIntegrityViolationException() {
            insertGameMedia(
                    gameId,
                    "user-1",
                    MediaType.VIDEO,
                    MediaSource.YOUTUBE,
                    "https://youtube.com/watch?v=duplicate",
                    null);
            entityManager.flush();
            entityManager.clear();

            assertThatThrownBy(() -> {
                        insertGameMedia(
                                gameId,
                                "user-2",
                                MediaType.VIDEO,
                                MediaSource.YOUTUBE,
                                "https://youtube.com/watch?v=duplicate",
                                null);
                        entityManager.flush();
                    })
                    .isInstanceOf(PersistenceException.class)
                    .hasMessageContaining("game_media_url_game_uniq");
        }

        @Test
        void game_media_live_per_game_uniq_onSecondLivestreamForSameGame_throwsDataIntegrityViolationException() {
            insertGameMedia(
                    gameId, "user-1", MediaType.LIVESTREAM, MediaSource.TWITCH, "https://twitch.tv/stream1", null);
            entityManager.flush();
            entityManager.clear();

            assertThatThrownBy(() -> {
                        insertGameMedia(
                                gameId,
                                "user-2",
                                MediaType.LIVESTREAM,
                                MediaSource.TWITCH,
                                "https://twitch.tv/stream2",
                                null);
                        entityManager.flush();
                    })
                    .isInstanceOf(PersistenceException.class)
                    .hasMessageContaining("game_media_live_per_game_uniq");
        }

        @Test
        void sameUrlInDifferentGames_isAllowed() {
            insertGameMedia(
                    gameId, "user-1", MediaType.VIDEO, MediaSource.YOUTUBE, "https://youtube.com/watch?v=shared", null);
            insertGameMedia(
                    game2Id,
                    "user-1",
                    MediaType.VIDEO,
                    MediaSource.YOUTUBE,
                    "https://youtube.com/watch?v=shared",
                    null);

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

    @Nested
    class BulkUpdates {

        @Test
        void transitionStaleLivestreams_transitionsLivestreamWithOldHeartbeatToVideo() {
            Instant staleHeartbeat = Instant.now().minus(2, ChronoUnit.HOURS);
            insertGameMediaWithHeartbeat(
                    gameId,
                    "user-1",
                    MediaType.LIVESTREAM,
                    MediaSource.TWITCH,
                    "https://twitch.tv/stale",
                    staleHeartbeat);
            entityManager.flush();
            entityManager.clear();

            Instant threshold = Instant.now().minus(1, ChronoUnit.HOURS);
            int updated = gameMediaRepository.transitionStaleLivestreams(threshold);
            entityManager.flush();
            entityManager.clear();

            assertThat(updated).isEqualTo(1);

            Window<GameMedia> livestreams = gameMediaRepository.findByGame_IdAndType(
                    gameId,
                    MediaType.LIVESTREAM,
                    ScrollPosition.offset(),
                    Limit.of(10),
                    Sort.by(Sort.Direction.DESC, "id"));
            assertThat(livestreams.getContent()).isEmpty();

            Window<GameMedia> videos = gameMediaRepository.findByGame_IdAndType(
                    gameId, MediaType.VIDEO, ScrollPosition.offset(), Limit.of(10), Sort.by(Sort.Direction.DESC, "id"));
            assertThat(videos.getContent()).hasSize(1);
            assertThat(videos.getContent().getFirst().getLastHeartbeatAt()).isEmpty();
        }

        @Test
        void transitionStaleLivestreams_doesNotTransitionFreshLivestream() {
            Instant freshHeartbeat = Instant.now().minus(30, ChronoUnit.SECONDS);
            insertGameMediaWithHeartbeat(
                    gameId,
                    "user-1",
                    MediaType.LIVESTREAM,
                    MediaSource.TWITCH,
                    "https://twitch.tv/fresh",
                    freshHeartbeat);
            entityManager.flush();
            entityManager.clear();

            Instant threshold = Instant.now().minus(1, ChronoUnit.HOURS);
            int updated = gameMediaRepository.transitionStaleLivestreams(threshold);

            assertThat(updated).isEqualTo(0);
        }

        @Test
        void transitionOldLivestreams_transitionsLivestreamOlderThanThresholdToVideo() {
            insertGameMedia(gameId, "user-1", MediaType.LIVESTREAM, MediaSource.TWITCH, "https://twitch.tv/old", null);
            entityManager.flush();
            entityManager.clear();

            // Use a future threshold to match all existing rows (createdDate < future time)
            Instant futureThreshold = Instant.now().plus(1, ChronoUnit.HOURS);
            int updated = gameMediaRepository.transitionOldLivestreams(futureThreshold);
            entityManager.flush();
            entityManager.clear();

            assertThat(updated).isEqualTo(1);

            Window<GameMedia> livestreams = gameMediaRepository.findByGame_IdAndType(
                    gameId,
                    MediaType.LIVESTREAM,
                    ScrollPosition.offset(),
                    Limit.of(10),
                    Sort.by(Sort.Direction.DESC, "id"));
            assertThat(livestreams.getContent()).isEmpty();

            Window<GameMedia> videos = gameMediaRepository.findByGame_IdAndType(
                    gameId, MediaType.VIDEO, ScrollPosition.offset(), Limit.of(10), Sort.by(Sort.Direction.DESC, "id"));
            assertThat(videos.getContent()).hasSize(1);
            assertThat(videos.getContent().getFirst().getLastHeartbeatAt()).isEmpty();
        }

        @Test
        void transitionOldLivestreams_doesNotTransitionRecentLivestream() {
            insertGameMedia(
                    gameId, "user-1", MediaType.LIVESTREAM, MediaSource.TWITCH, "https://twitch.tv/recent", null);
            entityManager.flush();
            entityManager.clear();

            // Use a past threshold — no rows have createdDate before this time
            Instant pastThreshold = Instant.now().minus(2, ChronoUnit.HOURS);
            int updated = gameMediaRepository.transitionOldLivestreams(pastThreshold);

            assertThat(updated).isEqualTo(0);
        }

        @Test
        void endLivestreamsByGameId_transitionsAllLivestreamsForGameToVideo() {
            insertGameMedia(
                    gameId, "user-1", MediaType.LIVESTREAM, MediaSource.TWITCH, "https://twitch.tv/game1stream", null);
            insertGameMedia(
                    game2Id, "user-2", MediaType.LIVESTREAM, MediaSource.TWITCH, "https://twitch.tv/game2stream", null);
            entityManager.flush();
            entityManager.clear();

            int updated = gameMediaRepository.endLivestreamsByGameId(gameId);
            entityManager.flush();
            entityManager.clear();

            assertThat(updated).isEqualTo(1);

            // game1's livestream is now VIDEO
            Window<GameMedia> game1Livestreams = gameMediaRepository.findByGame_IdAndType(
                    gameId,
                    MediaType.LIVESTREAM,
                    ScrollPosition.offset(),
                    Limit.of(10),
                    Sort.by(Sort.Direction.DESC, "id"));
            assertThat(game1Livestreams.getContent()).isEmpty();

            Window<GameMedia> game1Videos = gameMediaRepository.findByGame_IdAndType(
                    gameId, MediaType.VIDEO, ScrollPosition.offset(), Limit.of(10), Sort.by(Sort.Direction.DESC, "id"));
            assertThat(game1Videos.getContent()).hasSize(1);

            // game2's livestream is unaffected
            Window<GameMedia> game2Livestreams = gameMediaRepository.findByGame_IdAndType(
                    game2Id,
                    MediaType.LIVESTREAM,
                    ScrollPosition.offset(),
                    Limit.of(10),
                    Sort.by(Sort.Direction.DESC, "id"));
            assertThat(game2Livestreams.getContent()).hasSize(1);
        }

        @Test
        void updateHeartbeat_forLivestream_returnsOneAndUpdatesTimestamp() {
            Long mediaId = insertGameMedia(
                    gameId, "user-1", MediaType.LIVESTREAM, MediaSource.TWITCH, "https://twitch.tv/heartbeat", null);
            entityManager.flush();
            entityManager.clear();

            // Truncate to microseconds: PostgreSQL TIMESTAMPTZ stores microsecond precision,
            // so nanoseconds are lost on round-trip.
            Instant heartbeatTime = Instant.now().truncatedTo(ChronoUnit.MICROS);
            int updated = gameMediaRepository.updateHeartbeat(mediaId, heartbeatTime);
            entityManager.flush();
            entityManager.clear();

            assertThat(updated).isEqualTo(1);

            Optional<GameMedia> reloaded = gameMediaRepository.findById(mediaId);
            assertThat(reloaded).isPresent();
            assertThat(reloaded.get().getLastHeartbeatAt()).isPresent();
            assertThat(reloaded.get().getLastHeartbeatAt().get()).isEqualTo(heartbeatTime);
        }

        @Test
        void updateHeartbeat_forVideo_returnsZero() {
            Long mediaId = insertGameMedia(
                    gameId, "user-1", MediaType.VIDEO, MediaSource.YOUTUBE, "https://youtube.com/watch?v=video", null);
            entityManager.flush();
            entityManager.clear();

            int updated = gameMediaRepository.updateHeartbeat(mediaId, Instant.now());

            assertThat(updated).isEqualTo(0);
        }
    }

    private void insertUser(String id, String username, String firstName, String lastName) {
        entityManager
                .createNativeQuery("INSERT INTO playground_user (id, username, first_name, last_name, locale) "
                        + "VALUES (:id, :username, :firstName, :lastName, 'en')")
                .setParameter("id", id)
                .setParameter("username", username)
                .setParameter("firstName", firstName)
                .setParameter("lastName", lastName)
                .executeUpdate();
    }

    private long insertGame() {
        return ((Number) entityManager
                        .createNativeQuery("INSERT INTO game (sport_type, game_status, start_date) "
                                + "VALUES ('BASKETBALL', 'SCHEDULED', NOW()) RETURNING id")
                        .getSingleResult())
                .longValue();
    }

    private long insertResource(String userId) {
        return ((Number) entityManager
                        .createNativeQuery("INSERT INTO resource_metadata "
                                + "(owner_type, owner_entity_id, user_id, filename, key, size, mime_type, "
                                + "storage_type, resource_status) "
                                + "VALUES ('GAME_MEDIA', '1', :userId, 'image.jpg', 'uploads/image.jpg', "
                                + "1024, 'image/jpeg', 'S3', 'ACTIVE') RETURNING id")
                        .setParameter("userId", userId)
                        .getSingleResult())
                .longValue();
    }

    private long insertGameMedia(
            Long gameId, String userId, MediaType type, MediaSource source, String url, Instant lastHeartbeatAt) {
        if (lastHeartbeatAt != null) {
            return ((Number) entityManager
                            .createNativeQuery("INSERT INTO game_media "
                                    + "(game_id, user_id, media_type, media_source, url, last_heartbeat_at, "
                                    + "created_date) "
                                    + "VALUES (:gameId, :userId, :type, :source, :url, :lastHeartbeatAt, NOW()) "
                                    + "RETURNING id")
                            .setParameter("gameId", gameId)
                            .setParameter("userId", userId)
                            .setParameter("type", type.name())
                            .setParameter("source", source.name())
                            .setParameter("url", url)
                            .setParameter("lastHeartbeatAt", lastHeartbeatAt)
                            .getSingleResult())
                    .longValue();
        }
        return ((Number) entityManager
                        .createNativeQuery("INSERT INTO game_media "
                                + "(game_id, user_id, media_type, media_source, url, created_date) "
                                + "VALUES (:gameId, :userId, :type, :source, :url, NOW()) RETURNING id")
                        .setParameter("gameId", gameId)
                        .setParameter("userId", userId)
                        .setParameter("type", type.name())
                        .setParameter("source", source.name())
                        .setParameter("url", url)
                        .getSingleResult())
                .longValue();
    }

    private long insertGameMediaWithHeartbeat(
            Long gameId, String userId, MediaType type, MediaSource source, String url, Instant lastHeartbeatAt) {
        return insertGameMedia(gameId, userId, type, source, url, lastHeartbeatAt);
    }

    private long insertGameMediaWithResource(
            Long gameId, String userId, MediaType type, MediaSource source, String url, Long resourceId) {
        return ((Number) entityManager
                        .createNativeQuery("INSERT INTO game_media "
                                + "(game_id, user_id, media_type, media_source, url, resource_id, created_date) "
                                + "VALUES (:gameId, :userId, :type, :source, :url, :resourceId, NOW()) RETURNING id")
                        .setParameter("gameId", gameId)
                        .setParameter("userId", userId)
                        .setParameter("type", type.name())
                        .setParameter("source", source.name())
                        .setParameter("url", url)
                        .setParameter("resourceId", resourceId)
                        .getSingleResult())
                .longValue();
    }
}
