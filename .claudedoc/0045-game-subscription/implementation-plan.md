# Game Subscriptions Implementation Plan

> **For agentic workers:** REQUIRED: Use superpowers:subagent-driven-development (if subagents available) or superpowers:executing-plans to implement this plan. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add real-time game event subscriptions so clients on a game detail screen receive instant updates for score changes, status transitions, participant/roster changes, and box score saves.

**Architecture:** Per-game WebSocket streams via `graphql-ws` protocol using Reactor Sinks. A `GameEventPublisher` in the `core` module manages per-game sinks. Service methods publish events after transaction commit. The `statistic` module bridges box score events via Spring `ApplicationEvent` to a listener in `core`.

**Tech Stack:** Spring GraphQL subscriptions, Reactor (Flux/Sinks), Spring ApplicationEvents, sealed interfaces with records

**Spec:** `.claudedoc/0045-game-subscription/2026-03-13-game-subscriptions-design.md`

---

## Chunk 1: Renames — Avoid Name Collisions

Rename existing types that would collide with the new game subscription event types.

### Task 1.1: Rename `GameEvent` enum to `GameLifecycleEvent`

**Files:**
- Modify: `src/main/java/com/wilton/playground/common/core/GameEvent.java` → rename to `GameLifecycleEvent.java`
- Modify: `src/main/java/com/wilton/playground/common/core/GameStatus.java` (references `GameEvent`)
- Modify: `src/main/java/com/wilton/playground/core/service/impl/GameLifecycleServiceImpl.java` (references `GameEvent`)

- [ ] **Step 1: Rename `GameEvent.java` to `GameLifecycleEvent.java`**

Rename the file and the enum:

```java
package com.wilton.playground.common.core;

public enum GameLifecycleEvent {
    START,
    FINISH
}
```

- [ ] **Step 2: Update `GameStatus.java`**

Replace all `GameEvent` references with `GameLifecycleEvent`:

```java
public abstract GameStatus next(GameLifecycleEvent event);
```

Each enum constant's `next` method signature and body references change accordingly:
- `public GameStatus next(GameLifecycleEvent event)`
- `GameLifecycleEvent.START`, `GameLifecycleEvent.FINISH`

- [ ] **Step 3: Update `GameLifecycleServiceImpl.java`**

Replace import and usages:
- Import: `com.wilton.playground.common.core.GameLifecycleEvent`
- Line 61: `game.getGameStatus().next(GameLifecycleEvent.START)`
- Line 93: `game.getGameStatus().next(GameLifecycleEvent.FINISH)`

- [ ] **Step 4: Run tests**

```bash
./gradlew test
```

Expected: All tests pass. The rename is mechanical with no behavior change.

### Task 1.2: Rename Spring ApplicationEvent records

**Files:**
- Modify: `src/main/java/com/wilton/playground/core/listener/dto/GameStartedEvent.java` → rename to `GameStartedApplicationEvent.java`
- Modify: `src/main/java/com/wilton/playground/core/listener/dto/GameFinishedEvent.java` → rename to `GameFinishedApplicationEvent.java`
- Modify: `src/main/java/com/wilton/playground/statistic/listener/dto/BasketballScoreChangeEvent.java` → rename to `BasketballScoreChangeApplicationEvent.java`
- Modify: All files that reference these types (imports + usages)

- [ ] **Step 1: Rename `GameStartedEvent` → `GameStartedApplicationEvent`**

```java
package com.wilton.playground.core.listener.dto;

public record GameStartedApplicationEvent(Long id) {}
```

Update references:
- `GameLifecycleServiceImpl.java` line 71: `new GameStartedApplicationEvent(id)`
- `BasketballGameListener.java` line 69: method param type
- Any other `@EventListener` consumers

- [ ] **Step 2: Rename `GameFinishedEvent` → `GameFinishedApplicationEvent`**

```java
package com.wilton.playground.core.listener.dto;

public record GameFinishedApplicationEvent(Long id) {}
```

Update references:
- `GameLifecycleServiceImpl.java` line 109: `new GameFinishedApplicationEvent(id)`

- [ ] **Step 3: Rename `BasketballScoreChangeEvent` → `BasketballScoreChangeApplicationEvent`**

```java
package com.wilton.playground.statistic.listener.dto;

public record BasketballScoreChangeApplicationEvent(Long gameId) {}
```

Update references:
- `BasketballBoxScoreServiceImpl.java` lines 94, 111: `new BasketballScoreChangeApplicationEvent(...)`
- `BasketballGameListener.java` line 44: method param type

- [ ] **Step 4: Run tests and format**

```bash
./gradlew spotlessApply && ./gradlew test
```

- [ ] **Step 5: Commit**

```bash
git add -A && git commit -m "rename GameEvent enum and Spring ApplicationEvent types to avoid collisions with new game subscription events"
```

---

## Chunk 2: Domain Model + GraphQL Schema

Create the sealed event hierarchy (service DTOs and GraphQL DTOs) and the GraphQL schema types.

### Task 2.1: Create service-layer event sealed interface and records

**Files:**
- Create: `src/main/java/com/wilton/playground/core/service/dto/event/GameSubscriptionEvent.java`
- Create: `src/main/java/com/wilton/playground/core/service/dto/event/GameStartedEvent.java`
- Create: `src/main/java/com/wilton/playground/core/service/dto/event/GameEndedEvent.java`
- Create: `src/main/java/com/wilton/playground/core/service/dto/event/GameResultsFinalizedEvent.java`
- Create: `src/main/java/com/wilton/playground/core/service/dto/event/GameResultsUnfinalizedEvent.java`
- Create: `src/main/java/com/wilton/playground/core/service/dto/event/GameScoreUpdatedEvent.java`
- Create: `src/main/java/com/wilton/playground/core/service/dto/event/GameParticipantAddedEvent.java`
- Create: `src/main/java/com/wilton/playground/core/service/dto/event/GameParticipantRemovedEvent.java`
- Create: `src/main/java/com/wilton/playground/core/service/dto/event/TeamRosterUpdatedEvent.java`
- Create: `src/main/java/com/wilton/playground/core/service/dto/event/BoxScoreSavedEvent.java`

