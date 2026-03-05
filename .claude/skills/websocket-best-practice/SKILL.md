---
name: websocket-best-practice
description: Spring GraphQL WebSocket subscription patterns for this Spring Boot 4 project. Covers @SubscriptionMapping with Reactor Flux/Sinks, per-user event publishing, WebSocket authentication via connection_init JWT, WebSocketGraphQlInterceptor, backpressure handling, and the graphql-ws protocol. Use when implementing subscriptions, real-time features, event streaming, chat functionality, notification feeds, or configuring WebSocket transport.
---

# WebSocket & Subscription Patterns (Spring GraphQL)

Real-time event streaming patterns for this project's GraphQL subscriptions.

## How Subscriptions Work in This Project

1. Client connects via WebSocket to `ws://localhost:8080/graphql` using the `graphql-ws` protocol
2. Client sends `connection_init` with JWT token for authentication
3. Client sends a `subscribe` message with a GraphQL subscription query
4. Server returns a `Flux<T>` — a reactive stream that pushes events to the client
5. Events are published server-side via `Sinks.Many<T>` (one per user)

## Reference Guide

Load detailed guidance based on context:

| Topic | Reference | Load When |
|-------|-----------|-----------|
| Transport | `references/transport.md` | WebSocket configuration, graphql-ws protocol, connection lifecycle |
| Patterns | `references/patterns.md` | Reactor Flux/Sinks, per-user subscriptions, event publishing, backpressure |
| Security | `references/security.md` | WebSocket authentication, connection_init JWT, interceptors |

## Key Components

### Subscription Controller

```java
@RestController
public class ChatSubscriptionController {
    private final ChatEventPublisher chatEventPublisher;
    private final ConversionService conversionService;

    @Autowired
    public ChatSubscriptionController(ChatEventPublisher chatEventPublisher,
                                       ConversionService conversionService) {
        this.chatEventPublisher = chatEventPublisher;
        this.conversionService = conversionService;
    }

    @PreAuthorize("isAuthenticated()")
    @SubscriptionMapping
    public Flux<ChatEventGraphQLDto> chatEvents(
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        return chatEventPublisher.subscribe(principal.getId())
            .map(event -> conversionService.convert(event, ChatEventGraphQLDto.class));
    }
}
```

### Event Publisher

```java
@Service
public class ChatEventPublisherImpl implements ChatEventPublisher {
    private final ConcurrentHashMap<String, Sinks.Many<ChatEvent>> sinks = new ConcurrentHashMap<>();

    @Override
    public Flux<ChatEvent> subscribe(String userId) {
        return sinks.computeIfAbsent(userId, k ->
            Sinks.many().multicast().onBackpressureBuffer()
        ).asFlux();
    }

    @Override
    public void publish(ChatEvent event, Set<String> recipientUserIds) {
        for (String userId : recipientUserIds) {
            Sinks.Many<ChatEvent> sink = sinks.get(userId);
            if (sink != null) {
                sink.tryEmitNext(event);
            }
        }
    }
}
```

## Current Limitations

- **Single-instance only**: `ConcurrentHashMap<String, Sinks.Many<T>>` lives in JVM memory — subscriptions don't work across multiple app instances
- **No persistence**: Events published while a user is disconnected are lost
- For multi-instance scaling, would need Redis Pub/Sub or similar to bridge sinks across instances
