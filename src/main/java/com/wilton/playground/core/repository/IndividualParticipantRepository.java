package com.wilton.playground.core.repository;

import com.wilton.playground.core.domain.IndividualParticipant;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface IndividualParticipantRepository extends JpaRepository<IndividualParticipant, Long> {
    Optional<IndividualParticipant> findByGame_IdAndUserId(Long gameId, Long userId);

    long countByGame_Id(Long gameId);

    /** Locks the participant until the transaction ends. Empty when the row was deleted while the lock waited. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<IndividualParticipant> findWithLockById(Long id);

    /** Locks all individual participants of a game in ascending id order. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<IndividualParticipant> findWithLockByGame_IdOrderByIdAsc(Long gameId);

    /** Locks all individual participants of several games in ascending id order. Pass a non-empty collection. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<IndividualParticipant> findWithLockByGame_IdInOrderByIdAsc(Collection<Long> gameIds);

    Window<IndividualParticipant> findByGame_Id(Long gameId, ScrollPosition position, Limit limit, Sort sort);

    List<IndividualParticipant> findByGame_IdIn(Collection<Long> gameIds);

    @Query("select coalesce(max(ip.sideNumber), 0) + 1 from IndividualParticipant ip where ip.game.id = :gameId")
    int nextSideNumber(@Param("gameId") Long gameId);

    @Query("""
            SELECT ip.userId FROM IndividualParticipant ip
            WHERE ip.game.id = :gameId
              AND ip.userId IS NOT NULL
            """)
    Set<Long> findUserIdsByGameId(@Param("gameId") Long gameId);

    @Query("""
            SELECT DISTINCT ip.userId
            FROM IndividualParticipant ip
            WHERE ip.game.id = :gameId
              AND ip.userId IN :userIds
            """)
    Set<Long> findUserIdsInGame(@Param("gameId") Long gameId, @Param("userIds") Set<Long> userIds);

    @Query("select distinct ip.game.id from IndividualParticipant ip where ip.id in :ids")
    Set<Long> findGameIdsByIdIn(@Param("ids") Collection<Long> ids);

    @Query("""
            SELECT ip.game.id AS gameId, ip.userId AS userId, ip.vacatedAt AS vacatedAt
            FROM IndividualParticipant ip
            WHERE ip.id = :id
            """)
    Optional<ParticipantAuthRow> findAuthRowById(@Param("id") Long id);
}
