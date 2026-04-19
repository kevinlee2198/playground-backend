package com.wilton.playground.league.competition.repository;

import com.wilton.playground.league.competition.domain.OrganizationAdmin;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OrganizationAdminRepository extends JpaRepository<OrganizationAdmin, Long> {

    Optional<OrganizationAdmin> findByOrganizationIdAndUserIdAndDepartedAtIsNull(Long organizationId, Long userId);

    List<OrganizationAdmin> findByOrganizationIdAndDepartedAtIsNull(Long organizationId);

    List<OrganizationAdmin> findByUserIdAndDepartedAtIsNull(Long userId);

    long countByOrganizationIdAndDepartedAtIsNull(Long organizationId);

    boolean existsByOrganizationIdAndUserIdAndDepartedAtIsNull(Long organizationId, Long userId);
}