- [ ] **Step 1: Create the sealed interface**

```java
package com.wilton.playground.core.service.dto.event;

import java.time.Instant;

public sealed interface GameSubscriptionEvent
        permits GameStartedEvent, GameEndedEvent, GameResultsFinalizedEvent,
                GameResultsUnfinalizedEvent, GameScoreUpdatedEvent,
                GameParticipantAddedEvent, GameParticipantRemovedEvent,
                TeamRosterUpdatedEvent, BoxScoreSavedEvent {
    Long gameId();
    Instant occurredAt();
}
```

- [ ] **Step 2: Create all 9 record types**

Each record implements `GameSubscriptionEvent`. Examples:

```java
// GameStartedEvent.java
package com.wilton.playground.core.service.dto.event;

import java.time.Instant;

public record GameStartedEvent(Long gameId, Instant occurredAt) implements GameSubscriptionEvent {}
```

```java
// GameScoreUpdatedEvent.java
package com.wilton.playground.core.service.dto.event;

import com.wilton.playground.common.core.SportType.ParticipationType;
import java.time.Instant;

public record GameScoreUpdatedEvent(Long gameId, Instant occurredAt, Long participantId, ParticipationType participationType)
        implements GameSubscriptionEvent {}
```

```java
// GameParticipantAddedEvent.java
package com.wilton.playground.core.service.dto.event;

import com.wilton.playground.common.core.SportType.ParticipationType;
import java.time.Instant;

public record GameParticipantAddedEvent(Long gameId, Instant occurredAt, Long participantId, ParticipationType participationType)
        implements GameSubscriptionEvent {}
```

```java
// GameParticipantRemovedEvent.java
package com.wilton.playground.core.service.dto.event;

import java.time.Instant;

public record GameParticipantRemovedEvent(Long gameId, Instant occurredAt, Long participantId)
        implements GameSubscriptionEvent {}
```

```java
// TeamRosterUpdatedEvent.java
package com.wilton.playground.core.service.dto.event;

import java.time.Instant;

public record TeamRosterUpdatedEvent(Long gameId, Instant occurredAt, Long teamInstanceId)
        implements GameSubscriptionEvent {}
```

```java
// BoxScoreSavedEvent.java
package com.wilton.playground.core.service.dto.event;

import java.time.Instant;
import java.util.List;

public record BoxScoreSavedEvent(Long gameId, Instant occurredAt, List<Long> boxScoreIds)
        implements GameSubscriptionEvent {}
```

`GameEndedEvent`, `GameResultsFinalizedEvent`, `GameResultsUnfinalizedEvent` follow the same shape as `GameStartedEvent` (just `gameId` + `occurredAt`).

### Task 2.2: Create GraphQL DTO sealed interface and records

**Files:**
- Create: `src/main/java/com/wilton/playground/core/controller/dto/event/GameSubscriptionEventGraphQLDto.java`
- Create: `src/main/java/com/wilton/playground/core/controller/dto/event/GameStartedEventGraphQLDto.java`
- Create: `src/main/java/com/wilton/playground/core/controller/dto/event/GameEndedEventGraphQLDto.java`
- Create: `src/main/java/com/wilton/playground/core/controller/dto/event/GameResultsFinalizedEventGraphQLDto.java`
- Create: `src/main/java/com/wilton/playground/core/controller/dto/event/GameResultsUnfinalizedEventGraphQLDto.java`
- Create: `src/main/java/com/wilton/playground/core/controller/dto/event/GameScoreUpdatedEventGraphQLDto.java`
- Create: `src/main/java/com/wilton/playground/core/controller/dto/event/GameParticipantAddedEventGraphQLDto.java`
- Create: `src/main/java/com/wilton/playground/core/controller/dto/event/GameParticipantRemovedEventGraphQLDto.java`
- Create: `src/main/java/com/wilton/playground/core/controller/dto/event/TeamRosterUpdatedEventGraphQLDto.java`
- Create: `src/main/java/com/wilton/playground/core/controller/dto/event/BoxScoreSavedEventGraphQLDto.java`

- [ ] **Step 1: Create the sealed interface**

```java
package com.wilton.playground.core.controller.dto.event;

import java.time.Instant;

public sealed interface GameSubscriptionEventGraphQLDto
        permits GameStartedEventGraphQLDto, GameEndedEventGraphQLDto,
                GameResultsFinalizedEventGraphQLDto, GameResultsUnfinalizedEventGraphQLDto,
                GameScoreUpdatedEventGraphQLDto, GameParticipantAddedEventGraphQLDto,
                GameParticipantRemovedEventGraphQLDto, TeamRosterUpdatedEventGraphQLDto,
                BoxScoreSavedEventGraphQLDto {
    Long gameId();
    Instant occurredAt();
}
```

- [ ] **Step 2: Create all 9 DTO record types**

Mirror the service-layer records. Same fields. Examples:

```java
// GameScoreUpdatedEventGraphQLDto.java
package com.wilton.playground.core.controller.dto.event;

import com.wilton.playground.common.core.SportType.ParticipationType;
import java.time.Instant;

public record GameScoreUpdatedEventGraphQLDto(Long gameId, Instant occurredAt, Long participantId, ParticipationType participationType)
        implements GameSubscriptionEventGraphQLDto {}
```

```java
// GameParticipantRemovedEventGraphQLDto.java
package com.wilton.playground.core.controller.dto.event;

import java.time.Instant;

public record GameParticipantRemovedEventGraphQLDto(Long gameId, Instant occurredAt, Long participantId)
        implements GameSubscriptionEventGraphQLDto {}
```

```java
// BoxScoreSavedEventGraphQLDto.java
package com.wilton.playground.core.controller.dto.event;

import java.time.Instant;
import java.util.List;

public record BoxScoreSavedEventGraphQLDto(Long gameId, Instant occurredAt, List<Long> boxScoreIds)
        implements GameSubscriptionEventGraphQLDto {}
```

