package com.wilton.playground.core.repository;

import com.wilton.playground.core.domain.GameMedia;
import com.wilton.playground.core.domain.MediaType;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface GameMediaRepository extends JpaRepository<GameMedia, Long>, JpaSpecificationExecutor<GameMedia> {

    /**
     * Locks the media row until the transaction ends. The transaction must not have loaded the media before: a lock
     * does not refresh an instance it already holds.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<GameMedia> findWithLockById(Long id);

    /**
     * Locks the media row like {@link #findWithLockById}. Empty when the row was deleted or changed type while the lock
     * waited.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<GameMedia> findWithLockByAddedBy_IdAndGame_IdAndType(Long userId, Long gameId, MediaType type);

    /** Locks all media rows of a game in ascending id order. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<GameMedia> findWithLockByGame_IdOrderByIdAsc(Long gameId);

    Window<GameMedia> findByGame_Id(Long gameId, ScrollPosition position, Limit limit, Sort sort);

    Window<GameMedia> findByGame_IdAndType(
            Long gameId, MediaType type, ScrollPosition position, Limit limit, Sort sort);

    Optional<GameMedia> findByUrlAndGame_Id(String url, Long gameId);

    List<GameMedia> findByTypeAndCreatedDateBefore(MediaType type, Instant threshold);

    Optional<GameMedia> findByResource_Id(Long resourceId);

    /**
     * Turns livestreams whose last heartbeat is before {@code threshold} into videos.
     *
     * @return the game id of each livestream turned
     */
    @Query(
            value = "UPDATE game_media SET media_type = 'VIDEO', last_heartbeat_at = NULL"
                    + " WHERE media_type = 'LIVESTREAM' AND last_heartbeat_at < :threshold RETURNING game_id",
            nativeQuery = true)
    List<Long> transitionStaleLivestreams(@Param("threshold") Instant threshold);

    /**
     * Turns livestreams created before {@code threshold} into videos.
     *
     * @return the game id of each livestream turned
     */
    @Query(
            value = "UPDATE game_media SET media_type = 'VIDEO', last_heartbeat_at = NULL"
                    + " WHERE media_type = 'LIVESTREAM' AND created_date < :threshold RETURNING game_id",
            nativeQuery = true)
    List<Long> transitionOldLivestreams(@Param("threshold") Instant threshold);

    @Modifying
    @Query("UPDATE GameMedia gm SET gm.lastHeartbeatAt = :now "
            + "WHERE gm.id = :id AND gm.type = com.wilton.playground.core.domain.MediaType.LIVESTREAM")
    int updateHeartbeat(@Param("id") Long id, @Param("now") Instant now);

    @Modifying
    @Query("UPDATE GameMedia gm SET gm.type = com.wilton.playground.core.domain.MediaType.VIDEO, "
            + "gm.lastHeartbeatAt = null "
            + "WHERE gm.game.id = :gameId AND gm.type = com.wilton.playground.core.domain.MediaType.LIVESTREAM")
    int endLivestreamsByGameId(@Param("gameId") Long gameId);

    @Query("SELECT COUNT(gm) FROM GameMedia gm WHERE gm.addedBy.id = :userId AND gm.game.id = :gameId "
            + "AND gm.source <> com.wilton.playground.core.domain.MediaSource.UPLOAD AND gm.createdDate > :since")
    long countLinksPerGamePerUserSince(
            @Param("userId") Long userId, @Param("gameId") Long gameId, @Param("since") Instant since);

    @Query("SELECT COUNT(gm) FROM GameMedia gm WHERE gm.addedBy.id = :userId "
            + "AND gm.source <> com.wilton.playground.core.domain.MediaSource.UPLOAD AND gm.createdDate > :since")
    long countLinksPerUserSince(@Param("userId") Long userId, @Param("since") Instant since);
}
