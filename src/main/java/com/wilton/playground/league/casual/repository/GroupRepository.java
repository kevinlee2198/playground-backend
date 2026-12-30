package com.wilton.playground.league.casual.repository;

import com.wilton.playground.league.casual.domain.Group;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface GroupRepository extends JpaRepository<Group, Long>, JpaSpecificationExecutor<Group> {

    List<Group> findByIdIn(Collection<Long> ids);
}
