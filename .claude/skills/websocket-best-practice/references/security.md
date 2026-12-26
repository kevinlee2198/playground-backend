# WebSocket Security — Spring GraphQL

> Reference for: WebSocket authentication and authorization patterns
> Load when: Implementing WebSocket auth, debugging auth failures, configuring interceptors

## Authentication Architecture

WebSocket connections cannot send custom HTTP headers after the initial handshake. Authentication happens via the `connection_init` message in the graphql-ws protocol.

```
1. Client connects: ws://localhost:8080/graphql
   └── HTTP Upgrade handshake (no auth headers needed)

2. Client sends connection_init:
   { "type": "connection_init",
     "payload": { "Authorization": "Bearer <JWT>" } }
   └── AuthenticationGraphQlInterceptor validates JWT

3. Server sends connection_ack, with the connection_init payload sent back:
   { "type": "connection_ack",
     "payload": { "Authorization": "Bearer <JWT>" } }
   └── Principal stored in WebSocket session

4. All subsequent operations use the stored principal
```

## AuthenticationGraphQlInterceptor

This single class handles both HTTP and WebSocket authentication by implementing both interfaces:

```java
@Component
public class AuthenticationGraphQlInterceptor
        implements WebGraphQlInterceptor, WebSocketGraphQlInterceptor {

    // Shortened: no logging, no MDC; putPrincipalInContext puts the principal and the
    // BlockedUserContext into the GraphQL context, where @ContextValue reads them

    @Override
    public Mono<WebGraphQlResponse> intercept(WebGraphQlRequest request, Chain chain) {
        if (request instanceof WebSocketGraphQlRequest wsRequest) {
            // --- WebSocket operations (each subscription/query over WS) ---
            Object principal = wsRequest.getSessionInfo().getAttributes().get(PRINCIPAL_KEY);
            if (principal instanceof PlaygroundPrincipal sessionPrincipal) {
                PlaygroundPrincipal operationPrincipal = sessionPrincipal.withEmptyAttributes();
                // A SecurityContext of its own for this operation, so that
                // @PreAuthorize and @AuthenticationPrincipal work
                SecurityContext operationContext = new SecurityContextImpl(new PreAuthenticatedAuthenticationToken(
                    operationPrincipal, null, operationPrincipal.authorities()));
                SecurityContextHolder.setContext(operationContext);
                putPrincipalInContext(request, operationPrincipal);
                return chain.next(request)
                    .contextWrite(ctx -> ctx.put(SecurityContext.class.getName(), operationContext));
            }
            putPrincipalInContext(request, SecurityUtil.getAnonymousUser());
        } else {
            // --- HTTP (queries/mutations): the Spring Security filter chain has set the principal ---
            SecurityUtil.getPrincipal().ifPresent(principal -> putPrincipalInContext(request, principal));
        }
        return chain.next(request);
    }

    // --- WebSocket connection_init ---
    @Override
    public Mono<Object> handleConnectionInitialization(
            WebSocketSessionInfo sessionInfo,
            Map<String, Object> connectionInitPayload) {
        // Without a valid token the connection is still accepted, as anonymous
        if (connectionInitPayload.get("Authorization") instanceof String token) {
            SecurityUtil.extractAuthenticationResult(token, jwtDecoder, converter).ifPresent(result -> {
                sessionInfo.getAttributes().put(PRINCIPAL_KEY, result.principal());
                if (result.tokenExpiry() != null) {
                    expiryScheduler.scheduleExpiry(sessionInfo.getId(), result.tokenExpiry());
                }
            });
        }
        return Mono.just(connectionInitPayload);
    }
}
```

## Security Configuration for WebSocket

The `/graphql` endpoint must be `permitAll()` in the `SecurityFilterChain` because:
- The WebSocket upgrade handshake is an HTTP GET to `/graphql`
- Auth happens at the graphql-ws protocol level (connection_init), not HTTP level
- Queries that don't require auth (public data) need to work without a token

```java
.authorizeHttpRequests(authorize -> authorize
    .requestMatchers(HttpMethod.GET, "/graphql").permitAll()
    .requestMatchers(HttpMethod.POST, "/graphql").permitAll()
    // ...
)
```

## Subscription Authorization

Require authentication on a subscription to the person's own events:

```java
@PreAuthorize("isAuthenticated()")
@SubscriptionMapping
public Flux<ChatEventGraphQLDto> chatEvents(
        @AuthenticationPrincipal PlaygroundPrincipal principal) {
    // principal is guaranteed non-null due to @PreAuthorize
    return eventPublisher.events(principal)
        .map(event -> conversionService.convert(event, ChatEventGraphQLDto.class));
}
```

For resource-level authorization (e.g., only who may see a game can subscribe, signed in or not):

```java
@SubscriptionMapping
public Flux<GameSubscriptionEventGraphQLDto> gameEvents(
        @Argument Long gameId,
        @AuthenticationPrincipal PlaygroundPrincipal principal) {
    principal = Objects.requireNonNullElse(principal, SecurityUtil.getAnonymousUser());
    // Verify the user has access to this game
    gameService.getGame(gameId, principal)
        .orElseThrow(() -> new AccessDeniedException("Game not found or not accessible"));
    return gameEventPublisher.subscribe(gameId)
        .map(event -> conversionService.convert(event, GameSubscriptionEventGraphQLDto.class));
}
```

## Token Expiration

JWT tokens can expire during a long-lived WebSocket connection. This project validates the token once at `connection_init`, and `WebSocketExpiryScheduler` closes the session with code 4403 when that token expires. The client then reconnects with a fresh token.

## Common Auth Issues

| Symptom | Cause | Fix |
|---------|-------|-----|
| Connected, but treated as anonymous | JWT missing, expired or invalid at `connection_init` | Client should refresh token before connecting |
| `@AuthenticationPrincipal` is null | Interceptor not propagating session principal | Check `WebSocketGraphQlInterceptor` implementation |
| Connection closed with 4403 | The JWT expired | Reconnect with a fresh token |
| `@PreAuthorize` refuses the operation | Principal not in SecurityContext | Ensure interceptor sets SecurityContext for each WS operation |
| Connection drops silently | An idle connection was cut | Check `spring.graphql.websocket.keep-alive`: the server pings at that interval |