All other DTOs (`GameStartedEventGraphQLDto`, `GameEndedEventGraphQLDto`, `GameResultsFinalizedEventGraphQLDto`, `GameResultsUnfinalizedEventGraphQLDto`, `TeamRosterUpdatedEventGraphQLDto`, `GameParticipantAddedEventGraphQLDto`) follow the same pattern with their respective fields.

### Task 2.3: Add GraphQL schema types

**Files:**
- Modify: `src/main/resources/graphql/game.graphqls` (add event types at end)
- Modify: `src/main/resources/graphql/schema.graphqls` (add `gameEvents` to `Subscription` type)

- [ ] **Step 1: Add event types to `game.graphqls`**

Append to end of file:

```graphql
# ============================================================================
# Game Subscription Events
# ============================================================================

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

- [ ] **Step 2: Add subscription to `schema.graphqls`**

Add to the `Subscription` type (after `notificationEvents`):

```graphql
  """
  Subscribe to real-time events for a specific game.
  Receives score updates, status changes, participant/roster changes, and box score updates.
  Does not require the subscriber to be a participant — anyone viewing the game can subscribe.
  """
  gameEvents(gameId: ID!): GameEvent!
```

- [ ] **Step 3: Format and verify compilation**

```bash
./gradlew spotlessApply && ./gradlew test
```

- [ ] **Step 4: Commit**

```bash
git add -A && git commit -m "add game subscription event domain model and GraphQL schema types"
```

---

## Chunk 3: GameEventPublisher

Create the per-game Sinks-based event publisher.

### Task 3.1: Create `GameEventPublisher` interface

**Files:**
- Create: `src/main/java/com/wilton/playground/core/service/GameEventPublisher.java`

- [ ] **Step 1: Create interface**

```java
package com.wilton.playground.core.service;

import com.wilton.playground.core.service.dto.event.GameSubscriptionEvent;
import reactor.core.publisher.Flux;

public interface GameEventPublisher {
    Flux<GameSubscriptionEvent> subscribe(Long gameId);
    void publish(GameSubscriptionEvent event);
}
```

### Task 3.2: Create `GameEventPublisherImpl`

**Files:**
- Create: `src/main/java/com/wilton/playground/core/service/impl/GameEventPublisherImpl.java`

- [ ] **Step 1: Implement the publisher**

```java
package com.wilton.playground.core.service.impl;

import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.dto.event.GameSubscriptionEvent;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

@Service
public class GameEventPublisherImpl implements GameEventPublisher {
    private final Map<Long, Sinks.Many<GameSubscriptionEvent>> sinks = new ConcurrentHashMap<>();

    @Override
    public Flux<GameSubscriptionEvent> subscribe(Long gameId) {
        return sink(gameId).asFlux().doFinally(signal -> cleanupIfEmpty(gameId));
    }

    @Override
    public void publish(GameSubscriptionEvent event) {
        sink(event.gameId()).tryEmitNext(event);
    }

    private Sinks.Many<GameSubscriptionEvent> sink(Long gameId) {
        return sinks.computeIfAbsent(gameId, id -> Sinks.many().multicast().onBackpressureBuffer());
    }

    private void cleanupIfEmpty(Long gameId) {
        Sinks.Many<GameSubscriptionEvent> sink = sinks.get(gameId);
        if (sink != null && sink.currentSubscriberCount() == 0) {
            sinks.remove(gameId);
        }
    }
}
```

- [ ] **Step 2: Format and verify compilation**

```bash
./gradlew spotlessApply && ./gradlew test
```

- [ ] **Step 3: Commit**

```bash
git add -A && git commit -m "add GameEventPublisher with per-game Reactor Sinks"
```

---

## Chunk 4: Converters + Type Resolution

### Task 4.1: Create event converters

**Files:**
- Create: `src/main/java/com/wilton/playground/core/controller/converter/GameSubscriptionEventToGameSubscriptionEventGraphQLDto.java`

- [ ] **Step 1: Create the dispatcher converter**

Uses exhaustive switch on the sealed interface:

```java
package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.event.BoxScoreSavedEventGraphQLDto;
import com.wilton.playground.core.controller.dto.event.GameEndedEventGraphQLDto;
import com.wilton.playground.core.controller.dto.event.GameParticipantAddedEventGraphQLDto;
import com.wilton.playground.core.controller.dto.event.GameParticipantRemovedEventGraphQLDto;
import com.wilton.playground.core.controller.dto.event.GameResultsFinalizedEventGraphQLDto;
import com.wilton.playground.core.controller.dto.event.GameResultsUnfinalizedEventGraphQLDto;
import com.wilton.playground.core.controller.dto.event.GameScoreUpdatedEventGraphQLDto;
import com.wilton.playground.core.controller.dto.event.GameStartedEventGraphQLDto;
import com.wilton.playground.core.controller.dto.event.GameSubscriptionEventGraphQLDto;
import com.wilton.playground.core.controller.dto.event.TeamRosterUpdatedEventGraphQLDto;
import com.wilton.playground.core.service.dto.event.BoxScoreSavedEvent;
import com.wilton.playground.core.service.dto.event.GameEndedEvent;
import com.wilton.playground.core.service.dto.event.GameParticipantAddedEvent;
import com.wilton.playground.core.service.dto.event.GameParticipantRemovedEvent;
import com.wilton.playground.core.service.dto.event.GameResultsFinalizedEvent;
import com.wilton.playground.core.service.dto.event.GameResultsUnfinalizedEvent;
import com.wilton.playground.core.service.dto.event.GameScoreUpdatedEvent;
import com.wilton.playground.core.service.dto.event.GameStartedEvent;
import com.wilton.playground.core.service.dto.event.GameSubscriptionEvent;
import com.wilton.playground.core.service.dto.event.TeamRosterUpdatedEvent;
import org.springframework.core.convert.converter.Converter;

