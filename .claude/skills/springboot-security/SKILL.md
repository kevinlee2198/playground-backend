---
name: springboot-security
description: Spring Security 7 patterns for this Spring Boot 4 project. Covers Keycloak OAuth2 resource server authentication, Cerbos ABAC authorization, PlaygroundPrincipal, input validation, CSRF/CORS configuration, and secrets management.
---

# Spring Boot Security

Security patterns for this project's Keycloak + Cerbos stack.

## Authentication (Keycloak OAuth2 Resource Server)

This project uses Keycloak as an OAuth2/OIDC provider. Spring Security is configured as a resource server validating JWT Bearer tokens — no custom JWT filter needed.

```java
@Bean
SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
    return http
        .csrf(csrf -> csrf.disable())  // Stateless API, no CSRF
        .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .oauth2ResourceServer(oauth2 -> oauth2.jwt(Customizer.withDefaults()))
        .authorizeHttpRequests(auth -> auth
            .requestMatchers("/graphql").permitAll()
            .requestMatchers("/actuator/health").permitAll()
            .anyRequest().authenticated())
        .build();
}
```

The principal is `PlaygroundPrincipal`, injected via `@AuthenticationPrincipal`:

```java
@QueryMapping
public GameGraphQLDto game(@Argument Long id, @AuthenticationPrincipal PlaygroundPrincipal principal) {
    return gameService.getGameStrict(id, principal);
}
```

User IDs are strings (JWT `sub` claim from Keycloak).

## Authorization (Cerbos ABAC)

This project uses Cerbos for attribute-based access control. Policies live in `cerbos/policies/`.

```java
// Check permission via Cerbos SDK
CerbosBlockingClient cerbos = new CerbosClientBuilder("localhost:3593").withPlaintext().buildBlockingClient();

CheckResult result = cerbos.check(
    Principal.newInstance(principal.getId(), "user")
        .withAttribute("role", Value.stringValue(principal.getRole())),
    Resource.newInstance("game", String.valueOf(gameId))
        .withAttribute("createdBy", Value.stringValue(game.getCreatedBy())),
    "update"
);

if (!result.isAllowed("update")) {
    throw new AccessDeniedException("Not allowed to update this game");
}
```

Use `@PreAuthorize("isAuthenticated()")` on mutations for basic auth checks, with Cerbos for fine-grained ABAC in service layer.

## Input Validation

Use Bean Validation on DTOs:

```java
public record CreateGameInputGraphQLDto(
    @NotBlank @Size(max = 200) String title,
    @NotNull SportType sportType,
    @FutureOrPresent Instant scheduledDate
) {}
```

For GraphQL, validation is applied through `@Argument @Valid` or in the service layer.

## SQL Injection Prevention

- Use Spring Data repositories or parameterized `@Query`
- For native queries, use `:param` bindings — never concatenate strings
- Prefer derived query methods (auto-parameterized)

## CORS Configuration

```java
@Bean
CorsConfigurationSource corsConfigurationSource() {
    CorsConfiguration config = new CorsConfiguration();
    config.setAllowedOrigins(List.of("https://app.example.com"));
    config.setAllowedMethods(List.of("GET", "POST"));
    config.setAllowedHeaders(List.of("Authorization", "Content-Type"));
    config.setAllowCredentials(true);
    UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
    source.registerCorsConfiguration("/**", config);
    return source;
}
```

## Secrets Management

- No secrets in source code — use env vars or Spring Cloud Vault
- `application.yml` uses `${DB_PASSWORD}` placeholders for production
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
