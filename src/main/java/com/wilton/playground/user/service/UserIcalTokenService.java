package com.wilton.playground.user.service;

import java.util.Optional;

/** Per-user secret that authenticates calendar feed requests ({@code /ical/...?token=}). */
public interface UserIcalTokenService {

    /** Returns the user's token, creating it on first call. Concurrent first calls return the same token. */
    String getOrCreateIcalToken(Long userId);

    /** The user's token if one exists; never creates one. */
    Optional<String> findIcalToken(Long userId);

    /** Replaces the user's token. The old one stops matching on the next feed request. */
    String rotateIcalToken(Long userId);

    /** The user owning {@code token}; empty for a null, blank or unknown token. */
    Optional<Long> findUserIdByIcalToken(String token);
}
