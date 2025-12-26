package com.wilton.playground.common.security;

import static com.wilton.playground.common.security.PlaygroundUserJwtAuthenticationConverter.ROLE_PREFIX;

import com.wilton.playground.common.domain.AbstractAuditingEntity;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.*;
import com.wilton.playground.user.domain.PlaygroundUser;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.util.StringUtils;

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
            PlaygroundUser playgroundUser,
            String resourceName,
            T entity,
            PlaygroundResourceAction resourceAction)
            throws AccessDeniedException {
        if (!canUserPerformAction(permissionService, playgroundUser, resourceName, entity, resourceAction)) {
            throw new AccessDeniedException("User cannot " + resourceAction + " on " + resourceName);
        }
    }

    public static <T extends AbstractAuditingEntity<?>> boolean canUserPerformAction(
            PermissionService permissionService,
            PlaygroundUser playgroundUser,
            String resourceName,
            T entity,
            PlaygroundResourceAction resourceAction) {
        return permissionService
                .hasPermission(
                        convertPlaygroundUserToPermissionPrincipal(playgroundUser),
                        buildPermissionActionsOnResource(resourceName, entity, resourceAction))
                .get(resourceAction);
    }

    public static <T, E extends AbstractAuditingEntity<T>> List<E> filterEntities(
            PermissionService permissionService,
            PlaygroundUser playgroundUser,
            String resourceName,
            List<E> entities,
            PlaygroundResourceAction resourceAction) {

        List<PermissionActionsOnResource> actionsOnResources = entities.stream()
                .map(entity -> buildPermissionActionsOnResource(resourceName, entity, resourceAction))
                .toList();

        Map<String, E> entityIdMap = entities.stream()
                .collect(Collectors.toMap(entity -> entity.getId().toString(), Function.identity()));

        return permissionService
                .hasPermission(convertPlaygroundUserToPermissionPrincipal(playgroundUser), actionsOnResources)
                .entrySet()
                .stream()
                .filter(entry -> entry.getValue().values().stream().noneMatch(Boolean.FALSE::equals))
                .map(entry -> entityIdMap.get(entry.getKey().getId()))
                .filter(Objects::nonNull)
                .toList();
    }

    private static PermissionPrincipal convertPlaygroundUserToPermissionPrincipal(PlaygroundUser playgroundUser) {
        return PermissionPrincipal.builder()
                .id(playgroundUser == null ? "" : playgroundUser.getId())
                .roles(
                        playgroundUser == null
                                ? Collections.emptySet()
                                : playgroundUser.getAuthorities().stream()
                                        .map(GrantedAuthority::getAuthority)
                                        .map(authority -> authority.replaceFirst(ROLE_PREFIX, ""))
                                        .map(String::toLowerCase)
                                        .collect(Collectors.toSet()))
                .build();
    }
}
