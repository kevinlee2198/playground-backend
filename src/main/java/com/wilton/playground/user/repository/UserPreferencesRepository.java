package com.wilton.playground.user.repository;

import com.wilton.playground.user.domain.ProfileVisibility;
import com.wilton.playground.user.domain.UserPreferences;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

public interface UserPreferencesRepository extends JpaRepository<UserPreferences, Long> {
    Optional<UserPreferences> findByPlaygroundUser_Id(Long userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<UserPreferences> findLockedByPlaygroundUser_Id(Long userId);

    @EntityGraph(attributePaths = {"playgroundUser", "preferredSports"})
    List<UserPreferences> findByPlaygroundUser_IdIn(Collection<Long> userIds);

    @Transactional(propagation = Propagation.MANDATORY)
    @Query(
            value = "select profile_visibility from user_preferences where user_id = :userId for share",
            nativeQuery = true)
    Optional<ProfileVisibility> findProfileVisibilityForShare(@Param("userId") Long userId);
}
