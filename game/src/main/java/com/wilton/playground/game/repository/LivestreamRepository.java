package com.wilton.playground.game.repository;

import com.wilton.playground.game.domain.Livestream;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Set;

public interface LivestreamRepository extends JpaRepository<Livestream, Long> {
    Set<Livestream> findAllByGame_Id(Long gameId);
}
