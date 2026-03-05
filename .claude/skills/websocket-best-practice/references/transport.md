# WebSocket Transport — Spring GraphQL

> Reference for: WebSocket configuration and the graphql-ws protocol
> Load when: Configuring WebSocket transport, debugging connection issues, understanding the protocol

## graphql-ws Protocol

Spring GraphQL uses the [`graphql-ws`](https://github.com/enisdenjo/graphql-ws) protocol (not the legacy `subscriptions-transport-ws`). The protocol defines these message types:

### Connection Lifecycle

```
Client                          Server
  |                               |
  |--- connection_init ---------->|  (with auth payload)
  |<-- connection_ack ------------|  (server accepts)
  |                               |
  |--- subscribe (id, query) ---->|  (start subscription)
  |<-- next (id, data) ----------|  (event 1)
  |<-- next (id, data) ----------|  (event 2)
  |<-- next (id, data) ----------|  (event N)
  |                               |
  |--- complete (id) ------------>|  (client unsubscribes)
  |   OR                          |
  |<-- complete (id) ------------|  (server ends stream)
  |                               |
  |--- connection_init ---------->|  (ping/keepalive)
  |<-- connection_ack ------------|
```

### Key Message Types

| Message | Direction | Purpose |
|---------|-----------|---------|
| `connection_init` | Client → Server | Authenticate, payload contains JWT |
| `connection_ack` | Server → Client | Connection accepted |
| `subscribe` | Client → Server | Start a subscription with query + variables |
| `next` | Server → Client | Push a subscription event |
| `error` | Server → Client | Subscription error |
| `complete` | Either | End a subscription |

## Spring GraphQL WebSocket Configuration

```yaml
# application.yml
spring:
  graphql:
    websocket:
      path: /graphql              # WebSocket endpoint (same as HTTP)
      connection-init-timeout: 60s # Time to receive connection_init after connect
      keep-alive:
        interval: 30s             # Server-to-client ping interval
```

The WebSocket endpoint shares the same `/graphql` path as HTTP — Spring differentiates by the `Upgrade: websocket` header.

## Connection Init Handling

The `AuthenticationGraphQlInterceptor` handles WebSocket authentication:

```java
@Override
public Mono<Object> handleConnectionInitialization(
        WebSocketSessionInfo sessionInfo,
        Map<String, Object> connectionInitPayload) {
    // Extract JWT from connection_init payload
    String authHeader = (String) connectionInitPayload.get("Authorization");
    if (authHeader != null && authHeader.startsWith("Bearer ")) {
        String token = authHeader.substring(7);
        Jwt jwt = jwtDecoder.decode(token);
        PlaygroundPrincipal principal = PlaygroundPrincipal.from(jwt);
        // Store in session for subsequent operations
        sessionInfo.getAttributes().put("principal", principal);
    }
    return Mono.just(Collections.emptyMap()); // connection_ack payload
}
```

## Client Connection Example

Using `graphql-ws` client library (JavaScript/TypeScript):

```typescript
import { createClient } from 'graphql-ws';

const client = createClient({
  url: 'ws://localhost:8080/graphql',
  connectionParams: {
    Authorization: `Bearer ${accessToken}`,
  },
});

// Subscribe to chat events
const unsubscribe = client.subscribe(
  {
    query: `subscription {
      chatEvents {
        __typename
        chatRoom { id }
        ... on ChatMessageEvent {
          message { id content }
        }
      }
    }`,
  },
  {
    next: (data) => console.log('Event:', data),
    error: (err) => console.error('Error:', err),
    complete: () => console.log('Stream complete'),
  },
);
```

## Connection Lifecycle Events

In the interceptor, you can hook into WebSocket lifecycle:

```java
@Override
public Mono<Void> handleCancelledSubscription(
        WebSocketSessionInfo sessionInfo, String subscriptionId) {
    // Client cancelled a specific subscription
    return Mono.empty();
}

@Override
public void handleConnectionClosed(
        WebSocketSessionInfo sessionInfo, int statusCode, Map<String, Object> payload) {
    // WebSocket connection closed — clean up per-user sinks if needed
    String userId = getPrincipalId(sessionInfo);
    if (userId != null) {
        eventPublisher.removeSubscriber(userId);
    }
}
```

## Debugging WebSocket Issues

1. **Connection refused**: Check that `/graphql` endpoint is `permitAll()` in `SecurityFilterChain`
2. **connection_init timeout**: Client must send `connection_init` within the configured timeout (default 60s)
3. **Auth failures**: Verify JWT is passed in `connectionParams.Authorization` (not HTTP headers — WebSocket doesn't support custom headers after handshake)
4. **No events received**: Check that the `Sinks.Many<T>` for the user exists and `tryEmitNext` is being called
5. **Enable debug logging**:
   ```yaml
   logging:
     level:
       org.springframework.graphql: DEBUG
       org.springframework.web.socket: DEBUG
   ```
