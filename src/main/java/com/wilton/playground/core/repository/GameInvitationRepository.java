package com.wilton.playground.core.repository;

import com.wilton.playground.core.domain.GameInvitation;
import com.wilton.playground.core.domain.GameInvitationStatus;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface GameInvitationRepository extends JpaRepository<GameInvitation, Long> {

    Optional<GameInvitation> findByGame_IdAndInvitee_Id(Long gameId, Long inviteeId);

    Window<GameInvitation> findByGame_IdAndStatus(
            Long gameId, GameInvitationStatus status, ScrollPosition position, Limit limit, Sort sort);

    Window<GameInvitation> findByGame_Id(Long gameId, ScrollPosition position, Limit limit, Sort sort);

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
