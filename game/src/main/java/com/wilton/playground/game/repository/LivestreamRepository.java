package com.wilton.playground.game.repository;

import com.wilton.playground.domain.game.Livestream;
import com.wilton.playground.domain.game.LivestreamId;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Set;

public interface LivestreamRepository extends JpaRepository<Livestream, LivestreamId> {
    Set<Livestream> findAllByGame_IdIn(Set<Long> gameIds);
    Page<Livestream> findAllByGame_IdIn(List<Long> gameIds, Pageable pageable);
}
