package com.wilton.playground.common.security;

import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.oauth2.jwt.Jwt;

/** Somebody whose token is valid and who has no account: a visitor to everything that does not ask for this type. */
public class SignedInWithoutAccount extends AnonymousAuthenticationToken {

    private static final String NOBODY = "signed-in-without-account";

    private final Jwt token;

    public SignedInWithoutAccount(Jwt token) {
        super(NOBODY, NOBODY, AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS"));
        this.token = token;
    }

    public Jwt getToken() {
        return token;
    }
}
