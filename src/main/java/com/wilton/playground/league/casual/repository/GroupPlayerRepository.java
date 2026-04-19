package com.wilton.playground.league.casual.repository;

import com.wilton.playground.league.casual.domain.GroupPlayer;
import com.wilton.playground.league.shared.domain.PlayerStatus;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface GroupPlayerRepository extends JpaRepository<GroupPlayer, Long> {

    Optional<GroupPlayer> findByGroupIdAndUserIdAndStatusNot(Long groupId, Long userId, PlayerStatus excluded);

    List<GroupPlayer> findByGroupId(Long groupId);

    List<GroupPlayer> findByGroupIdAndStatus(Long groupId, PlayerStatus status);
}
