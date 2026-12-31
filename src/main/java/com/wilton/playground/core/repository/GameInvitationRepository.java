package com.wilton.playground.core.repository;

import com.wilton.playground.core.domain.GameInvitation;
import com.wilton.playground.core.domain.GameInvitationStatus;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface GameInvitationRepository extends JpaRepository<GameInvitation, Long> {

    /**
     * Locks the invitation until the transaction ends. Accepting, declining and cancelling decide on this read and must
     * not have loaded the invitation before: a lock does not refresh an instance the transaction already holds. Sending
     * again changes only an invitation that is not pending, under the game's lock and without this read.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<GameInvitation> findWithLockById(Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<GameInvitation> findWithLockByGame_IdInOrderByIdAsc(Collection<Long> gameIds);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<GameInvitation> findWithLockByGame_IdAndInvitee_IdAndStatusIn(
            Long gameId, Long inviteeId, Collection<GameInvitationStatus> statuses);

    Optional<GameInvitation> findByGame_IdAndInvitee_Id(Long gameId, Long inviteeId);

    Window<GameInvitation> findByGame_IdAndStatus(
            Long gameId, GameInvitationStatus status, ScrollPosition position, Limit limit, Sort sort);

    Window<GameInvitation> findByGame_Id(Long gameId, ScrollPosition position, Limit limit, Sort sort);

    List<GameInvitation> findByGame_IdInAndStatusIn(
            Collection<Long> gameIds, Collection<GameInvitationStatus> statuses);

    @EntityGraph(attributePaths = "game")
    Window<GameInvitation> findByGame_IdInAndInvitee_IdAndStatusIn(
            Set<Long> gameIds,
            Long inviteeId,
            List<GameInvitationStatus> statuses,
            ScrollPosition position,
            Limit limit,
            Sort sort);

    @Query("SELECT gi.invitee.id FROM GameInvitation gi WHERE gi.game.id = :gameId AND gi.status = :status")
    List<Long> findInviteeIdsByGameIdAndStatus(Long gameId, GameInvitationStatus status);
}
