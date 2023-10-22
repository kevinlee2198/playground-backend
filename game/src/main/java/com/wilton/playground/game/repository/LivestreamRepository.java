package com.wilton.playground.game.repository;

import com.wilton.playground.game.domain.Livestream;
import com.wilton.playground.game.domain.LivestreamId;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface LivestreamRepository extends JpaRepository<Livestream, LivestreamId> {
    Page<Livestream> findAllByGame_IdIn(List<Long> gameIds, Pageable pageable);
}
