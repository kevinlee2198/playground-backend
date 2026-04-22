package com.wilton.playground.league.competition.repository;

import com.wilton.playground.league.competition.domain.OrganizationAdmin;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OrganizationAdminRepository extends JpaRepository<OrganizationAdmin, Long> {

    Optional<OrganizationAdmin> findByOrganizationIdAndUserIdAndDepartedAtIsNull(Long organizationId, Long userId);

    List<OrganizationAdmin> findByOrganizationIdAndDepartedAtIsNull(Long organizationId);

    List<OrganizationAdmin> findByUserIdAndDepartedAtIsNull(Long userId);

    long countByOrganizationIdAndDepartedAtIsNull(Long organizationId);

    boolean existsByOrganizationIdAndUserIdAndDepartedAtIsNull(Long organizationId, Long userId);

    Window<OrganizationAdmin> findByOrganizationIdAndDepartedAtIsNull(
            Long organizationId, ScrollPosition position, Limit limit, Sort sort);

    List<OrganizationAdmin> findByOrganizationIdInAndDepartedAtIsNull(Collection<Long> organizationIds);

    List<OrganizationAdmin> findByOrganizationIdInAndUserIdAndDepartedAtIsNull(
            Collection<Long> organizationIds, Long userId);

    Window<OrganizationAdmin> findByUserIdAndDepartedAtIsNull(
            Long userId, ScrollPosition position, Limit limit, Sort sort);
}
