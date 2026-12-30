package com.wilton.playground.league.competition.repository;

import com.wilton.playground.league.competition.domain.Organization;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface OrganizationRepository
        extends JpaRepository<Organization, Long>, JpaSpecificationExecutor<Organization> {

    Window<Organization> findByArchivedAtIsNull(ScrollPosition position, Limit limit, Sort sort);

    Window<Organization> findByArchivedAtIsNullAndNameContainingIgnoreCase(
            String nameFragment, ScrollPosition position, Limit limit, Sort sort);
}
