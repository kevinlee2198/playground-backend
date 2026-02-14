package com.wilton.playground.common.security;

import static com.wilton.playground.common.security.PlaygroundPrincipalJwtAuthenticationConverter.ROLE_PREFIX;

import com.wilton.playground.common.domain.AbstractAuditingEntity;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.*;
import com.wilton.playground.user.PlaygroundPrincipal;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.util.StringUtils;

/**
 * Utility class for Spring Security.
 */
public final class SecurityUtil {
    private static final Logger log = LoggerFactory.getLogger(SecurityUtil.class);

    private static final String BEARER_PREFIX = "Bearer ";
    private static final String USERNAME_CLAIM = "preferred_username";
    private static final String EMAIL_CLAIM = "email";
    private static final String FIRST_NAME_CLAIM = "given_name";
    private static final String LAST_NAME_CLAIM = "family_name";
    private static final String RESOURCE_ACCESS_CLAIM = "resource_access";

    private static final String ROLE_ANONYMOUS = "ROLE-ANONYMOUS";
    private static final String ROLE_SYSTEM = "ROLE-SYSTEM";

    private SecurityUtil() {}

    public static Optional<PlaygroundPrincipal> getPrincipal() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null) {
            Object principal = authentication.getPrincipal();
            if (principal instanceof PlaygroundPrincipal) {
                return Optional.of((PlaygroundPrincipal) principal);
            }
        }

        return Optional.empty();
    }

    public static Optional<PlaygroundPrincipal> extractPrincipalFromToken(
            String token, JwtDecoder jwtDecoder, PlaygroundPrincipalJwtAuthenticationConverter converter) {
        if (!StringUtils.hasText(token)) {
            return Optional.empty();
        }

        String rawToken = token.startsWith(BEARER_PREFIX) ? token.substring(BEARER_PREFIX.length()) : token;

        try {
            Jwt jwt = jwtDecoder.decode(rawToken);
            Authentication authentication = converter.convert(jwt);
            if (authentication != null && authentication.getPrincipal() instanceof PlaygroundPrincipal principal) {
                return Optional.of(principal);
            }
        } catch (JwtException e) {
            log.warn("Failed to decode JWT from WebSocket connection_init: {}", e.getMessage());
        }

        return Optional.empty();
    }

    public static Optional<String> getPrincipalSubject() {
        return getPrincipal().map(PlaygroundPrincipal::id);
    }

    public static String getPrincipalUsername(Jwt principal) {
        return principal.getClaimAsString(USERNAME_CLAIM);
    }

    public static Optional<String> getPrincipalEmail() {
        return getPrincipal().map(PlaygroundPrincipal::email);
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

    public static PlaygroundPrincipal getAnonymousUser() {
        return new PlaygroundPrincipal(
                "anonymous",
                "",
                "",
                "",
                "",
                "",
                Collections.singleton(new SimpleGrantedAuthority(ROLE_ANONYMOUS)),
                Locale.US);
    }

    public static PlaygroundPrincipal getSystemUser() {
        return new PlaygroundPrincipal(
                "SYSTEM",
                "",
                "system@playground.com",
                "SYSTEM",
                "SYSTEM",
                "SYSTEM",
                Collections.singleton(new SimpleGrantedAuthority(ROLE_SYSTEM)),
                Locale.US);
    }

    public static PermissionActionsOnResource buildPermissionActionsOnResource(
            String resourceName, AbstractAuditingEntity<?> entity, PlaygroundResourceAction resourceAction) {
        PermissionResource.Builder builder = PermissionResource.builder().kind(resourceName);
        if (entity != null && entity.getId() != null) {
            builder.id(entity.getId().toString());
        }
        if (entity != null && StringUtils.hasLength(entity.getCreatedBy())) {
            builder.attributes(
                    Collections.singletonMap("owner", PermissionAttribute.stringValue(entity.getCreatedBy())));
        }
        return new PermissionActionsOnResource(builder.build(), resourceAction);
    }

    public static <T extends AbstractAuditingEntity<?>> void canUserPerformActionStrict(
            PermissionService permissionService,
            PlaygroundPrincipal playgroundPrincipal,
            String resourceName,
            T entity,
            PlaygroundResourceAction resourceAction)
            throws AccessDeniedException {
        if (!canUserPerformAction(permissionService, playgroundPrincipal, resourceName, entity, resourceAction)) {
            throw new AccessDeniedException("User cannot " + resourceAction + " on " + resourceName);
        }
    }

    public static <T extends AbstractAuditingEntity<?>> boolean canUserPerformAction(
            PermissionService permissionService,
            PlaygroundPrincipal playgroundPrincipal,
            String resourceName,
            T entity,
            PlaygroundResourceAction resourceAction) {
        return permissionService
                .hasPermission(
                        convertPlaygroundUserToPermissionPrincipal(playgroundPrincipal),
                        buildPermissionActionsOnResource(resourceName, entity, resourceAction))
                .get(resourceAction);
    }

    public static <T, E extends AbstractAuditingEntity<T>> List<E> filterEntities(
            PermissionService permissionService,
            PlaygroundPrincipal playgroundPrincipal,
            String resourceName,
            List<E> entities,
            PlaygroundResourceAction resourceAction) {

        List<PermissionActionsOnResource> actionsOnResources = entities.stream()
                .map(entity -> buildPermissionActionsOnResource(resourceName, entity, resourceAction))
                .toList();

        Map<String, E> entityIdMap = entities.stream()
                .collect(Collectors.toMap(entity -> entity.getId().toString(), Function.identity()));

        return permissionService
                .hasPermission(convertPlaygroundUserToPermissionPrincipal(playgroundPrincipal), actionsOnResources)
                .entrySet()
                .stream()
                .filter(entry -> entry.getValue().values().stream().noneMatch(Boolean.FALSE::equals))
                .map(entry -> entityIdMap.get(entry.getKey().getId()))
                .filter(Objects::nonNull)
                .toList();
    }

    public static PermissionPrincipal convertPlaygroundUserToPermissionPrincipal(
            PlaygroundPrincipal playgroundPrincipal) {
        return PermissionPrincipal.builder()
                .id(Objects.requireNonNullElse(playgroundPrincipal.id(), ""))
                .roles(
                        playgroundPrincipal == null
                                ? Collections.emptySet()
                                : playgroundPrincipal.authorities().stream()
                                        .map(GrantedAuthority::getAuthority)
                                        .map(authority -> authority.replaceFirst(ROLE_PREFIX, ""))
                                        .map(String::toLowerCase)
                                        .collect(Collectors.toSet()))
                .build();
    }
}
