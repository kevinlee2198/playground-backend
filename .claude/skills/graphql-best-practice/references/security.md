# GraphQL Security — Spring GraphQL

> Reference for: Security patterns in this Spring Boot 4 GraphQL project
> Load when: Implementing authentication in GraphQL, authorization on operations, query safety

## Authentication Flow

### HTTP Requests (Queries/Mutations)

1. Client sends `Authorization: Bearer <JWT>` header with GraphQL request
2. Spring Security's OAuth2 resource server validates the JWT against Keycloak
3. `PlaygroundPrincipalJwtAuthenticationConverter` finds the account by the JWT `sub` claim and builds its `PlaygroundPrincipal`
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

Use `@PreAuthorize("isAuthenticated()")` on mutations and subscriptions (`gameEvents` has none, because anyone who may see a game may watch it):

```java
@PreAuthorize("isAuthenticated()")
@MutationMapping
public Object createGame(
        @Argument @Valid CreateGameInputGraphQLDto input,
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
@Transactional
public Game updateGame(UpdateGameRequest request, PlaygroundPrincipal principal) {
    GameParentLock parentLock = gameWriteGate.lockParentsOf(List.of(request.getId()));
    Game locked = gameRepository
        .findWithLockById(request.getId())
        .orElseThrow(() -> new ResourceNotFoundException("game", "id", request.getId()));
    parentLock.requireCovers(locked);
    Game game = getGameStrict(request.getId(), principal); // refuses a game the caller may not read
    gameActions.require(Set.of(GameQuestion.ofGame(request.getId(), Action.UPDATE)), locked, parentLock, principal);
    // ... update logic
}
```

`GameActions` answers for games, from the same rules as `Game.can`. Other resources are checked with `SecurityUtil.canUserPerformActionStrict`, which throws `AccessDeniedException`.

See the `cerbos-patterns` skill for policy design.

## Security Configuration

```java
// SecurityConfiguration, without its error handlers and the smaller permitAll() paths
@Bean
public SecurityFilterChain filterChain(HttpSecurity http) {
    http.csrf(AbstractHttpConfigurer::disable)  // Stateless API
        .addFilterBefore(corsFilter, CsrfFilter.class)
        .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .oauth2ResourceServer(oauth2 -> oauth2.jwt(
            jwt -> jwt.jwtAuthenticationConverter(playgroundPrincipalJwtAuthenticationConverter)))
        .authorizeHttpRequests(authorize -> authorize
            .requestMatchers(HttpMethod.GET, "/graphql").permitAll()  // Auth handled at GraphQL level
            .requestMatchers(HttpMethod.POST, "/graphql").permitAll()
            .requestMatchers(HttpMethod.GET, "/actuator/**").permitAll()
            .anyRequest().authenticated());
    return http.build();
}
```

The `/graphql` endpoint is `permitAll()` because:
- WebSocket handshake happens on this endpoint
- Authentication is handled per-operation by `@PreAuthorize` and the interceptor
- Anonymous queries (e.g., public game listings) need to work without a token

## Query Safety

### Depth Limiting

This project sets no limit of its own. graphql-java's defaults apply: it refuses a query nested deeper than 100 fields or with more than 100,000 fields (`QueryComplexityLimits`). Spring Boot has no property for a lower limit; graphql-java's `MaxQueryDepthInstrumentation`, registered as a bean, would set one.

### Introspection

Introspection is on in every profile. This property turns it off, for example in production:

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
- `AccessDeniedException` → `RefusedError` in a converted mutation, a `FORBIDDEN` error elsewhere, and `UNAUTHORIZED` only when the caller is not signed in.
- Unexpected exceptions → generic error message, details logged server-side only
- Never expose stack traces, SQL errors, or internal class names in GraphQL responses

## Best Practices

1. **Require auth on mutations, and on subscriptions other than `gameEvents`** — use `@PreAuthorize("isAuthenticated()")`
2. **Pass `PlaygroundPrincipal` to services** — let services handle resource-level authorization
3. **Don't expose internal IDs or error details** — sanitize error responses
4. **Log security events** — failed auth, denied access, suspicious queries
5. **Use Cerbos for ABAC** — not hardcoded role checks in controllers
