package com.wilton.playground.core.repository;

import com.wilton.playground.core.domain.Livestream;
import com.wilton.playground.core.domain.LivestreamId;
import java.util.List;
import java.util.Set;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LivestreamRepository extends JpaRepository<Livestream, LivestreamId> {
    Set<Livestream> findAllByGame_IdIn(Set<Long> gameIds);

    Page<Livestream> findAllByGame_IdIn(List<Long> gameIds, Pageable pageable);
}
