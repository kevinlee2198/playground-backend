# WebSocket Authentication Security Review

## Current Implementation

`AuthenticationGraphQlInterceptor` validates the JWT **once** at `connection_init`, stores the `PlaygroundPrincipal` in session attributes, and reuses it for every subsequent subscription message. There is no token expiry enforcement, no re-validation, and no mechanism to close connections when tokens expire or are revoked.

### Key Files

- `src/main/java/com/wilton/playground/configuration/graphql/AuthenticationGraphQlInterceptor.java` — JWT extraction + principal caching
- `src/main/java/com/wilton/playground/common/security/SecurityUtil.java` — Token decoding utility
- `src/main/java/com/wilton/playground/configuration/SecurityConfiguration.java` — HTTP security config (GET /graphql permitted for WS handshake)
- `src/main/resources/application.yaml` — WebSocket path config

### Authentication Flow

1. Client sends `connection_init` with `{ "Authorization": "Bearer <jwt>" }` payload
2. `handleConnectionInitialization` extracts and decodes the JWT via `JwtDecoder`
3. `PlaygroundPrincipal` is stored in `WebSocketSessionInfo.getAttributes()`
4. On every subsequent `subscribe` message, `intercept()` retrieves the cached principal and sets it in `SecurityContextHolder`
5. `@PreAuthorize("isAuthenticated()")` on subscription controllers that require auth checks it at subscribe time
6. Public subscriptions (e.g., game score updates) have no `@PreAuthorize` — anyone can subscribe without a token
7. The principal is **never re-validated** for the lifetime of the connection

**What's correct today**: Per-subscription auth via `@PreAuthorize` is the right pattern. `connection_init` must stay permissive because not all subscriptions require authentication. The auth gate belongs at the subscription level, not the connection level.

**What's missing**: Token lifetime enforcement — once authenticated, the principal is cached indefinitely regardless of JWT expiry.

### Spring's Official Recommendation for GraphQL Auth