public class GameSubscriptionEventToGameSubscriptionEventGraphQLDto
        implements Converter<GameSubscriptionEvent, GameSubscriptionEventGraphQLDto> {
    @Override
    public GameSubscriptionEventGraphQLDto convert(GameSubscriptionEvent source) {
        return switch (source) {
            case GameStartedEvent e -> new GameStartedEventGraphQLDto(e.gameId(), e.occurredAt());
            case GameEndedEvent e -> new GameEndedEventGraphQLDto(e.gameId(), e.occurredAt());
            case GameResultsFinalizedEvent e -> new GameResultsFinalizedEventGraphQLDto(e.gameId(), e.occurredAt());
            case GameResultsUnfinalizedEvent e -> new GameResultsUnfinalizedEventGraphQLDto(e.gameId(), e.occurredAt());
            case GameScoreUpdatedEvent e -> new GameScoreUpdatedEventGraphQLDto(e.gameId(), e.occurredAt(), e.participantId(), e.participationType());
            case GameParticipantAddedEvent e -> new GameParticipantAddedEventGraphQLDto(e.gameId(), e.occurredAt(), e.participantId(), e.participationType());
            case GameParticipantRemovedEvent e -> new GameParticipantRemovedEventGraphQLDto(e.gameId(), e.occurredAt(), e.participantId());
            case TeamRosterUpdatedEvent e -> new TeamRosterUpdatedEventGraphQLDto(e.gameId(), e.occurredAt(), e.teamInstanceId());
            case BoxScoreSavedEvent e -> new BoxScoreSavedEventGraphQLDto(e.gameId(), e.occurredAt(), e.boxScoreIds());
        };
    }
}
```

### Task 4.2: Register converter in `WebConfiguration`

**Files:**
- Modify: `src/main/java/com/wilton/playground/configuration/WebConfiguration.java`

- [ ] **Step 1: Add import and registration**

Add import:
```java
import com.wilton.playground.core.controller.converter.GameSubscriptionEventToGameSubscriptionEventGraphQLDto;
```

Add in `addFormatters()` in alphabetical position (after `GameToGameGraphQLDto`):
```java
registry.addConverter(new GameSubscriptionEventToGameSubscriptionEventGraphQLDto());
```

### Task 4.3: Add `GameEvent` type resolver in `GraphQLConfig`

**Files:**
- Modify: `src/main/java/com/wilton/playground/configuration/graphql/GraphQLConfig.java`

- [ ] **Step 1: Add imports for all 9 DTO types**

Add imports for all `*EventGraphQLDto` types from `com.wilton.playground.core.controller.dto.event`.

- [ ] **Step 2: Add type resolver**

Add after the existing `ChatMessageEvent` type resolver (before `.type("Resource", ...)`):

```java
.type("GameEvent", typeWiring -> typeWiring.typeResolver(env -> {
    Object javaObject = env.getObject();
    return switch (javaObject) {
        case GameStartedEventGraphQLDto ignored ->
            env.getSchema().getObjectType("GameStartedEvent");
        case GameEndedEventGraphQLDto ignored ->
            env.getSchema().getObjectType("GameEndedEvent");
        case GameResultsFinalizedEventGraphQLDto ignored ->
            env.getSchema().getObjectType("GameResultsFinalizedEvent");
        case GameResultsUnfinalizedEventGraphQLDto ignored ->
            env.getSchema().getObjectType("GameResultsUnfinalizedEvent");
        case GameScoreUpdatedEventGraphQLDto ignored ->
            env.getSchema().getObjectType("GameScoreUpdatedEvent");
        case GameParticipantAddedEventGraphQLDto ignored ->
            env.getSchema().getObjectType("GameParticipantAddedEvent");
        case GameParticipantRemovedEventGraphQLDto ignored ->
            env.getSchema().getObjectType("GameParticipantRemovedEvent");
        case TeamRosterUpdatedEventGraphQLDto ignored ->
            env.getSchema().getObjectType("TeamRosterUpdatedEvent");
        case BoxScoreSavedEventGraphQLDto ignored ->
            env.getSchema().getObjectType("BoxScoreSavedEvent");
        case null, default -> null;
    };
}))
```

- [ ] **Step 3: Format and verify compilation**

```bash
./gradlew spotlessApply && ./gradlew test
```

- [ ] **Step 4: Commit**

```bash
git add -A && git commit -m "add game subscription event converters and GraphQL type resolver"
```

---

## Chunk 5: Subscription Controller

### Task 5.0: Add `getIndividualParticipantStrict` to `GameParticipantService`

The controller needs to resolve individual participants by ID. `GameParticipantService` currently has `getTeamInstanceStrict` but no equivalent for individual participants.

**Files:**
- Modify: `src/main/java/com/wilton/playground/core/service/GameParticipantService.java`
- Modify: `src/main/java/com/wilton/playground/core/service/impl/GameParticipantServiceImpl.java`

- [ ] **Step 1: Add interface method**

```java
IndividualParticipant getIndividualParticipantStrict(Long id, PlaygroundPrincipal principal) throws ResourceNotFoundException;
```

- [ ] **Step 2: Add implementation**

```java
@Override
@Transactional(readOnly = true)
public IndividualParticipant getIndividualParticipantStrict(Long id, PlaygroundPrincipal principal)
        throws ResourceNotFoundException {
    return individualParticipantRepository
            .findById(id)
            .orElseThrow(() -> new ResourceNotFoundException(INDIVIDUAL_PARTICIPANT_RESOURCE_NAME, "id", id));
}
```

### Task 5.1: Create `GameSubscriptionController`

**Files:**
- Create: `src/main/java/com/wilton/playground/core/controller/GameSubscriptionController.java`

- [ ] **Step 1: Create the controller**

Uses `@BatchMapping` for the `game` field on the `GameEvent` interface (matching `ChatSubscriptionController` pattern — `@SchemaMapping` does not reliably resolve fields on GraphQL interface types). Uses `@SchemaMapping` for concrete-type-specific fields.

```java
package com.wilton.playground.core.controller;

