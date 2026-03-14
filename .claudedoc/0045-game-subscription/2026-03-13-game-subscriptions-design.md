# Game Subscriptions Design

## Overview

Add real-time game event subscriptions so clients on a game detail screen receive instant updates for score changes, status transitions, participant/roster changes, and box score saves. Uses per-game WebSocket streams via the `graphql-ws` protocol.

## Subscription Scope

- **Per-game:** `gameEvents(gameId: ID!)` — the client subscribes to a specific game
- **No affiliation required:** Any authenticated user can subscribe to any game (supports spectators watching a live broadcast)
- **Authentication required:** WebSocket `connection_init` JWT, same as existing subscriptions

## GraphQL Schema

### Subscription

Added to the existing `Subscription` type in `schema.graphqls`:

```graphql
type Subscription {
  # ... existing subscriptions ...
  """
  Subscribe to real-time events for a specific game.
  Receives score updates, status changes, participant/roster changes, and box score updates.
  Does not require the subscriber to be a participant — anyone viewing the game can subscribe.
  """
  gameEvents(gameId: ID!): GameEvent!
}
```

### Event Types

Added to `game.graphqls`:

```graphql
interface GameEvent {
  """The game this event belongs to."""
  game: Game!
  """When the event occurred."""
  occurredAt: DateTime!
}

# --- Status events ---

type GameStartedEvent implements GameEvent {
  game: Game!
  occurredAt: DateTime!
}

type GameEndedEvent implements GameEvent {
  game: Game!
  occurredAt: DateTime!
}

type GameResultsFinalizedEvent implements GameEvent {
  game: Game!
  occurredAt: DateTime!
}

type GameResultsUnfinalizedEvent implements GameEvent {
  game: Game!
  occurredAt: DateTime!
}

# --- Score events ---

"""
Emitted when a participant's score/metadata is updated.
"""
type GameScoreUpdatedEvent implements GameEvent {
  game: Game!
  occurredAt: DateTime!
  """The participant whose score changed."""
  participant: GameParticipant!
}

# --- Participant events ---

type GameParticipantAddedEvent implements GameEvent {
  game: Game!
  occurredAt: DateTime!
  participant: GameParticipant!
}

type GameParticipantRemovedEvent implements GameEvent {
  game: Game!
  occurredAt: DateTime!
  """The ID of the removed participant."""
  participantId: ID!
}

# --- Roster events ---

type TeamRosterUpdatedEvent implements GameEvent {
  game: Game!
  occurredAt: DateTime!
  """The team instance whose roster changed."""
  teamInstance: TeamInstance!
}

# --- Box score events ---

type BoxScoreSavedEvent implements GameEvent {
  game: Game!
  occurredAt: DateTime!
  basketballBoxScores: [BasketballBoxScore!]!
}
```

### Design Decisions

- **Fine-grained event types** with a shared `GameEvent` interface — consistent with the existing `ChatEvent` pattern. Clients use inline fragments to handle each event type.
- **Events carry updated entities, not just IDs** — the client can update its local state immediately without a round-trip re-query.
- **`GameParticipantRemovedEvent` carries only the ID** — the entity no longer exists after removal, consistent with `ChatRoomMemberRemovedEvent`.
- **`TeamRosterUpdatedEvent` carries the full `TeamInstance`** — covers both add and remove player from team in a single event type. The `TeamInstance.players` field gives the client the current roster.
- **`BoxScoreSavedEvent` carries a list** — handles both singular and bulk save mutations. One event per save operation, not one per box score. Avoids event bursts on bulk saves.
- **Status events carry `Game`** — so the client can read updated `gameStatus`, `startDate`, `endDate`, `resultsFinalized`, etc.

## Event Selection Logic for `updateGameParticipant`

The `updateGameParticipant` mutation can update multiple fields: team `name`, `description`, `playerIds` (roster), and `metadata` (score). Different fields trigger different events:

| Fields Changed | Event Emitted |
|---------------|---------------|
| `metadata` only | `GameScoreUpdatedEvent` |
| `playerIds` only | `TeamRosterUpdatedEvent` |
| `name` and/or `description` only | No event (administrative, not real-time relevant) |
| `metadata` + `playerIds` | Both `GameScoreUpdatedEvent` and `TeamRosterUpdatedEvent` |
| `metadata` + `name`/`description` | `GameScoreUpdatedEvent` only |
| `playerIds` + `name`/`description` | `TeamRosterUpdatedEvent` only |

The service layer inspects which fields are non-null in the update request to determine which events to emit. For `IndividualParticipant`, only `metadata` is updatable, so only `GameScoreUpdatedEvent` applies.

