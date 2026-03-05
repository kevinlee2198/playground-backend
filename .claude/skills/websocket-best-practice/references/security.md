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

3. Server sends connection_ack:
   { "type": "connection_ack" }
   └── Principal stored in WebSocket session

4. All subsequent operations use the stored principal
```

## AuthenticationGraphQlInterceptor

This single class handles both HTTP and WebSocket authentication by implementing both interfaces:

```java
@Component
public class AuthenticationGraphQlInterceptor
        implements WebGraphQlInterceptor, WebSocketGraphQlInterceptor {

    private final JwtDecoder jwtDecoder;

    @Autowired
    public AuthenticationGraphQlInterceptor(JwtDecoder jwtDecoder) {
        this.jwtDecoder = jwtDecoder;
    }

    // --- HTTP (queries/mutations) ---
    @Override
    public Mono<WebGraphQlResponse> intercept(WebGraphQlRequest request, Chain chain) {
        // Extract principal from SecurityContext (already set by Spring Security filter chain)
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof PlaygroundPrincipal principal) {
            request.configureExecutionInput((input, builder) ->
                builder.graphQLContext(ctx -> ctx.put("principal", principal)).build()
            );
        }
        return chain.next(request);
    }

    // --- WebSocket connection_init ---
    @Override
    public Mono<Object> handleConnectionInitialization(
            WebSocketSessionInfo sessionInfo,
            Map<String, Object> connectionInitPayload) {
        String authHeader = (String) connectionInitPayload.get("Authorization");
        if (authHeader != null && authHeader.startsWith("Bearer ")) {
            String token = authHeader.substring(7);
            try {
                Jwt jwt = jwtDecoder.decode(token);
                PlaygroundPrincipal principal = PlaygroundPrincipal.from(jwt);
                sessionInfo.getAttributes().put("principal", principal);
            } catch (JwtException e) {
                return Mono.error(new RuntimeException("Invalid token"));
            }
        }
        return Mono.just(Collections.emptyMap());
    }

    // --- WebSocket operations (each subscription/query over WS) ---
    @Override
    public Mono<WebGraphQlResponse> intercept(WebGraphQlRequest request, Chain chain) {
        // Propagate session principal into SecurityContext and GraphQL context
        // so @PreAuthorize and @AuthenticationPrincipal work
        Map<String, Object> attributes = /* get session attributes */;
        PlaygroundPrincipal principal = (PlaygroundPrincipal) attributes.get("principal");
        if (principal != null) {
            // Set SecurityContext for @PreAuthorize
            SecurityContext context = SecurityContextHolder.createEmptyContext();
            context.setAuthentication(new PreAuthenticatedAuthenticationToken(
                principal, null, principal.getAuthorities()));
            SecurityContextHolder.setContext(context);

            // Set GraphQL context for @AuthenticationPrincipal
            request.configureExecutionInput((input, builder) ->
                builder.graphQLContext(ctx -> ctx.put("principal", principal)).build()
            );
        }
        return chain.next(request);
    }
}
```

## Security Configuration for WebSocket

The `/graphql` endpoint must be `permitAll()` in the `SecurityFilterChain` because:
- The WebSocket upgrade handshake is an HTTP GET to `/graphql`
- Auth happens at the graphql-ws protocol level (connection_init), not HTTP level
- Queries that don't require auth (public data) need to work without a token

```java
.authorizeHttpRequests(auth -> auth
    .requestMatchers("/graphql").permitAll()
    // ...
)
```

## Subscription Authorization

Always require authentication on subscriptions:

```java
@PreAuthorize("isAuthenticated()")
@SubscriptionMapping
public Flux<ChatEventGraphQLDto> chatEvents(
        @AuthenticationPrincipal PlaygroundPrincipal principal) {
    // principal is guaranteed non-null due to @PreAuthorize
    return chatEventPublisher.subscribe(principal.getId())
        .map(event -> conversionService.convert(event, ChatEventGraphQLDto.class));
}
```

For resource-level authorization (e.g., only chat room members can subscribe):

```java
@PreAuthorize("isAuthenticated()")
@SubscriptionMapping
public Flux<GameScoreEventGraphQLDto> gameScoreEvents(
        @Argument Long gameId,
        @AuthenticationPrincipal PlaygroundPrincipal principal) {
    // Verify the user has access to this game
    gameService.verifyAccess(gameId, principal);
    return gameScoreEventPublisher.subscribe(gameId)
        .map(event -> /* convert */);
}
```

## Token Expiration

JWT tokens can expire during a long-lived WebSocket connection. Options:

1. **Accept it**: For short-lived sessions, the token validated at `connection_init` is sufficient
2. **Periodic re-auth**: Client disconnects and reconnects with a fresh token
3. **Token refresh over WS**: Client sends a new `connection_init` (not standard in graphql-ws)

Currently this project validates the token once at connection_init and trusts the session for its lifetime.

## Common Auth Issues

| Symptom | Cause | Fix |
|---------|-------|-----|
| `connection_init` rejected | JWT expired or invalid | Client should refresh token before connecting |
| `@AuthenticationPrincipal` is null | Interceptor not propagating session principal | Check `WebSocketGraphQlInterceptor` implementation |
| `@PreAuthorize` throws 403 | Principal not in SecurityContext | Ensure interceptor sets SecurityContext for each WS operation |
| Connection drops silently | Server keep-alive timeout | Configure `spring.graphql.websocket.keep-alive.interval` |
