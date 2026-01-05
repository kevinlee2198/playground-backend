package com.wilton.playground.core.repository;

import com.wilton.playground.core.domain.Livestream;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LivestreamRepository extends JpaRepository<Livestream, Long> {
    Optional<Livestream> findByUser_IdAndGame_Id(String userId, Long gameId);

    Window<Livestream> findByGame_Id(Long gameId, ScrollPosition position, Limit limit, Sort sort);
}
