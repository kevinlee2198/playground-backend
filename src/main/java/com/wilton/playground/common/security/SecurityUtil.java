package com.wilton.playground.common.security;

import static com.wilton.playground.common.security.SecurityConstants.ROLE_PREFIX;

import com.wilton.playground.common.domain.AbstractAuditingEntity;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionAttribute;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import graphql.GraphQLContext;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.util.StringUtils;

public final class SecurityUtil {
    public static final String PRINCIPAL_CONTEXT_KEY = "principal";

    private static final Logger log = LoggerFactory.getLogger(SecurityUtil.class);

    private static final String BEARER_PREFIX = "Bearer ";
    private static final String USERNAME_CLAIM = "preferred_username";
    private static final String EMAIL_CLAIM = "email";
    private static final String EMAIL_VERIFIED_CLAIM = "email_verified";
    private static final String FIRST_NAME_CLAIM = "given_name";
    private static final String LAST_NAME_CLAIM = "family_name";
    private static final String RESOURCE_ACCESS_CLAIM = "resource_access";

    private static final String ROLE_ANONYMOUS = ROLE_PREFIX + "ANONYMOUS";
    private static final String ROLE_SYSTEM = ROLE_PREFIX + "SYSTEM";

    private SecurityUtil() {}

    public static Optional<PlaygroundPrincipal> getPrincipal() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null) {
            Object principal = authentication.getPrincipal();
            if (principal instanceof PlaygroundPrincipal playgroundPrincipal) {
                return Optional.of(playgroundPrincipal);
            }
        }

        return Optional.empty();
    }

    public static Optional<AuthenticationResult> extractAuthenticationResult(
            String token, JwtDecoder jwtDecoder, Converter<Jwt, AbstractAuthenticationToken> converter) {
        if (!StringUtils.hasText(token)) {
            return Optional.empty();
        }

        String rawToken = token.startsWith(BEARER_PREFIX) ? token.substring(BEARER_PREFIX.length()) : token;

        try {
            Jwt jwt = jwtDecoder.decode(rawToken);
            Authentication authentication = converter.convert(jwt);
            if (authentication != null && authentication.getPrincipal() instanceof PlaygroundPrincipal principal) {
                return Optional.of(new AuthenticationResult(principal, jwt.getExpiresAt()));
            }
        } catch (JwtException e) {
            log.warn("Failed to decode JWT token: {}", e.getMessage());
        }

        return Optional.empty();
    }

    public static Optional<Long> getPrincipalUserId() {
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

    public static boolean isEmailVerified(Jwt principal) {
        return Boolean.TRUE.equals(principal.getClaimAsBoolean(EMAIL_VERIFIED_CLAIM));
    }

    public static String getPrincipalFirstName(Jwt principal) {
        return principal.getClaimAsString(FIRST_NAME_CLAIM);
    }

    public static String getPrincipalLastName(Jwt principal) {
        return principal.getClaimAsString(LAST_NAME_CLAIM);
    }

    public static Set<String> getPrincipalRoles(Jwt principal) {
        Map<String, Object> resourceAccess =
                Objects.requireNonNullElse(principal.getClaimAsMap(RESOURCE_ACCESS_CLAIM), Collections.emptyMap());

        return resourceAccess.values().stream()
                .filter(Objects::nonNull)
                .filter(Map.class::isInstance)
                .map(client -> ((Map<?, ?>) client).get("roles"))
                .filter(List.class::isInstance)
                .flatMap(roles ->
                        ((List<?>) roles).stream().filter(Objects::nonNull).map(Object::toString))
                .collect(Collectors.toSet());
    }

    public static PlaygroundPrincipal getAnonymousUser() {
        return new PlaygroundPrincipal(
                SecurityConstants.ANONYMOUS_USER_ID,
                "",
                "",
                "",
                "",
                "",
                Collections.singleton(new SimpleGrantedAuthority(ROLE_ANONYMOUS)),
                Locale.US,
                new ConcurrentHashMap<>());
    }

    public static PlaygroundPrincipal orAnonymous(PlaygroundPrincipal principal) {
        return Objects.requireNonNullElse(principal, getAnonymousUser());
    }

    public static boolean isSignedIn(PlaygroundPrincipal principal) {
        return principal != null && isSignedIn(principal.id());
    }

    public static boolean isSignedIn(Long userId) {
        return userId != null && !SecurityConstants.ANONYMOUS_USER_ID.equals(userId);
    }

    public static Long signedInId(PlaygroundPrincipal principal) {
        return isSignedIn(principal) ? principal.id() : null;
    }

    public static PlaygroundPrincipal principalIn(GraphQLContext context) {
        return context.get(PRINCIPAL_CONTEXT_KEY) instanceof PlaygroundPrincipal principal ? principal : null;
    }

    public static PlaygroundPrincipal getSystemUser() {
        return new PlaygroundPrincipal(
                SecurityConstants.SYSTEM_USER_ID,
                "",
                "system@playground.com",
                "SYSTEM",
                "SYSTEM",
                "SYSTEM",
                Collections.singleton(new SimpleGrantedAuthority(ROLE_SYSTEM)),
                Locale.US,
                new ConcurrentHashMap<>());
    }

    public static void logDenied(
            Logger logger,
            PlaygroundPrincipal principal,
            String kind,
            Object id,
            PlaygroundResourceAction action,
            String outcome) {
        logger.warn(
                "authz_denied principalId={} kind={} id={} action={} outcome={}",
                principal.id(),
                kind,
                id,
                action,
                outcome);
    }

    public static PermissionActionsOnResource buildPermissionActionsOnResource(
            String resourceName,
            AbstractAuditingEntity<?> entity,
            PlaygroundResourceAction resourceAction,
            ResourceAttributeEnricher enricher) {
        PermissionResource.Builder builder = PermissionResource.builder().kind(resourceName);
        if (entity != null && entity.getId() != null) {
            builder.id(entity.getId().toString());
        }
        builder.attributes(enricher.enrich());
        return new PermissionActionsOnResource(builder.build(), resourceAction);
    }

    /**
     * Checks whether the given principal may perform the action on the given entity. All resource
     * attributes are supplied by the enricher. Throws {@link AccessDeniedException} if the action is
     * not allowed.
     *
     * @param permissionService    the service used to invoke the Cerbos authorization check
     * @param playgroundPrincipal  the authenticated user
     * @param resourceName         the Cerbos resource kind
     * @param entity               the entity being acted upon; may be null for CREATE checks
     * @param resourceAction       the action being checked
     * @param enricher             supplies the complete set of resource attributes for the Cerbos check
     * @throws AccessDeniedException if the action is denied
     */
    public static <T extends AbstractAuditingEntity<?>> void canUserPerformActionStrict(
            PermissionService permissionService,
            PlaygroundPrincipal playgroundPrincipal,
            String resourceName,
            T entity,
            PlaygroundResourceAction resourceAction,
            ResourceAttributeEnricher enricher)
            throws AccessDeniedException {
        canUserPerformActionStrict(
                permissionService,
                convertPlaygroundUserToPermissionPrincipal(playgroundPrincipal),
                resourceName,
                entity,
                resourceAction,
                enricher);
    }

    /**
     * Checks whether the given principal may perform the action on the given entity. All resource
     * attributes are supplied by the enricher. Returns {@code false} instead of throwing if the
     * action is denied.
     *
     * @param permissionService    the service used to invoke the Cerbos authorization check
     * @param playgroundPrincipal  the authenticated user
     * @param resourceName         the Cerbos resource kind
     * @param entity               the entity being acted upon; may be null for CREATE checks
     * @param resourceAction       the action being checked
     * @param enricher             supplies the complete set of resource attributes for the Cerbos check
     * @return {@code true} if the action is allowed, {@code false} otherwise
     */
    public static <T extends AbstractAuditingEntity<?>> boolean canUserPerformAction(
            PermissionService permissionService,
            PlaygroundPrincipal playgroundPrincipal,
            String resourceName,
            T entity,
            PlaygroundResourceAction resourceAction,
            ResourceAttributeEnricher enricher) {
        return canUserPerformAction(
                permissionService,
                convertPlaygroundUserToPermissionPrincipal(playgroundPrincipal),
                resourceName,
                entity,
                resourceAction,
                enricher);
    }

    /**
     * Variant of {@link #canUserPerformActionStrict(PermissionService, PlaygroundPrincipal, String,
     * AbstractAuditingEntity, PlaygroundResourceAction, ResourceAttributeEnricher)} for callers that
     * build a principal carrying extra attributes (e.g. core's group-aware game principal).
     *
     * @throws AccessDeniedException if the action is denied
     */
    public static <T extends AbstractAuditingEntity<?>> void canUserPerformActionStrict(
            PermissionService permissionService,
            PermissionPrincipal permissionPrincipal,
            String resourceName,
            T entity,
            PlaygroundResourceAction resourceAction,
            ResourceAttributeEnricher enricher)
            throws AccessDeniedException {
        if (!canUserPerformAction(
                permissionService, permissionPrincipal, resourceName, entity, resourceAction, enricher)) {
            throw new AccessDeniedException("User cannot " + resourceAction + " on " + resourceName);
        }
    }

    public static <T extends AbstractAuditingEntity<?>> boolean canUserPerformAction(
            PermissionService permissionService,
            PermissionPrincipal permissionPrincipal,
            String resourceName,
            T entity,
            PlaygroundResourceAction resourceAction,
            ResourceAttributeEnricher enricher) {
        return permissionService
                .hasPermission(
                        permissionPrincipal,
                        buildPermissionActionsOnResource(resourceName, entity, resourceAction, enricher))
                .get(resourceAction);
    }

    public static PermissionPrincipal convertPlaygroundUserToPermissionPrincipal(
            PlaygroundPrincipal playgroundPrincipal) {
        if (playgroundPrincipal == null) {
            return PermissionPrincipal.builder()
                    .id("")
                    .roles(Collections.emptySet())
                    .build();
        }
        return PermissionPrincipal.builder()
                .id(Objects.toString(playgroundPrincipal.id(), ""))
                .roles(playgroundPrincipal.authorities().stream()
                        .map(GrantedAuthority::getAuthority)
                        .filter(authority -> authority.startsWith(ROLE_PREFIX))
                        .map(authority -> authority.replaceFirst(ROLE_PREFIX, ""))
                        .map(String::toLowerCase)
                        .collect(Collectors.toSet()))
                .build();
    }

    /**
     * Builds a {@link PermissionPrincipal} from the given {@link PlaygroundPrincipal}, enriched with
     * the set of blocked user IDs from the given {@link BlockedUserContext}. If the context is null or
     * holds no blocked user IDs, the principal is returned without a {@code blocked_user_ids} attribute.
     *
     * @param principal           the authenticated user
     * @param blockedUserContext  the blocked-user context for the current request (may be null)
     * @return a {@link PermissionPrincipal} with optional {@code blocked_user_ids} attribute
     */
    public static PermissionPrincipal buildPrincipalWithBlockedIds(
            PlaygroundPrincipal principal, BlockedUserContext blockedUserContext) {
        Set<Long> blockedUserIds =
                BlockedUserContext.orEmpty(blockedUserContext).getBlockedUserIds();
        PermissionPrincipal permPrincipal = convertPlaygroundUserToPermissionPrincipal(principal);
        if (!blockedUserIds.isEmpty()) {
            return PermissionPrincipal.builder()
                    .id(permPrincipal.getId())
                    .roles(permPrincipal.getRoles())
                    .attributes(Map.of(
                            "blocked_user_ids",
                            PermissionAttribute.listValue(blockedUserIds.stream()
                                    .map(id -> PermissionAttribute.stringValue(id.toString()))
                                    .toList())))
                    .build();
        }
        return permPrincipal;
    }
}
