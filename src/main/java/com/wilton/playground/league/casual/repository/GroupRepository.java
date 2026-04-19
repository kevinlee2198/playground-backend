package com.wilton.playground.league.casual.repository;

import com.wilton.playground.league.casual.domain.Group;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface GroupRepository extends JpaRepository<Group, Long> {

    Optional<Group> findBySlug(String slug);

    boolean existsBySlug(String slug);
}