import com.wilton.playground.common.core.SportType.ParticipationType;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.dto.IndividualParticipantGraphQLDto;
import com.wilton.playground.core.controller.dto.TeamInstanceGraphQLDto;
import com.wilton.playground.core.controller.dto.event.BoxScoreSavedEventGraphQLDto;
import com.wilton.playground.core.controller.dto.event.GameParticipantAddedEventGraphQLDto;
import com.wilton.playground.core.controller.dto.event.GameScoreUpdatedEventGraphQLDto;
import com.wilton.playground.core.controller.dto.event.GameSubscriptionEventGraphQLDto;
import com.wilton.playground.core.controller.dto.event.TeamRosterUpdatedEventGraphQLDto;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.IndividualParticipant;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.statistic.controller.dto.BasketballBoxScoreGraphQLDto;
import com.wilton.playground.statistic.service.BasketballBoxScoreService;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.common.domain.Scrollable;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.graphql.data.method.annotation.SubscriptionMapping;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;

@RestController
public class GameSubscriptionController {
    private final GameEventPublisher gameEventPublisher;
    private final GameService gameService;
    private final GameParticipantService gameParticipantService;
    private final BasketballBoxScoreService basketballBoxScoreService;
    private final ConversionService conversionService;

    @Autowired
    public GameSubscriptionController(
            GameEventPublisher gameEventPublisher,
            GameService gameService,
            GameParticipantService gameParticipantService,
            BasketballBoxScoreService basketballBoxScoreService,
            ConversionService conversionService) {
        this.gameEventPublisher = gameEventPublisher;
        this.gameService = gameService;
        this.gameParticipantService = gameParticipantService;
        this.basketballBoxScoreService = basketballBoxScoreService;
        this.conversionService = conversionService;
    }

    @PreAuthorize("isAuthenticated()")
    @SubscriptionMapping
    public Flux<GameSubscriptionEventGraphQLDto> gameEvents(
            @Argument Long gameId,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        return gameEventPublisher
                .subscribe(gameId)
                .map(event -> conversionService.convert(event, GameSubscriptionEventGraphQLDto.class));
    }

    @BatchMapping(typeName = "GameEvent", field = "game")
    public Map<GameSubscriptionEventGraphQLDto, GameGraphQLDto> game(
            List<GameSubscriptionEventGraphQLDto> events,
            @ContextValue PlaygroundPrincipal principal) {
        Set<Long> gameIds = events.stream()
                .map(GameSubscriptionEventGraphQLDto::gameId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<Long, GameGraphQLDto> gameCache = new HashMap<>();
        for (Long gameId : gameIds) {
            Game game = gameService.getGameStrict(gameId, principal);
            gameCache.put(gameId, conversionService.convert(game, GameGraphQLDto.class));
        }

        Map<GameSubscriptionEventGraphQLDto, GameGraphQLDto> result = new HashMap<>();
        for (GameSubscriptionEventGraphQLDto event : events) {
            result.put(event, gameCache.get(event.gameId()));
        }
        return result;
    }

    @SchemaMapping(typeName = "GameScoreUpdatedEvent", field = "participant")
    public Object scoreUpdatedParticipant(GameScoreUpdatedEventGraphQLDto event,
                                          @ContextValue PlaygroundPrincipal principal) {
        return resolveParticipant(event.participantId(), event.participationType(), principal);
    }

    @SchemaMapping(typeName = "GameParticipantAddedEvent", field = "participant")
    public Object participantAddedParticipant(GameParticipantAddedEventGraphQLDto event,
                                              @ContextValue PlaygroundPrincipal principal) {
        return resolveParticipant(event.participantId(), event.participationType(), principal);
    }

    @SchemaMapping(typeName = "TeamRosterUpdatedEvent", field = "teamInstance")
    public TeamInstanceGraphQLDto teamInstance(TeamRosterUpdatedEventGraphQLDto event,
                                               @ContextValue PlaygroundPrincipal principal) {
        TeamInstance teamInstance = gameParticipantService.getTeamInstanceStrict(event.teamInstanceId(), principal);
        return conversionService.convert(teamInstance, TeamInstanceGraphQLDto.class);
    }

    @SchemaMapping(typeName = "BoxScoreSavedEvent", field = "basketballBoxScores")
    public List<BasketballBoxScoreGraphQLDto> basketballBoxScores(BoxScoreSavedEventGraphQLDto event,
                                                                  @ContextValue PlaygroundPrincipal principal) {
        var scrollable = Scrollable.ofSize(Math.max(event.boxScoreIds().size(), 10));
        return basketballBoxScoreService
                .getBoxScores(Set.of(event.gameId()), Set.of(), scrollable, principal, null)
                .getContent()
                .stream()
                .filter(bs -> event.boxScoreIds().contains(bs.getId()))
                .map(bs -> conversionService.convert(bs, BasketballBoxScoreGraphQLDto.class))
                .toList();
    }

    private Object resolveParticipant(Long participantId, ParticipationType type, PlaygroundPrincipal principal) {
        if (type == ParticipationType.TEAM) {
            TeamInstance teamInstance = gameParticipantService.getTeamInstanceStrict(participantId, principal);
            return conversionService.convert(teamInstance, TeamInstanceGraphQLDto.class);
        } else {
            IndividualParticipant participant =
                    gameParticipantService.getIndividualParticipantStrict(participantId, principal);
            return conversionService.convert(participant, IndividualParticipantGraphQLDto.class);
        }
    }
}
```

- [ ] **Step 2: Format and verify compilation**

```bash
./gradlew spotlessApply && ./gradlew test
```

- [ ] **Step 3: Commit**

```bash
git add -A && git commit -m "add GameSubscriptionController with @SubscriptionMapping and @SchemaMapping resolvers"
```

---

## Chunk 6: Event Publishing in Services

Wire up `GameEventPublisher.publish()` calls in all relevant mutation services.

### Task 6.1: Add event publishing to `GameLifecycleServiceImpl`

**Files:**
- Modify: `src/main/java/com/wilton/playground/core/service/impl/GameLifecycleServiceImpl.java`

- [ ] **Step 1: Inject `GameEventPublisher`**

Add to constructor:
```java
private final GameEventPublisher gameEventPublisher;
```

- [ ] **Step 2: Publish game subscription events in `startGame` and `endGame`**

In the existing `afterCommit()` callbacks, add game event publishing alongside the existing ApplicationEvent:

```java
// In startGame afterCommit:
gameEventPublisher.publish(new com.wilton.playground.core.service.dto.event.GameStartedEvent(id, eventTime));

// In endGame afterCommit:
gameEventPublisher.publish(new com.wilton.playground.core.service.dto.event.GameEndedEvent(id, eventTime));
```

- [ ] **Step 3: Add afterCommit + event publishing to `finalizeGameResults`**

Wrap the existing save in a `TransactionSynchronizationManager.registerSynchronization` afterCommit pattern (currently missing):

```java
game = gameRepository.save(game);

TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
    @Override
    public void afterCommit() {
        gameEventPublisher.publish(new GameResultsFinalizedEvent(gameId, Instant.now()));
    }
});
```

- [ ] **Step 4: Add afterCommit + event publishing to `unfinalizeGameResults`**

Same pattern as finalizeGameResults:

```java
game = gameRepository.save(game);

TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
    @Override
    public void afterCommit() {
        gameEventPublisher.publish(new GameResultsUnfinalizedEvent(gameId, Instant.now()));
    }
});
```

### Task 6.2: Add event publishing to `GameParticipantServiceImpl`

**Files:**
- Modify: `src/main/java/com/wilton/playground/core/service/impl/GameParticipantServiceImpl.java`

- [ ] **Step 1: Inject `GameEventPublisher`**

Add to constructor parameters and field.

- [ ] **Step 2: Publish events in participant create methods**

In `createIndividualParticipant` after save:
```java
TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
    @Override
    public void afterCommit() {
        gameEventPublisher.publish(new GameParticipantAddedEvent(
                game.getId(), Instant.now(), saved.getId(), ParticipationType.INDIVIDUAL));
    }
});
```

In `createTeamInstance` after save:
```java
TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
    @Override
    public void afterCommit() {
        gameEventPublisher.publish(new GameParticipantAddedEvent(
                game.getId(), Instant.now(), saved.getId(), ParticipationType.TEAM));
    }
});
```

In `createTeamInstances` after saveAll:
```java
TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
    @Override
    public void afterCommit() {
        savedTeamInstances.forEach(ti -> gameEventPublisher.publish(
                new GameParticipantAddedEvent(game.getId(), Instant.now(), ti.getId(), ParticipationType.TEAM)));
    }
});
```

- [ ] **Step 3: Publish events in participant update methods**

In `updateTeamInstance` — use `ArgumentValue.isOmitted()` to determine which events to emit. Add after the save, wrapped in afterCommit:

```java
Long savedTeamInstanceId = teamInstance.getId();
Long savedGameId = game.getId();
TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
    @Override
    public void afterCommit() {
        if (!request.getMetadata().isOmitted()) {
            gameEventPublisher.publish(new GameScoreUpdatedEvent(
                    savedGameId, Instant.now(), savedTeamInstanceId, ParticipationType.TEAM));
        }
        if (!request.getPlayerIds().isOmitted()) {
            gameEventPublisher.publish(new TeamRosterUpdatedEvent(
                    savedGameId, Instant.now(), savedTeamInstanceId));
        }
    }
});
```

In `updateTeamInstances` — same logic per team instance in the loop, wrapped in a single afterCommit:

```java
TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
    @Override
    public void afterCommit() {
        for (UpdateTeamInstanceRequest request : requests) {
            TeamInstance ti = teamInstanceMap.get(request.getId());
            if (ti == null) continue;
            Long tiGameId = ti.getGame().getId();
            if (!request.getMetadata().isOmitted()) {
                gameEventPublisher.publish(new GameScoreUpdatedEvent(
                        tiGameId, Instant.now(), ti.getId(), ParticipationType.TEAM));
            }
            if (!request.getPlayerIds().isOmitted()) {
                gameEventPublisher.publish(new TeamRosterUpdatedEvent(
                        tiGameId, Instant.now(), ti.getId()));
            }
        }
    }
});
```

In `updateIndividualParticipant` — if `metadata` was provided:
```java
Long savedParticipantId = individualParticipant.getId();
Long savedGameId = individualParticipant.getGame().getId();
TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
    @Override
    public void afterCommit() {
        if (!request.getMetadata().isOmitted()) {
            gameEventPublisher.publish(new GameScoreUpdatedEvent(
                    savedGameId, Instant.now(), savedParticipantId, ParticipationType.INDIVIDUAL));
        }
    }
});
```

In `updateIndividualParticipants` — same pattern, one afterCommit wrapping a loop over requests.

- [ ] **Step 4: Publish events in participant delete methods**

**Important:** Delete methods that return `Optional` must only publish events inside the `isPresent()` branch. Capture entity IDs before deletion for use in the afterCommit callback.

In `deleteIndividualParticipant` — add inside the `if (participantOptional.isPresent())` branch, after the delete call:
```java
Long deletedGameId = game.getId();
Long deletedParticipantId = participant.getId();
TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
    @Override
    public void afterCommit() {
        gameEventPublisher.publish(new GameParticipantRemovedEvent(
                deletedGameId, Instant.now(), deletedParticipantId));
    }
});
```

In `deleteTeamInstance` — add inside the `if (teamInstanceOpt.isPresent())` branch, after `deleteById`:
```java
Long deletedGameId = game.getId();
TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
    @Override
    public void afterCommit() {
        gameEventPublisher.publish(new GameParticipantRemovedEvent(
                deletedGameId, Instant.now(), id));
    }
});
```

In `deleteIndividualParticipants` (bulk) — capture game IDs from loaded entities before deletion:
```java
// Capture before deletion
Map<Long, Long> participantToGameId = participants.stream()
        .collect(Collectors.toMap(IndividualParticipant::getId, ip -> ip.getGame().getId()));
