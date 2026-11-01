package com.wilton.playground.user.repository;

import com.wilton.playground.user.domain.UserIcalToken;
import java.time.Instant;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserIcalTokenRepository extends JpaRepository<UserIcalToken, Long> {

    /** Stores {@code token} unless the user already has one. Returns 1 when stored, 0 otherwise. */
    @Modifying
    @Query(
            value = "INSERT INTO user_ical_token (user_id, token) VALUES (:userId, :token) "
                    + "ON CONFLICT (user_id) DO NOTHING",
            nativeQuery = true)
    int insertIfAbsent(@Param("userId") Long userId, @Param("token") String token);

    /** Stores {@code token} as the user's token, replacing any existing one, stamped {@code createdAt}. */
    @Modifying
    @Query(
            value = "INSERT INTO user_ical_token (user_id, token, created_at) VALUES (:userId, :token, :createdAt) "
                    + "ON CONFLICT (user_id) DO UPDATE SET token = excluded.token, created_at = excluded.created_at",
            nativeQuery = true)
    void upsert(@Param("userId") Long userId, @Param("token") String token, @Param("createdAt") Instant createdAt);

    /**
     * Reads the stored token as a scalar, bypassing the persistence context, so a caller that lost an
     * {@link #insertIfAbsent} race sees the winner's committed value.
     */
    @Query(value = "SELECT token FROM user_ical_token WHERE user_id = :userId", nativeQuery = true)
    Optional<String> findTokenByUserId(@Param("userId") Long userId);
}
