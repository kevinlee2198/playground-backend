# Subscription Patterns — Spring GraphQL

> Reference for: Reactor Flux/Sinks patterns, per-user subscriptions, event publishing
> Load when: Implementing new subscription types, event publishers, or modifying real-time features

## Per-User Sink Pattern

The project uses `ConcurrentHashMap<Long, Sinks.Many<T>>` to maintain one event stream per user:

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

### Why `multicast().onBackpressureBuffer()`

- **`multicast()`**: Multiple subscribers can listen (e.g., user has multiple browser tabs)
- **`onBackpressureBuffer()`**: Buffers up to 256 events if the client is slow to consume — beyond that `tryEmitNext` fails and the event is dropped

### Sink Cleanup

Clean up sinks when the subscriber count drops to zero to prevent memory leaks:

```java
@Override
public Flux<ChatEvent> events(PlaygroundPrincipal principal) {
    return sink(principal.id()).asFlux().doFinally(signal -> cleanupIfEmpty(principal.id()));
}

private void cleanupIfEmpty(Long userId) {
    Sinks.Many<ChatEvent> sink = SINKS.get(userId);
    if (sink != null && sink.currentSubscriberCount() == 0) {
        SINKS.remove(userId);
    }
}
```

## Event Publishing from Services

Services trigger event publishing after mutations, once the transaction has committed:

```java
@Override
@Transactional
public ChatMessage sendChatMessage(SendChatMessageRequest request, PlaygroundPrincipal principal) {
    // ... load the room, check permissions
    ChatMessage savedMessage = chatMessageRepository.save(chatMessageToSave);

    ChatMessageSentEvent event = new ChatMessageSentEvent();
    event.setChatRoomId(chatRoom.getId());
    event.setChatMessageId(savedMessage.getId());
    event.setCreatedDate(savedMessage.getCreatedDate());
    chatEventPublisher.publishAfterCommit(event); // the publisher finds the room's members

    return savedMessage;
}
```

## Subscription Controller with @BatchMapping

Subscription controllers often need `@BatchMapping` for resolving nested fields on streamed events:

```java
@RestController
class ChatSubscriptionController {
    private final ChatEventPublisher eventPublisher;
    private final ChatRoomService chatRoomService;
    private final ConversionService conversionService;

    @Autowired
    ChatSubscriptionController(ChatEventPublisher eventPublisher,
                               ChatRoomService chatRoomService,
                               ConversionService conversionService) {
        this.eventPublisher = eventPublisher;
        this.chatRoomService = chatRoomService;
        this.conversionService = conversionService;
    }

    @PreAuthorize("isAuthenticated()")
    @SubscriptionMapping
    public Flux<ChatEventGraphQLDto> chatEvents(
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        return eventPublisher.events(principal)
            .map(event -> conversionService.convert(event, ChatEventGraphQLDto.class));
    }

    // Batch-resolve chat rooms for a batch of events
    @BatchMapping(typeName = "ChatEvent", field = "chatRoom")
    public Map<ChatEventGraphQLDto, ChatRoomGraphQLDto> chatRoom(
            List<ChatEventGraphQLDto> chatEvents, @ContextValue PlaygroundPrincipal principal) {
        // Batch load rooms for all events: chatRoomService.findRoomsWhereMember(chatRoomIds, principal.id())
        // ...
    }
}
```

## Creating a New Subscription Type

To add a new real-time feature, follow `gameEvents`, which streams the events of one game (the code below is shortened from it):

### 1. Define the schema

```graphql
# In schema.graphqls, add to Subscription type:
type Subscription {
  gameEvents(gameId: ID!): GameEvent!
}

# In game.graphqls:
interface GameEvent {
  game: Game!
  occurredAt: DateTime!
}

type GameScoreUpdatedEvent implements GameEvent {
  game: Game!
  occurredAt: DateTime!
  participant: GameParticipant!
}
```

### 2. Create the event publisher interface

```java
public interface GameEventPublisher {
    Flux<GameSubscriptionEvent> subscribe(Long gameId);
    void publishAfterCommit(GameSubscriptionEvent event);
}
```

### 3. Implement with per-resource sink

For game-scoped events, key sinks by game ID instead of user ID:

```java
@Service
class GameEventPublisherImpl implements GameEventPublisher {
    private static final int BUFFER_SIZE = 256;

    private final ConcurrentMap<Long, SinkEntry> sinks = new ConcurrentHashMap<>();

    @Override
    public Flux<GameSubscriptionEvent> subscribe(Long gameId) {
        return Flux.defer(() -> join(gameId)
            .asFlux()
            .doFinally(_ -> leave(gameId))
            .onBackpressureBuffer(BUFFER_SIZE));
    }

    // Not shown: publishAfterCommit collects the events in a TransactionSynchronization,
    // whose afterCommit() calls emit for each. The real emit logs a failed EmitResult
    private void emit(GameSubscriptionEvent event) {
        SinkEntry entry = sinks.get(event.gameId());
        if (entry == null) {
            return;
        }
        synchronized (entry.sink()) {
            entry.sink().tryEmitNext(event);
        }
    }

    private Sinks.Many<GameSubscriptionEvent> join(Long gameId) {
        return sinks.compute(gameId, (_, entry) -> entry == null
                ? new SinkEntry(Sinks.many().multicast().onBackpressureBuffer(BUFFER_SIZE, false), 1)
                : new SinkEntry(entry.sink(), entry.subscribers() + 1))
            .sink();
    }

    private void leave(Long gameId) {
        sinks.compute(gameId, (_, entry) ->
            entry.subscribers() == 1 ? null : new SinkEntry(entry.sink(), entry.subscribers() - 1));
    }

    private record SinkEntry(Sinks.Many<GameSubscriptionEvent> sink, int subscribers) {}
}
```

### 4. Create the subscription controller

```java
@RestController
class GameSubscriptionController {
    private final GameEventPublisher gameEventPublisher;
    private final GameService gameService;
    private final ConversionService conversionService;

    @Autowired
    GameSubscriptionController(GameEventPublisher gameEventPublisher,
                               GameService gameService,
                               ConversionService conversionService) {
        this.gameEventPublisher = gameEventPublisher;
        this.gameService = gameService;
        this.conversionService = conversionService;
    }

    // No @PreAuthorize: anyone who may see the game may subscribe
    @SubscriptionMapping
    public Flux<GameSubscriptionEventGraphQLDto> gameEvents(
            @Argument Long gameId, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        principal = Objects.requireNonNullElse(principal, SecurityUtil.getAnonymousUser());
        gameService
            .getGame(gameId, principal) // throws AccessDeniedException if the caller may not see it
            .orElseThrow(() -> new AccessDeniedException("Game not found or not accessible"));
        // The real method sends a GameSubscriptionStartedEvent first, once it is listening
        return gameEventPublisher.subscribe(gameId)
            .map(event -> conversionService.convert(event, GameSubscriptionEventGraphQLDto.class));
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
    log.warn("{} did not reach its subscribers: {}", event.getClass().getSimpleName(), result);
    // Options: retry, drop, or buffer externally
}
```

For high-throughput scenarios, consider a larger buffer than the default 256:

```java
Sinks.many().multicast().onBackpressureBuffer(1000, false);
// Buffers up to 1000 events, autoCancel=false keeps sink alive when last subscriber leaves
```