// ... existing delete logic ...
TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
    @Override
    public void afterCommit() {
        participantToGameId.forEach((participantId, gameId) ->
                gameEventPublisher.publish(new GameParticipantRemovedEvent(
                        gameId, Instant.now(), participantId)));
    }
});
```

In `deleteTeamInstances` (bulk) — same pattern, capture game IDs from the loaded `teamInstances` list before deletion.

- [ ] **Step 5: Publish events in roster mutation methods**

In `addPlayerToTeamInstance`, `addPlayersToTeamInstance`, `removePlayerFromTeamInstance`, `removePlayersFromTeamInstance`:
```java
gameEventPublisher.publish(new TeamRosterUpdatedEvent(game.getId(), Instant.now(), teamInstanceId));
```

All publishes wrapped in `TransactionSynchronizationManager.registerSynchronization` afterCommit.

- [ ] **Step 6: Format and verify compilation**

```bash
./gradlew spotlessApply && ./gradlew test
```

- [ ] **Step 7: Commit**

```bash
git add -A && git commit -m "wire up GameEventPublisher in GameLifecycleServiceImpl and GameParticipantServiceImpl"
```

---

## Chunk 7: Cross-Module Bridge for Box Score Events

### Task 7.1: Create `GameEventBridgeListener`

**Files:**
- Create: `src/main/java/com/wilton/playground/core/listener/GameEventBridgeListener.java`

- [ ] **Step 1: Update `BasketballScoreChangeApplicationEvent` to carry box score IDs**

The design spec requires "one event per save operation, not one per box score." The current `BasketballScoreChangeApplicationEvent` only carries `gameId`. Update it to include `List<Long> boxScoreIds`:

```java
// BasketballScoreChangeApplicationEvent.java
public record BasketballScoreChangeApplicationEvent(Long gameId, List<Long> boxScoreIds) {}
```

- [ ] **Step 2: Update `BasketballBoxScoreServiceImpl` to publish a single event per operation**

In `saveBoxScore`:
```java
publisher.publishEvent(new BasketballScoreChangeApplicationEvent(
        boxScore.getGame().getId(), List.of(boxScore.getId())));
```

In `saveBoxScores` — replace the per-box-score `forEach` loop with a single event:
```java
TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
    @Override
    public void afterCommit() {
        List<Long> ids = boxScores.stream().map(BasketballBoxScore::getId).toList();
        publisher.publishEvent(new BasketballScoreChangeApplicationEvent(
                boxScores.getFirst().getGame().getId(), ids));
    }
});
```

- [ ] **Step 3: Create the bridge listener**

Listens for `BasketballScoreChangeApplicationEvent` from the statistic module and forwards to `GameEventPublisher`:

```java
package com.wilton.playground.core.listener;

import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.dto.event.BoxScoreSavedEvent;
import com.wilton.playground.statistic.listener.dto.BasketballScoreChangeApplicationEvent;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Component
public class GameEventBridgeListener {
    private final GameEventPublisher gameEventPublisher;

    @Autowired
    public GameEventBridgeListener(GameEventPublisher gameEventPublisher) {
        this.gameEventPublisher = gameEventPublisher;
    }

    @EventListener
    public void onBasketballScoreChange(BasketballScoreChangeApplicationEvent event) {
        gameEventPublisher.publish(new BoxScoreSavedEvent(
                event.gameId(), Instant.now(), event.boxScoreIds()));
    }
}
```

- [ ] **Step 2: Format and verify compilation**

```bash
./gradlew spotlessApply && ./gradlew test
```

- [ ] **Step 3: Commit**

```bash
git add -A && git commit -m "add GameEventBridgeListener to forward box score events to game subscription publisher"
```

---

## Chunk 8: Tests

### Task 8.1: Create `GameSubscriptionControllerGraphQlTest`

**Files:**
- Create: `src/test/java/com/wilton/playground/core/controller/GameSubscriptionControllerGraphQlTest.java`

- [ ] **Step 1: Create the test class**

Follow the pattern from `ChatSubscriptionControllerGraphQlTest`:

```java
package com.wilton.playground.core.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.core.controller.dto.event.GameStartedEventGraphQLDto;
import com.wilton.playground.core.controller.dto.event.GameSubscriptionEventGraphQLDto;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.dto.event.GameStartedEvent;
import com.wilton.playground.core.service.dto.event.GameSubscriptionEvent;
import com.wilton.playground.statistic.service.BasketballBoxScoreService;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.core.convert.ConversionService;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

@GraphQlTest(GameSubscriptionController.class)
class GameSubscriptionControllerGraphQlTest extends AbstractGraphQlTest {

    @MockitoBean
    private GameEventPublisher gameEventPublisher;

    @MockitoBean
    private GameService gameService;

    @MockitoBean
    private GameParticipantService gameParticipantService;

    @MockitoBean
    private BasketballBoxScoreService basketballBoxScoreService;

    @MockitoBean
    private ConversionService conversionService;

    @Test
    void gameEvents_streamsEvents() {
        var principal = createPrincipal("user-1");
        setAuthentication(principal);

        var serviceEvent = new GameStartedEvent(1L, Instant.now());
        var dto = new GameStartedEventGraphQLDto(1L, Instant.now());

        when(gameEventPublisher.subscribe(1L)).thenReturn(Flux.just(serviceEvent));
        when(conversionService.convert(any(GameSubscriptionEvent.class), eq(GameSubscriptionEventGraphQLDto.class)))
                .thenReturn(dto);

        Flux<GameStartedEventGraphQLDto> result = graphQlTester
                .document("""
                        subscription {
                          gameEvents(gameId: "1") {
                            __typename
                            ... on GameStartedEvent {
                              occurredAt
                            }
                          }
                        }
                        """)
                .executeSubscription()
                .toFlux("gameEvents", GameStartedEventGraphQLDto.class);

        StepVerifier.create(result).expectNextCount(1).verifyComplete();
    }

