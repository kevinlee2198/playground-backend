package com.wilton.playground.user.repository;

import com.wilton.playground.user.domain.UserPreferences;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface UserPreferencesRepository extends JpaRepository<UserPreferences, Long> {
    Optional<UserPreferences> findByPlaygroundUser_Id(Long userId);

    List<UserPreferences> findByPlaygroundUser_IdIn(Collection<Long> userIds);
}
