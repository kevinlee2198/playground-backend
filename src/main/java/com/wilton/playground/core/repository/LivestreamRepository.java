package com.wilton.playground.core.repository;

import com.wilton.playground.common.core.LivestreamStatus;
import com.wilton.playground.core.domain.Livestream;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface LivestreamRepository extends JpaRepository<Livestream, Long>, JpaSpecificationExecutor<Livestream> {
    Window<Livestream> findByGame_Id(Long gameId, ScrollPosition position, Limit limit, Sort sort);

    Window<Livestream> findByGame_IdAndStatus(
            Long gameId, LivestreamStatus status, ScrollPosition position, Limit limit, Sort sort);

    Optional<Livestream> findByUser_IdAndGame_IdAndStatus(String userId, Long gameId, LivestreamStatus status);
}
