# Subscription Patterns — Spring GraphQL

> Reference for: Reactor Flux/Sinks patterns, per-user subscriptions, event publishing
> Load when: Implementing new subscription types, event publishers, or modifying real-time features

## Per-User Sink Pattern

The project uses `ConcurrentHashMap<String, Sinks.Many<T>>` to maintain one event stream per user:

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

### Why `multicast().onBackpressureBuffer()`

- **`multicast()`**: Multiple subscribers can listen (e.g., user has multiple browser tabs)
- **`onBackpressureBuffer()`**: Buffers events if the client is slow to consume — prevents dropped events

### Sink Cleanup

Clean up sinks when the subscriber count drops to zero to prevent memory leaks:

```java
@Override
public Flux<ChatEvent> subscribe(String userId) {
    Sinks.Many<ChatEvent> sink = sinks.computeIfAbsent(userId, k ->
        Sinks.many().multicast().onBackpressureBuffer()
    );
    return sink.asFlux()
        .doOnCancel(() -> cleanupIfEmpty(userId))
        .doOnTerminate(() -> cleanupIfEmpty(userId));
}

private void cleanupIfEmpty(String userId) {
    sinks.computeIfPresent(userId, (key, sink) ->
        sink.currentSubscriberCount() == 0 ? null : sink
    );
}
```

## Event Publishing from Services

Services trigger event publishing after mutations:

```java
@Service
public class ChatMessageServiceImpl implements ChatMessageService {
    private final ChatMessageRepository chatMessageRepository;
    private final ChatEventPublisher chatEventPublisher;

    @Autowired
    public ChatMessageServiceImpl(ChatMessageRepository chatMessageRepository,
                                   ChatEventPublisher chatEventPublisher) {
        this.chatMessageRepository = chatMessageRepository;
        this.chatEventPublisher = chatEventPublisher;
    }

    @Transactional
    public ChatMessage sendMessage(SendMessageRequest request, PlaygroundPrincipal principal) {
        ChatMessageEntity entity = ChatMessageEntity.from(request, principal);
        entity = chatMessageRepository.save(entity);
        ChatMessage message = ChatMessage.from(entity);

        // Publish to all room members
        Set<String> memberIds = chatRoomService.getMemberIds(request.chatRoomId());
        chatEventPublisher.publish(new ChatMessageEvent(message), memberIds);

        return message;
    }
}
```

## Subscription Controller with @BatchMapping

Subscription controllers often need `@BatchMapping` for resolving nested fields on streamed events:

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

    // Batch-resolve chat rooms for a batch of events
    @BatchMapping(typeName = "ChatMessageEvent", field = "chatRoom")
    public Map<ChatMessageEventGraphQLDto, ChatRoomGraphQLDto> chatRooms(
            List<ChatMessageEventGraphQLDto> events) {
        // Batch load rooms for all events
        // ...
    }
}
```

## Creating a New Subscription Type

To add a new real-time feature (e.g., game score updates):

### 1. Define the schema

```graphql
# In schema.graphqls, add to Subscription type:
type Subscription {
  gameScoreEvents(gameId: ID!): GameScoreEvent!
}

# In game.graphqls:
type GameScoreEvent {
  game: Game!
  score: GameScore!
  timestamp: DateTime!
}
```

### 2. Create the event publisher interface

```java
public interface GameScoreEventPublisher {
    Flux<GameScoreEvent> subscribe(Long gameId);
    void publish(GameScoreEvent event);
}
```

### 3. Implement with per-resource sink

For game-scoped events, key sinks by game ID instead of user ID:

```java
@Service
public class GameScoreEventPublisherImpl implements GameScoreEventPublisher {
    private final ConcurrentHashMap<Long, Sinks.Many<GameScoreEvent>> sinks = new ConcurrentHashMap<>();

    @Override
    public Flux<GameScoreEvent> subscribe(Long gameId) {
        return sinks.computeIfAbsent(gameId, k ->
            Sinks.many().multicast().onBackpressureBuffer()
        ).asFlux()
            .doOnCancel(() -> cleanupIfEmpty(gameId));
    }

    @Override
    public void publish(GameScoreEvent event) {
        Sinks.Many<GameScoreEvent> sink = sinks.get(event.gameId());
        if (sink != null) {
            sink.tryEmitNext(event);
        }
    }

    private void cleanupIfEmpty(Long gameId) {
        sinks.computeIfPresent(gameId, (key, sink) ->
            sink.currentSubscriberCount() == 0 ? null : sink
        );
    }
}
```

### 4. Create the subscription controller

```java
@RestController
public class GameScoreSubscriptionController {
    private final GameScoreEventPublisher eventPublisher;

    @Autowired
    public GameScoreSubscriptionController(GameScoreEventPublisher eventPublisher) {
        this.eventPublisher = eventPublisher;
    }

    @PreAuthorize("isAuthenticated()")
    @SubscriptionMapping
    public Flux<GameScoreEventGraphQLDto> gameScoreEvents(@Argument Long gameId) {
        return eventPublisher.subscribe(gameId)
            .map(event -> /* convert to DTO */);
    }
}
```

## Reactor Essentials

| Concept | What It Does |
|---------|-------------|
| `Flux<T>` | Reactive stream of 0..N items — the return type for `@SubscriptionMapping` |
| `Sinks.Many<T>` | Programmatic publisher — call `tryEmitNext()` to push events |
| `multicast()` | Multiple subscribers share the same stream |
| `unicast()` | Single subscriber only — use for exclusive consumers |
| `onBackpressureBuffer()` | Buffer events when subscriber is slow |
| `tryEmitNext(value)` | Non-blocking emit — returns `EmitResult` (check for failures) |
| `.asFlux()` | Convert a `Sinks.Many<T>` to a subscribable `Flux<T>` |

## Backpressure Handling

`tryEmitNext()` can fail if the buffer is full or the sink is terminated:

```java
Sinks.EmitResult result = sink.tryEmitNext(event);
if (result.isFailure()) {
    log.warn("Failed to emit event to user {}: {}", userId, result);
    // Options: retry, drop, or buffer externally
}
```

For high-throughput scenarios, consider bounded buffers:

```java
Sinks.many().multicast().onBackpressureBuffer(1000, false);
// Buffers up to 1000 events, autoCancel=false keeps sink alive when last subscriber leaves
```
