package com.wilton.playground.common.security;

public final class SecurityConstants {
    public static final String ROLE_PREFIX = "ROLE-";

    /**
     * Bare (un-prefixed) authority granted when the JWT's verified email matches the stored email.
     * Never a Cerbos role.
     */
    public static final String EMAIL_VERIFIED_AUTHORITY = "EMAIL_VERIFIED";

    public static final Long ANONYMOUS_USER_ID = -1L;
    public static final Long SYSTEM_USER_ID = -2L;

    private SecurityConstants() {}
}
