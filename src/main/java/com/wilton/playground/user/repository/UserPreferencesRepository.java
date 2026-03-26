package com.wilton.playground.user.repository;

import com.wilton.playground.user.domain.UserPreferences;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface UserPreferencesRepository extends JpaRepository<UserPreferences, Long> {
    Optional<UserPreferences> findByPlaygroundUserId(String userId);

    List<UserPreferences> findByPlaygroundUserIdIn(Collection<String> userIds);
}