## Architecture

### Approach: Game Event Publisher in `core` Module

The `core` module owns game mutations and the game event publisher. The `statistic` module bridges box score events via Spring `ApplicationEvent`.

### Event Publisher

```
GameEventPublisher (interface) — core/service/GameEventPublisher.java
├── subscribe(Long gameId) → Flux<GameSubscriptionEvent>
└── publish(GameSubscriptionEvent event)

GameEventPublisherImpl — core/service/impl/GameEventPublisherImpl.java
└── ConcurrentHashMap<Long, Sinks.Many<GameSubscriptionEvent>> sinks
    - Per-game sinks (not per-user)
    - Sinks.many().multicast().onBackpressureBuffer()
    - Cleanup on subscriber count reaching zero
```

### Event Flow

| Trigger | Source Module | Flow |
|---------|-------------|------|
| `startGame` | core | `GameLifecycleServiceImpl` → `GameEventPublisher.publish()` |
| `endGame` | core | `GameLifecycleServiceImpl` → `GameEventPublisher.publish()` |
| `finalizeGameResults` | core | `GameLifecycleServiceImpl` → `GameEventPublisher.publish()` |
| `unfinalizeGameResults` | core | `GameLifecycleServiceImpl` → `GameEventPublisher.publish()` |
| `updateGameParticipant` (score) | core | Service → `GameEventPublisher.publish()` |
| `updateGameParticipants` (scores) | core | Service → `GameEventPublisher.publish()` (one event per participant) |
| `addGameParticipant(s)` | core | Service → `GameEventPublisher.publish()` |
| `removeGameParticipant(s)` | core | Service → `GameEventPublisher.publish()` |
| `addPlayerToTeamInstance` | core | Service → `GameEventPublisher.publish()` |
| `addPlayersToTeamInstance` | core | Service → `GameEventPublisher.publish()` |
| `removePlayerFromTeamInstance` | core | Service → `GameEventPublisher.publish()` |
| `removePlayersFromTeamInstance` | core | Service → `GameEventPublisher.publish()` |
| `saveBasketballBoxScore(s)` | statistic | Spring `ApplicationEvent` → `GameEventBridgeListener` in core → `GameEventPublisher.publish()` |

All publishes use `TransactionSynchronizationManager.registerSynchronization(afterCommit)` to ensure events emit only after the DB transaction commits. Note: `finalizeGameResults` and `unfinalizeGameResults` do not currently use this pattern — it must be added during implementation to match `startGame`/`endGame`.

### Cross-Module Bridge

The `statistic` module already publishes `BasketballScoreChangeApplicationEvent` (renamed from `BasketballScoreChangeEvent`). A new `GameEventBridgeListener` in `core/listener/` listens for this event and forwards it to `GameEventPublisher`.

## Java Domain Model

### Service-Layer Event Types

Location: `core/service/dto/event/`

```
GameSubscriptionEvent (sealed interface)
├── gameId(): Long
├── occurredAt(): Instant
│
├── GameStartedEvent (record)
├── GameEndedEvent (record)
├── GameResultsFinalizedEvent (record)
├── GameResultsUnfinalizedEvent (record)
├── GameScoreUpdatedEvent (record) — participantId: Long, participationType: ParticipationType
├── GameParticipantAddedEvent (record) — participantId: Long, participationType: ParticipationType
├── GameParticipantRemovedEvent (record) — participantId: Long
├── TeamRosterUpdatedEvent (record) — teamInstanceId: Long
└── BoxScoreSavedEvent (record) — boxScoreIds: List<Long>
```

Sealed interface enables exhaustive switch expressions in converters.

`participationType` uses the existing `SportType.ParticipationType` enum (`TEAM` or `INDIVIDUAL`). The subscription controller's `@SchemaMapping` resolver uses this to determine whether to load from `TeamInstanceRepository` or `IndividualParticipantRepository`.

Service events carry IDs, not entities. Full entity resolution happens in the subscription controller via `@SchemaMapping`/`@BatchMapping`.

**Pattern note:** The existing chat event hierarchy uses an unsealed interface with a sealed abstract class hierarchy and mutable beans (getters/setters). This design intentionally uses sealed interfaces with records (immutable, more idiomatic modern Java). This is a deliberate improvement, not a replication of the existing pattern.

### GraphQL DTO Layer

Location: `core/controller/dto/event/`

