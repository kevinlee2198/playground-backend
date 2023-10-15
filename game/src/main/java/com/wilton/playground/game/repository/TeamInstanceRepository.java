package com.wilton.playground.game.repository;

import com.wilton.playground.game.domain.TeamInstance;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TeamInstanceRepository extends JpaRepository<TeamInstance, Long> {
}
