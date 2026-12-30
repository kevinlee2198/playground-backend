package com.wilton.playground.core.repository;

import com.wilton.playground.core.domain.GameMedia;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface GameMediaRepository extends JpaRepository<GameMedia, Long>, JpaSpecificationExecutor<GameMedia> {

    /**
     * Locks the media row until the transaction ends. The transaction must not have loaded the media before: a lock
     * does not refresh an instance it already holds.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<GameMedia> findWithLockById(Long id);

    @Lock(LockModeType.PESSIMISTIC_READ)
    Optional<GameMedia> findWithShareLockById(Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<GameMedia> findWithLockByGame_IdInOrderByIdAsc(Collection<Long> gameIds);

    Optional<GameMedia> findByUrlAndGame_Id(String url, Long gameId);

    Optional<GameMedia> findByResource_IdAndAddedBy_Id(Long resourceId, Long userId);

    @Query("SELECT COUNT(gm) FROM GameMedia gm WHERE gm.addedBy.id = :userId AND gm.game.id = :gameId "
            + "AND gm.source <> com.wilton.playground.core.domain.MediaSource.UPLOAD AND gm.createdDate > :since")
    long countLinksPerGamePerUserSince(
            @Param("userId") Long userId, @Param("gameId") Long gameId, @Param("since") Instant since);

    @Query("SELECT COUNT(gm) FROM GameMedia gm WHERE gm.addedBy.id = :userId "
            + "AND gm.source <> com.wilton.playground.core.domain.MediaSource.UPLOAD AND gm.createdDate > :since")
    long countLinksPerUserSince(@Param("userId") Long userId, @Param("since") Instant since);
}
