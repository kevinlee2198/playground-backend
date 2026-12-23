package com.wilton.playground.league.competition.repository;

import com.wilton.playground.league.competition.domain.OrganizationAdmin;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OrganizationAdminRepository extends JpaRepository<OrganizationAdmin, Long> {

    Optional<OrganizationAdmin> findByOrganizationIdAndUserIdAndDepartedAtIsNull(Long organizationId, Long userId);

    List<OrganizationAdmin> findByOrganizationIdAndDepartedAtIsNull(Long organizationId);

    List<OrganizationAdmin> findByUserIdAndDepartedAtIsNull(Long userId);

    @Query("select a.organizationId from OrganizationAdmin a where a.userId = :userId and a.departedAt is null")
    Set<Long> findOrganizationIdsByUserId(@Param("userId") Long userId);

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