    @Test
    void gameEvents_streamsEmptyFlux_whenNoEvents() {
        var principal = createPrincipal("user-2");
        setAuthentication(principal);

        when(gameEventPublisher.subscribe(1L)).thenReturn(Flux.empty());

        Flux<GameStartedEventGraphQLDto> result = graphQlTester
                .document("""
                        subscription {
                          gameEvents(gameId: "1") {
                            __typename
                          }
                        }
                        """)
                .executeSubscription()
                .toFlux("gameEvents", GameStartedEventGraphQLDto.class);

        StepVerifier.create(result).verifyComplete();
    }

    @Test
    void gameEvents_streamsMultipleEvents() {
        var principal = createPrincipal("user-3");
        setAuthentication(principal);

        var event1 = new GameStartedEvent(1L, Instant.now());
        var event2 = new GameStartedEvent(1L, Instant.now());

        var dto1 = new GameStartedEventGraphQLDto(1L, Instant.now());
        var dto2 = new GameStartedEventGraphQLDto(1L, Instant.now());

        when(gameEventPublisher.subscribe(1L)).thenReturn(Flux.just(event1, event2));
        when(conversionService.convert(eq(event1), eq(GameSubscriptionEventGraphQLDto.class)))
                .thenReturn(dto1);
        when(conversionService.convert(eq(event2), eq(GameSubscriptionEventGraphQLDto.class)))
                .thenReturn(dto2);

        Flux<GameStartedEventGraphQLDto> result = graphQlTester
                .document("""
                        subscription {
                          gameEvents(gameId: "1") {
                            __typename
                          }
                        }
                        """)
                .executeSubscription()
                .toFlux("gameEvents", GameStartedEventGraphQLDto.class);

        StepVerifier.create(result).expectNextCount(2).verifyComplete();
    }
}
```

### Task 8.2: Create `GameEventPublisherImplTest`

**Files:**
- Create: `src/test/java/com/wilton/playground/core/service/impl/GameEventPublisherImplTest.java`

- [ ] **Step 1: Create unit test for the publisher**

```java
package com.wilton.playground.core.service.impl;

import com.wilton.playground.core.service.dto.event.GameStartedEvent;
import com.wilton.playground.core.service.dto.event.GameSubscriptionEvent;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

class GameEventPublisherImplTest {

    @Test
    void subscribe_receivesPublishedEvents() {
        var publisher = new GameEventPublisherImpl();
        var event = new GameStartedEvent(1L, Instant.now());

        StepVerifier.create(publisher.subscribe(1L).take(1))
                .then(() -> publisher.publish(event))
                .expectNext(event)
                .verifyComplete();
    }

    @Test
    void subscribe_isolatesGameIds() {
        var publisher = new GameEventPublisherImpl();
        var event1 = new GameStartedEvent(1L, Instant.now());
        var event2 = new GameStartedEvent(2L, Instant.now());

        StepVerifier.create(publisher.subscribe(1L).take(1))
                .then(() -> {
                    publisher.publish(event2); // different game, should not arrive
                    publisher.publish(event1); // correct game
                })
                .expectNext(event1)
                .verifyComplete();
    }

    @Test
    void publish_noSubscribers_doesNotThrow() {
        var publisher = new GameEventPublisherImpl();
        var event = new GameStartedEvent(1L, Instant.now());
        publisher.publish(event); // should not throw
    }
}
```

### Task 8.3: Create `GameSubscriptionEventToGameSubscriptionEventGraphQLDtoTest`

**Files:**
- Create: `src/test/java/com/wilton/playground/core/controller/converter/GameSubscriptionEventToGameSubscriptionEventGraphQLDtoTest.java`

- [ ] **Step 1: Create converter test**

Test that each service event type converts to the correct DTO type:

```java
package com.wilton.playground.core.controller.converter;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.core.SportType.ParticipationType;
import com.wilton.playground.core.controller.dto.event.*;
import com.wilton.playground.core.service.dto.event.*;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class GameSubscriptionEventToGameSubscriptionEventGraphQLDtoTest {
    private final GameSubscriptionEventToGameSubscriptionEventGraphQLDto converter =
            new GameSubscriptionEventToGameSubscriptionEventGraphQLDto();

    @Test
    void convertsGameStartedEvent() {
        var event = new GameStartedEvent(1L, Instant.now());
        var result = converter.convert(event);
        assertThat(result).isInstanceOf(GameStartedEventGraphQLDto.class);
        assertThat(result.gameId()).isEqualTo(1L);
    }

    @Test
    void convertsGameEndedEvent() {
        var event = new GameEndedEvent(1L, Instant.now());
        assertThat(converter.convert(event)).isInstanceOf(GameEndedEventGraphQLDto.class);
    }

    @Test
    void convertsGameScoreUpdatedEvent() {
        var event = new GameScoreUpdatedEvent(1L, Instant.now(), 10L, ParticipationType.TEAM);
        var result = converter.convert(event);
        assertThat(result).isInstanceOf(GameScoreUpdatedEventGraphQLDto.class);
        var dto = (GameScoreUpdatedEventGraphQLDto) result;
        assertThat(dto.participantId()).isEqualTo(10L);
        assertThat(dto.participationType()).isEqualTo(ParticipationType.TEAM);
    }

    @Test
    void convertsBoxScoreSavedEvent() {
        var event = new BoxScoreSavedEvent(1L, Instant.now(), List.of(100L, 200L));
        var result = converter.convert(event);
        assertThat(result).isInstanceOf(BoxScoreSavedEventGraphQLDto.class);
        assertThat(((BoxScoreSavedEventGraphQLDto) result).boxScoreIds()).containsExactly(100L, 200L);
    }
}
```

- [ ] **Step 2: Run all tests**

```bash
./gradlew spotlessApply && ./gradlew test
```

- [ ] **Step 3: Commit**

```bash
git add -A && git commit -m "add tests for game subscription controller, event publisher, and converter"
```

---

## Review Gates

Before each commit, dispatch two subagents:
1. **code-reviewer** — review the staged changes for bugs, logic errors, security issues, and adherence to project conventions
2. **code-simplifier** — review for clarity, consistency, and maintainability

Fix any issues found before committing.
