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
5. Events are published server-side via `Sinks.Many<T>` (one per user; one per game for `gameEvents`)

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
class ChatSubscriptionController {
    private final ChatEventPublisher eventPublisher;
    private final ConversionService conversionService;

    @Autowired
    ChatSubscriptionController(ChatEventPublisher eventPublisher,
                               ConversionService conversionService) {
        this.eventPublisher = eventPublisher;
        this.conversionService = conversionService;
    }

    @PreAuthorize("isAuthenticated()")
    @SubscriptionMapping
    public Flux<ChatEventGraphQLDto> chatEvents(
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        return eventPublisher.events(principal)
            .map(event -> conversionService.convert(event, ChatEventGraphQLDto.class));
    }
}
```

### Event Publisher

```java
@Service
class ChatEventPublisherImpl implements ChatEventPublisher {
    private final Map<Long, Sinks.Many<ChatEvent>> SINKS = new ConcurrentHashMap<>();

    @Override
    public Flux<ChatEvent> events(PlaygroundPrincipal principal) {
        return sink(principal.id()).asFlux().doFinally(signal -> cleanupIfEmpty(principal.id()));
    }

    @Override
    @Transactional(readOnly = true)
    public void publish(ChatEvent event) {
        // The members of the room; the real method adds the person a ChatRoomMemberRemovedEvent is about
        chatRoomMemberRepository
            .findUserIdsByChatRoomId(event.getChatRoomId())
            .forEach(userId -> emit(sink(userId), event));
    }

    private void emit(Sinks.Many<ChatEvent> sink, ChatEvent event) {
        synchronized (sink) { // a sink refuses an emit while another thread emits
            sink.tryEmitNext(event);
        }
    }

    private Sinks.Many<ChatEvent> sink(Long userId) {
        return SINKS.computeIfAbsent(userId, id -> Sinks.many().multicast().onBackpressureBuffer());
    }
}
```

## Current Limitations

- **Single-instance only**: `ConcurrentHashMap<Long, Sinks.Many<T>>` lives in JVM memory — subscriptions don't work across multiple app instances
- **No persistence**: Events are only held in memory. A chat or notification sink buffers up to 256 events for a user without a subscription and drops the rest; game events nobody is subscribed to are dropped
- For multi-instance scaling, would need Redis Pub/Sub or similar to bridge sinks across instances
