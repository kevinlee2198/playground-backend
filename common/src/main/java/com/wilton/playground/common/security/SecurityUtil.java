package com.wilton.playground.common.security;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.Optional;

import static com.wilton.playground.common.security.CommonClaims.EMAIL;

public class SecurityUtil {
    public static Optional<Jwt> getPrincipal() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null) {
            Object principal = authentication.getPrincipal();
            if (principal instanceof Jwt) {
                return Optional.of((Jwt) principal);
            }
        }

        return Optional.empty();
    }

    public static String getPrincipalEmail(Jwt principal) {
        return principal.getClaimAsString(EMAIL);
    }

    public static Optional<String> getPrincipalEmail() {
        return getPrincipal().map(SecurityUtil::getPrincipalEmail);
    }
}
