package com.wilton.playground.game.repository;

import com.wilton.playground.game.domain.Livestream;
import com.wilton.playground.game.domain.LivestreamId;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Set;

public interface LivestreamRepository extends JpaRepository<Livestream, LivestreamId> {
    Set<Livestream> findAllByGame_Id(Long gameId);
}
