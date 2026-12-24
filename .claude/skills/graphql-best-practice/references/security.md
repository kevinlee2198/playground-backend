# GraphQL Security — Spring GraphQL

> Reference for: Security patterns in this Spring Boot 4 GraphQL project
> Load when: Implementing authentication in GraphQL, authorization on operations, query safety

## Authentication Flow

### HTTP Requests (Queries/Mutations)

1. Client sends `Authorization: Bearer <JWT>` header with GraphQL request
2. Spring Security's OAuth2 resource server validates the JWT against Keycloak
3. `PlaygroundPrincipalJwtAuthenticationConverter` extracts `PlaygroundPrincipal` from the JWT `sub` claim
4. `AuthenticationGraphQlInterceptor` (implements `WebGraphQlInterceptor`) propagates the principal into GraphQL execution context
5. Controllers access it via `@AuthenticationPrincipal PlaygroundPrincipal principal`

### WebSocket Requests (Subscriptions)

1. Client establishes WebSocket connection to `ws://localhost:8080/graphql`
2. Client sends `connection_init` message with `{ "Authorization": "Bearer <JWT>" }` payload
3. `AuthenticationGraphQlInterceptor` (also implements `WebSocketGraphQlInterceptor`) handles `handleConnectionInitialization`:
   - Extracts JWT from `connectionInitPayload.get("Authorization")`
   - Decodes token using `JwtDecoder`
   - Converts to `PlaygroundPrincipal`
   - Stores in WebSocket session attributes
4. For each subsequent GraphQL operation over the WebSocket, the interceptor propagates the session principal into `SecurityContext` and GraphQL context
5. `@PreAuthorize` and `@AuthenticationPrincipal` work the same as HTTP requests

## Authorization Layers

### GraphQL Layer — @PreAuthorize

Use `@PreAuthorize("isAuthenticated()")` on mutations and subscriptions:

```java
@PreAuthorize("isAuthenticated()")
@MutationMapping
public CreateGameResponseGraphQLDto createGame(
        @Argument CreateGameInputGraphQLDto input,
        @AuthenticationPrincipal PlaygroundPrincipal principal) {
    // ...
}

@PreAuthorize("isAuthenticated()")
@SubscriptionMapping
public Flux<ChatEventGraphQLDto> chatEvents(
        @AuthenticationPrincipal PlaygroundPrincipal principal) {
    // ...
}
```

Queries may be public or authenticated depending on the use case.

### Service Layer — Cerbos ABAC

Fine-grained authorization happens in the service layer via Cerbos:

```java
// Service checks Cerbos for resource-level permissions
public Game updateGame(Long id, UpdateGameRequest request, PlaygroundPrincipal principal) {
    GameEntity game = gameRepository.findById(id).orElseThrow();
    cerbosService.checkPermission(principal, game, "update"); // throws AccessDeniedException
    // ... update logic
}
```

See the `cerbos-patterns` skill for policy design.

## Security Configuration

```java
@Bean
SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
    return http
        .csrf(csrf -> csrf.disable())  // Stateless API
        .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .oauth2ResourceServer(oauth2 -> oauth2.jwt(Customizer.withDefaults()))
        .authorizeHttpRequests(auth -> auth
            .requestMatchers("/graphql").permitAll()  // Auth handled at GraphQL level
            .requestMatchers("/actuator/health").permitAll()
            .anyRequest().authenticated())
        .build();
}
```

The `/graphql` endpoint is `permitAll()` because:
- WebSocket handshake happens on this endpoint
- Authentication is handled per-operation by `@PreAuthorize` and the interceptor
- Anonymous queries (e.g., public game listings) need to work without a token

## Query Safety

### Depth Limiting

Prevent deeply nested queries that could cause excessive resolution:

```yaml
# application.yml
spring:
  graphql:
    execution:
      max-depth: 10
```

### Introspection

Disable introspection in production:

```yaml
spring:
  graphql:
    schema:
      introspection:
        enabled: false  # production
```

Keep enabled for local/dev (GraphiQL needs it).

## Error Handling

GraphQL errors should not leak internal details:

- In a converted mutation, a domain exception extends `RefusedException` or `InputException`, or is a `RateLimitedException`, and becomes `RefusedError`, `InputError` or `RateLimitedError` in the union. The controller does not catch it. `UnconvertedMutations` lists the mutations that still catch and map their own.
- `AccessDeniedException` → `RefusedError` in a converted mutation, a `FORBIDDEN` error elsewhere (the statistics saves answer `NotAllowedError` in their union), and `UNAUTHORIZED` only when the caller is not signed in.
- Unexpected exceptions → generic error message, details logged server-side only
- Never expose stack traces, SQL errors, or internal class names in GraphQL responses

## Best Practices

1. **Always require auth on mutations and subscriptions** — use `@PreAuthorize("isAuthenticated()")`
2. **Pass `PlaygroundPrincipal` to services** — let services handle resource-level authorization
3. **Don't expose internal IDs or error details** — sanitize error responses
4. **Log security events** — failed auth, denied access, suspicious queries
5. **Use Cerbos for ABAC** — not hardcoded role checks in controllers
