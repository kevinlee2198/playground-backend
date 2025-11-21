package com.wilton.playground.common.security;

import com.wilton.playground.user.domain.PlaygroundUser;
import java.util.*;
import java.util.stream.Collectors;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Utility class for Spring Security.
 */
public final class SecurityUtil {
    private static final String EMAIL_CLAIM = "email";
    private static final String FIRST_NAME_CLAIM = "given_name";
    private static final String LAST_NAME_CLAIM = "family_name";
    private static final String RESOURCE_ACCESS_CLAIM = "resource_access";

    private static final String ROLE_ANONYMOUS = "ROLE-ANONYMOUS";
    private static final String ROLE_SYSTEM = "ROLE-SYSTEM";

    private SecurityUtil() {}

    public static Optional<PlaygroundUser> getPrincipal() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null) {
            Object principal = authentication.getPrincipal();
            if (principal instanceof PlaygroundUser) {
                return Optional.of((PlaygroundUser) principal);
            }
        }

        return Optional.empty();
    }

    public static Optional<String> getPrincipalSubject() {
        return getPrincipal().map(PlaygroundUser::getId);
    }

    public static Optional<String> getPrincipalEmail() {
        return getPrincipal().map(PlaygroundUser::getEmail);
    }

    public static String getPrincipalEmail(Jwt principal) {
        return principal.getClaimAsString(EMAIL_CLAIM);
    }

    public static String getPrincipalFirstName(Jwt principal) {
        return principal.getClaimAsString(FIRST_NAME_CLAIM);
    }

    public static String getPrincipalLastName(Jwt principal) {
        return principal.getClaimAsString(LAST_NAME_CLAIM);
    }

    public static Set<String> getPrincipalRoles(Jwt principal) {
        Map<String, Object> resourceAccess = principal.getClaimAsMap(RESOURCE_ACCESS_CLAIM);

        return resourceAccess.values().stream()
                .filter(Objects::nonNull)
                .filter(client -> client instanceof Map)
                .map(client -> ((Map<?, ?>) client).get("roles"))
                .filter(roles -> roles instanceof List<?>)
                .flatMap(roles ->
                        ((List<?>) roles).stream().filter(Objects::nonNull).map(Object::toString))
                .collect(Collectors.toSet());
    }

    public static PlaygroundUser getAnonymousUser() {
        PlaygroundUser PlaygroundUser = new PlaygroundUser();
        PlaygroundUser.setId("anonymous");
        PlaygroundUser.setAuthorities(Collections.singleton(new SimpleGrantedAuthority(ROLE_ANONYMOUS)));
        return PlaygroundUser;
    }

    public static PlaygroundUser getSystemUser() {
        PlaygroundUser playgroundUser = new PlaygroundUser();
        playgroundUser.setId("SYSTEM");
        playgroundUser.setEmail("system@playground.com");
        playgroundUser.setFirstName("SYSTEM");
        playgroundUser.setLastName("SYSTEM");
        playgroundUser.setAuthorities(Collections.singleton(new SimpleGrantedAuthority(ROLE_SYSTEM)));
        return playgroundUser;
    }
}