```
GameSubscriptionEventGraphQLDto (sealed interface)
├── gameId(): Long
├── occurredAt(): Instant
│
├── GameStartedEventGraphQLDto (record)
├── GameEndedEventGraphQLDto (record)
├── GameResultsFinalizedEventGraphQLDto (record)
├── GameResultsUnfinalizedEventGraphQLDto (record)
├── GameScoreUpdatedEventGraphQLDto (record) — participantId: Long, participationType: ParticipationType
├── GameParticipantAddedEventGraphQLDto (record) — participantId: Long, participationType: ParticipationType
├── GameParticipantRemovedEventGraphQLDto (record) — participantId: Long
├── TeamRosterUpdatedEventGraphQLDto (record) — teamInstanceId: Long
└── BoxScoreSavedEventGraphQLDto (record) — boxScoreIds: List<Long>
```

### Converters

Location: `core/controller/converter/`

- **Dispatcher:** `GameSubscriptionEventToGameSubscriptionEventGraphQLDto` — sealed switch on `GameSubscriptionEvent` subtypes
- **Per-type converters:** One per event type (e.g., `GameStartedEventToGameStartedEventGraphQLDto`)
- **Registration:** All converters registered in `WebConfiguration.addFormatters()`

### Type Resolution

In `GraphQLConfig.java`, add a `GameEvent` type resolver with a switch expression on DTO types:

```java
.type("GameEvent", typeWiring -> typeWiring.typeResolver(env -> {
    Object javaObject = env.getObject();
    return switch (javaObject) {
        case GameStartedEventGraphQLDto ignored ->
            env.getSchema().getObjectType("GameStartedEvent");
        case GameEndedEventGraphQLDto ignored ->
            env.getSchema().getObjectType("GameEndedEvent");
        // ... etc for all 9 event types
        case null, default -> null;
    };
}))
```

## Subscription Controller

Location: `core/controller/GameSubscriptionController.java`

```java
@RestController
public class GameSubscriptionController {

    @PreAuthorize("isAuthenticated()")
    @SubscriptionMapping
    public Flux<GameSubscriptionEventGraphQLDto> gameEvents(
            @Argument Long gameId,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        return gameEventPublisher.subscribe(gameId)
            .map(event -> conversionService.convert(event, GameSubscriptionEventGraphQLDto.class));
    }

    // @SchemaMapping / @BatchMapping to resolve:
    // - GameEvent.game → Game by gameId
    // - GameScoreUpdatedEvent.participant → GameParticipant by participantId/participationType
    // - GameParticipantAddedEvent.participant → GameParticipant by participantId/participationType
    // - TeamRosterUpdatedEvent.teamInstance → TeamInstance by teamInstanceId
    // - BoxScoreSavedEvent.basketballBoxScores → box scores by IDs
}
```

- **Authentication required, no authorization** — any authenticated user can subscribe to any game
- **Entity resolution via `@SchemaMapping`/`@BatchMapping`** — DTOs carry IDs, Spring GraphQL resolves entities lazily

## Naming Renames

To avoid confusion and name collisions, rename existing types:

### Spring ApplicationEvent Renames

| Current Name | New Name | Reason |
|-------------|----------|--------|
| `GameStartedEvent` (core/listener/dto) | `GameStartedApplicationEvent` | Conflicts with new WebSocket `GameStartedEvent` |
| `GameFinishedEvent` (core/listener/dto) | `GameFinishedApplicationEvent` | Consistency with above |
| `BasketballScoreChangeEvent` (statistic/listener/dto) | `BasketballScoreChangeApplicationEvent` | Consistency with above |

WebSocket events keep the clean names (e.g., `GameStartedEvent` in `core/service/dto/event/`).

### Enum Rename

| Current Name | New Name | Reason |
|-------------|----------|--------|
| `GameEvent` enum (common/core) | `GameLifecycleEvent` | Conflicts with new `GameEvent` GraphQL interface. The enum has values `START`/`FINISH` and is used for game state machine transitions — `GameLifecycleEvent` better describes its purpose. |

The new sealed interface `GameSubscriptionEvent` in `core/service/dto/event/` avoids collision with the GraphQL schema's `GameEvent` interface name.

## Excluded Events

The following mutations do **not** emit game events — they are administrative changes that don't warrant real-time pushes on a game detail screen:

- `updateGame` (description, time, location, visibility changes)
- `startLivestream` / `endLivestream` / `updateLivestream`
- `addGameEditor` / `removeGameEditor` / `transferGameOwnership`
- `deleteGame`

## Limitations

- **Single-instance only:** Same as existing subscriptions — `ConcurrentHashMap` sinks live in JVM memory. Multi-instance scaling would require Redis Pub/Sub or similar.
- **No persistence:** Events published while no one is subscribed to a game are dropped. This is acceptable — the client fetches current state on page load, and subscriptions provide live updates from that point forward.
