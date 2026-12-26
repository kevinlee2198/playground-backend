---
name: springboot-security
description: Spring Security 7 patterns for this Spring Boot 4 project. Covers Keycloak OAuth2 resource server authentication, Cerbos ABAC authorization, PlaygroundPrincipal, input validation, CSRF/CORS configuration, and secrets management.
---

# Spring Boot Security

Security patterns for this project's Keycloak + Cerbos stack.

## Authentication (Keycloak OAuth2 Resource Server)

This project uses Keycloak as an OAuth2/OIDC provider. Spring Security is configured as a resource server validating JWT Bearer tokens — no custom JWT filter needed.

```java
// SecurityConfiguration, without its error handlers and the smaller permitAll() paths
@Bean
public SecurityFilterChain filterChain(HttpSecurity http) {
    http.csrf(AbstractHttpConfigurer::disable)  // Stateless API, no CSRF
        .addFilterBefore(corsFilter, CsrfFilter.class)
        .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .oauth2ResourceServer(oauth2 -> oauth2.jwt(
            jwt -> jwt.jwtAuthenticationConverter(playgroundPrincipalJwtAuthenticationConverter)))
        .authorizeHttpRequests(authorize -> authorize
            .requestMatchers(HttpMethod.GET, "/graphql").permitAll()
            .requestMatchers(HttpMethod.POST, "/graphql").permitAll()
            .requestMatchers(HttpMethod.GET, "/actuator/**").permitAll()
            .anyRequest().authenticated());
    return http.build();
}
```

The principal is `PlaygroundPrincipal`, injected via `@AuthenticationPrincipal`:

```java
@QueryMapping
public GameGraphQLDto game(@Argument Long id, @AuthenticationPrincipal PlaygroundPrincipal principal) {
    return gameGraphQLDtoFactory.create(gameService.getGameStrict(id, principal));
}
```

User IDs are `Long` (`principal.id()`). Only the security layer reads Keycloak's `sub` claim, to find the account by it.

## Authorization (Cerbos ABAC)

This project uses Cerbos for attribute-based access control. Policies live in `cerbos/policies/`.

```java
// Check permission through PermissionService, which wraps the Cerbos client
SecurityUtil.canUserPerformActionStrict( // throws AccessDeniedException
    permissionService,
    principal,
    CHAT_MESSAGE_RESOURCE_NAME,
    chatRoom,
    PlaygroundResourceAction.SEND,
    chatRoomEnricher(chatRoom.getId()));

// Games: GameActions, which answers from the same rules as Game.can
gameActions.require(Set.of(GameQuestion.ofGame(gameId, Action.UPDATE)), lockedGame, parentLock, principal);
```

Use `@PreAuthorize("isAuthenticated()")` on mutations for basic auth checks, with Cerbos for fine-grained ABAC in service layer.

## Input Validation

Use Bean Validation on DTOs:

```java
public record CreateVolleyballGameInputGraphQLDto(
    @NotNull UUID requestId,
    @NotNull Instant startDate,
    String description,
    @NotNull CreateVolleyballGameMetadataInputGraphQLDto metadata,
    LocationInputGraphQLDto location,
    GameVisibility visibility,
    StatEntryMode statEntryMode
) {}
```

For GraphQL, validation is applied through `@Argument @Valid` or in the service layer.

## SQL Injection Prevention

- Use Spring Data repositories or parameterized `@Query`
- For native queries, use `:param` bindings — never concatenate strings
- Prefer derived query methods (auto-parameterized)

## CORS Configuration

The settings are under `playground.cors` in each profile's `application-*.yaml`. `WebConfiguration` builds the filter from them:

```java
@Bean
public CorsFilter corsFilter() {
    UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
    CorsConfiguration config = configurationProperties.getCors();
    if (!CollectionUtils.isEmpty(config.getAllowedOrigins())
            || !CollectionUtils.isEmpty(config.getAllowedOriginPatterns())) {
        source.registerCorsConfiguration("/api/**", config);
        source.registerCorsConfiguration("/graphql/**", config);
    }
    return new CorsFilter(source);
}
```

## Secrets Management

- No secrets in source code — use env vars
- `application-prod.yaml` holds no secret and no placeholder for one: set the property from the environment, e.g. `SPRING_DATASOURCE_PASSWORD`
- Local dev credentials are in compose files (not committed to prod)

## Security Checklist

- [ ] JWT tokens validated via Keycloak resource server
- [ ] Cerbos policies cover all sensitive operations
- [ ] `@PreAuthorize("isAuthenticated()")` on all mutations
- [ ] All inputs validated
- [ ] No string-concatenated SQL
- [ ] CSRF disabled (stateless API)
- [ ] Secrets externalized
- [ ] Logs free of sensitive data (tokens, passwords)
