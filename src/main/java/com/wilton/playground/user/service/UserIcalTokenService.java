package com.wilton.playground.user.service;

import java.time.Instant;
import java.util.Optional;

/** Per-user secret that personal calendar feed tokens are derived from; never exposed through GraphQL. */
public interface UserIcalTokenService {

    /** Returns the user's token, creating it on first call. Concurrent first calls return the same token. */
    String getOrCreateIcalToken(Long userId);

    /** The user's token if one exists; never creates one. */
    Optional<String> findIcalToken(Long userId);

    /**
     * Replaces the user's token. The old one stops matching on the next feed request. Returns the instant the
     * new token took effect; the token itself never leaves the service.
     */
    Instant rotateIcalToken(Long userId);
}