Since all GraphQL operations share a single `/graphql` endpoint, URL-based Spring Security (`authorizeHttpRequests`) cannot differentiate between operations. Spring recommends a two-tier approach ([docs](https://docs.spring.io/spring-graphql/reference/security.html)):

1. **Transport level**: `/graphql` as `permitAll()` — already done in `SecurityConfiguration`
2. **Method level**: `@PreAuthorize` / `@Secured` on methods for fine-grained auth

Spring's docs specifically recommend placing `@PreAuthorize` on **service methods** (not controllers), because a single GraphQL request can invoke many resolvers with different auth requirements. This project uses a hybrid approach — `@PreAuthorize("isAuthenticated()")` on controllers for coarse "must be logged in" checks, and Cerbos ABAC in the service layer for fine-grained resource-level authorization. This is a valid pattern.

### `@AuthenticationPrincipal` vs `@ContextValue`

Both are officially supported for accessing the authenticated user in GraphQL resolvers. This project uses:

- `@AuthenticationPrincipal` on `@QueryMapping` / `@MutationMapping` / `@SubscriptionMapping` — reads from `SecurityContextHolder` (ThreadLocal)
- `@ContextValue` on `@BatchMapping` — reads from `GraphQLContext` (propagated by GraphQL Java, not ThreadLocal)

The `@ContextValue` approach for `@BatchMapping` is the safer choice because `GraphQLContext` propagation is handled by GraphQL Java itself, avoiding ThreadLocal issues with virtual threads. The Spring GraphQL docs are unclear about `@AuthenticationPrincipal` support on `@BatchMapping`, but `@ContextValue` is explicitly documented and reliable there.

---

## Industry Comparison

| Platform | Auth at connect | Token expiry enforcement | In-band refresh | Revocation detection |
|----------|:-:|:-:|:-:|:-:|
| **Hasura** | Yes | Yes (closes at `exp`) | No | No |
| **Supabase** | Yes | Yes (channel closes) | Yes (`access_token` msg) | No |
| **Directus** | Yes | Yes (sends error + timeout) | Yes (`auth` msg) | No |
| **Apollo Server** | Yes | No | No | No |
| **graphql-ws default** | Yes | No (server must implement) | No | No |
| **Spring GraphQL** | Yes | No (server must implement) | No | No |
| **This project** | Yes | No | No | No |

This project is at parity with Apollo and raw graphql-ws, but behind Hasura, Supabase, and Directus.

---

## graphql-ws Protocol Constraints

The graphql-ws protocol (sub-protocol: `graphql-transport-ws`) **explicitly forbids** multiple `connection_init` messages — the server closes with `4429: Too many initialisation requests`. Re-authentication is **not** a protocol feature.

### Canonical Token Refresh Pattern (graphql-ws recipes)

The recommended approach from the library author (Denis Badurina / The Guild):

1. **Server** schedules a close at the JWT's `exp` time using close code `4403` (Forbidden)
2. **Client** detects the `4403` close, sets a `shouldRefreshToken` flag
3. **Client** refreshes the token (e.g., via Keycloak), then reconnects
4. **`connectionParams`** (an async factory function) returns the fresh token
5. **Active subscriptions** automatically resubscribe after the new `ConnectionAck`

```javascript
// SERVER: Close when token expires
onConnect: async (ctx) => {
  if (!(await isTokenValid(ctx.connectionParams?.token)))
    return false; // closes with 4403
},
on: {
  connected: (socket) => {
    tokenExpiryTimeout = setTimeout(() => {
      socket.close(CloseCode.Forbidden, 'Forbidden');
    }, getCurrentTokenExpiresIn());
  }
}

// CLIENT: Refresh token on reconnect
connectionParams: async () => {
  if (shouldRefreshToken) {
    await refreshCurrentToken();
    shouldRefreshToken = false;
  }
  return { token: getCurrentToken() };
},
on: {
  closed: (event) => {
    if (event.code === CloseCode.Forbidden) shouldRefreshToken = true;
  }
}
```

### graphql-ws Close Codes

| Code | Name | Meaning |
|------|------|---------|
| 4400 | BadRequest | Invalid message format |
| 4401 | Unauthorized | Subscribed before ConnectionAck |
| 4403 | Forbidden | Auth rejected / token expired (**retryable by clients**) |
| 4408 | ConnectionInitialisationTimeout | Client didn't send `connection_init` in time |
| 4409 | SubscriberAlreadyExists | Duplicate subscription ID |
| 4429 | TooManyInitialisationRequests | Multiple `connection_init` messages |

`4403` is deliberately retryable — graphql-ws clients will attempt to reconnect, giving the `connectionParams` function a chance to refresh the token.

### Ping/Pong

Both `Ping` and `Pong` have optional `payload` fields, but they are designed for **liveness detection**, not auth. No framework implements auth-over-ping/pong.

---

## Client Framework Patterns

### Apollo Client / Apollo Kotlin
- Sends auth via `connectionParams` in `GraphQLWsLink`
- `onConnect` server hook validates; rejects with `false` (closes 4403)
- Token refresh: disconnect/reconnect cycle (same as graphql-ws recipe)
- Apollo Kotlin: `webSocketReopenWhen` lambda for custom reconnection on auth failures
- Recommends "preemptive token refresh 10 seconds before expiration"

### Relay
- No built-in subscription transport — delegates to user-provided `subscribeFn`
- Typically wraps `graphql-ws createClient` with `connectionParams`
- Token refresh follows standard graphql-ws reconnect pattern

### urql
- Uses `subscriptionExchange` wrapping `graphql-ws createClient`
- `@urql/exchange-auth` provides `authExchange` for HTTP operations with automatic token refresh
- `authExchange` does **not** apply to WebSocket subscriptions — subscriptions depend on `connectionParams`

**All three clients converge on the same pattern**: token in `connectionParams`, server-initiated close with `4403`, client reconnects with refreshed token.

---

## Security Risks of Authenticate-Once

| Risk | Severity | Description |
|------|----------|-------------|
| Revoked token stays active | **High** | Disabled account / password reset doesn't kill active subscriptions |
| Extended hijacking window | **High** | Stolen token grants indefinite subscription access |
| Stale permissions | **Medium** | Role/permission changes not reflected in active sessions |
| No logout propagation | **Medium** | Logging out on one device doesn't affect other WS connections |
| Stale user blocks | **Low** | Blocked user context loaded at connect time, not refreshed dynamically |

### OWASP WebSocket Security Recommendations

From the [OWASP WebSocket Security Cheat Sheet](https://cheatsheetseries.owasp.org/cheatsheets/WebSocket_Security_Cheat_Sheet.html):

1. Validate the `Origin` header on every handshake
2. Use token-based authentication (not just cookies)
3. Re-validate user sessions periodically (every 30 minutes)
4. Close WebSocket connections when sessions expire
5. Close all WebSocket connections when users log out
6. Check authorization for each action/message, not just at connection time

---

## Recommendations

### Tier 1 — Implement Now (High Impact)

#### 1. Server-side JWT `exp` enforcement

In `handleConnectionInitialization`, extract the `exp` claim and schedule a delayed close with code `4403`. This bounds the max lifetime of any connection to the token's validity period.

This is what Hasura does and what the graphql-ws recipes recommend.

**Spring constraint**: `WebSocketSessionInfo` does not expose `WebSocketSession.close()` directly — known gap ([spring-graphql#268](https://github.com/spring-projects/spring-graphql/issues/268), [#528](https://github.com/spring-projects/spring-graphql/issues/528)). Likely requires a custom `WebSocketHandler` wrapper or storing a close callback in session attributes during the handshake phase.

#### 2. Enforce auth at the subscription level, not at `connection_init`

Some subscriptions are public (e.g., live game score updates don't require authentication), so rejecting unauthenticated connections at `connection_init` would be wrong. Instead, keep `connection_init` permissive (as it is today) and enforce auth per-subscription via `@PreAuthorize`. The current approach of silently allowing unauthenticated connections and gating at the subscription controller is actually correct for this use case.

What **should** change: if a token is provided but is **invalid** (malformed, expired, bad signature), log a warning (already done) and consider whether to close with `4403` vs. silently ignoring it. Silently ignoring a bad token could mask client-side bugs. A reasonable middle ground: accept the connection but return a GraphQL error on the first authenticated subscription attempt, which is the current behavior.

#### 3. Session registry for forced disconnect

Maintain a `ConcurrentHashMap<userId, Set<WebSocketSession>>` to close all connections on logout/account-disable events. OWASP explicitly recommends this.

### Tier 2 — Implement Soon (Medium Impact)

#### 4. Client-side preemptive reconnect

Have the mobile/web client set a timer ~10 seconds before `exp`, disconnect, refresh via Keycloak, and reconnect. Works with zero server changes using the standard graphql-ws reconnect flow.

#### 5. Configure keep-alive

Add `spring.graphql.websocket.keep-alive` to `application.yaml` to detect dead connections. Sends graphql-ws `Ping` messages at the configured interval.

#### 6. Origin header validation

Validate the `Origin` header against an allowlist during the WebSocket upgrade to prevent Cross-Site WebSocket Hijacking (defense-in-depth — the bearer token pattern already mitigates this significantly).

### Tier 3 — Consider Later (Lower Impact)

#### 7. Handle resource-level permission changes for active subscriptions

This is **not** about re-validating the JWT — the JWT just proves identity and doesn't change. The issue is that the **resource state** can change while a subscription is active. For example:

- A user subscribes to `chatEvents` as a chat room member, then gets **removed from the room** — the subscription keeps streaming events they should no longer see
- A user subscribes to `gameEvents` as a participant, then gets **removed from the game** — same problem

Two approaches:

- **Per-event re-check** (brute force): Re-query Cerbos/database before emitting each event to verify the user still has access. Simple but adds overhead on every event.
- **Cancel subscription on permission change** (preferred): When the action that changes access happens (e.g., removing a user from a chat room), proactively terminate their active subscription server-side. More efficient — only pays the cost when permissions actually change, not on every event.

#### 8. Periodic token introspection (every 30 minutes)

Call Keycloak's token introspection endpoint periodically to catch explicit revocations. Only worthwhile if there's an admin "force logout" feature. Adds load to Keycloak.

#### 9. Connection-level rate limiting

Limit concurrent WebSocket connections per user and implement idle timeouts for connections with no active subscriptions.

---

## Sources

- [OWASP WebSocket Security Cheat Sheet](https://cheatsheetseries.owasp.org/cheatsheets/WebSocket_Security_Cheat_Sheet.html)
- [graphql-ws Protocol Spec (PROTOCOL.md)](https://github.com/enisdenjo/graphql-ws/blob/master/PROTOCOL.md)
- [graphql-ws Recipes (The Guild)](https://the-guild.dev/graphql/ws/recipes)
- [Hasura JWT Authentication Docs](https://hasura.io/docs/2.0/auth/authentication/jwt/)
- [Hasura: Server should handle JWT expiry for WS connections (#578)](https://github.com/hasura/graphql-engine/issues/578)
- [Supabase Realtime Protocol](https://supabase.com/docs/guides/realtime/protocol)
- [Directus Realtime Authentication](https://directus.io/docs/guides/realtime/authentication)
- [Apollo Server Subscriptions](https://www.apollographql.com/docs/apollo-server/data/subscriptions)
- [Apollo Kotlin Authentication](https://www.apollographql.com/docs/kotlin/advanced/authentication)
- [Spring GraphQL Server Transports](https://docs.spring.io/spring-graphql/reference/transports.html)
- [Spring GraphQL: connection_init auth (#268)](https://github.com/spring-projects/spring-graphql/issues/268)
- [Spring Security WebSocket Security](https://docs.spring.io/spring-security/reference/servlet/integrations/websocket.html)
- [AWS AppSync Real-Time WebSocket Client](https://docs.aws.amazon.com/appsync/latest/devguide/real-time-websocket-client.html)
- [Netflix Tech Blog: Edge Authentication](https://netflixtechblog.com/edge-authentication-and-token-agnostic-identity-propagation-514e47e0b602)
- [Apollo graphql-subscriptions Authorization Design](https://github.com/apollographql/graphql-subscriptions/blob/master/.designs/authorization.md)
- [Ably: WebSocket Security - 9 Common Vulnerabilities](https://ably.com/topic/websocket-security)
