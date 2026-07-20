package com.wilton.playground.league.casual.repository;

import com.wilton.playground.league.casual.domain.GroupPlayer;
import com.wilton.playground.league.shared.domain.PlayerStatus;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;

public interface GroupPlayerRepository extends JpaRepository<GroupPlayer, Long> {

    Optional<GroupPlayer> findByGroupIdAndUserIdAndStatusNot(Long groupId, Long userId, PlayerStatus excluded);

    List<GroupPlayer> findByGroupId(Long groupId);

    List<GroupPlayer> findByGroupIdAndStatus(Long groupId, PlayerStatus status);

    Window<GroupPlayer> findByGroupId(Long groupId, ScrollPosition position, Limit limit, Sort sort);

    Window<GroupPlayer> findByGroupIdAndStatus(
            Long groupId, PlayerStatus status, ScrollPosition position, Limit limit, Sort sort);
}
