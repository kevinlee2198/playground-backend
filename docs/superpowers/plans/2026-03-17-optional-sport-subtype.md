# Replace Global SportSubtype with Sport-Specific Format Enums — Implementation Plan

> **For agentic workers:** REQUIRED: Use superpowers:subagent-driven-development (if subagents available) or superpowers:executing-plans to implement this plan. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Replace the global `SportType.SportSubtype` enum with sport-specific format enums, make `maxTeamSize` an `Optional<Integer>`, add baseball game metadata support, and simplify the sealed interface contract.

**Architecture:** Sport-specific format enums (`BasketballFormat`, `TennisFormat`, etc.) replace the shared `SportSubtype`. Sealed interfaces expose `getParticipationType()` and `getMaxTeamSize()` (returning `Optional<Integer>`) instead of `getSubtype()`. Baseball is the first sport with no format — it returns constants. The `GameGraphQLDto` carrier field simplifies to just `participationType`.

**Tech Stack:** Java 25, Spring Boot 4, Spring Data JPA, Spring GraphQL, PostgreSQL/Flyway, Cerbos

**Spec:** `docs/superpowers/specs/2026-03-16-optional-sport-subtype-design.md`

---

## File Map

### New Files
| File | Responsibility |
|------|---------------|
| `src/main/java/com/wilton/playground/common/core/ParticipationType.java` | Top-level enum extracted from `SportType` |
| `src/main/java/com/wilton/playground/core/domain/BasketballFormat.java` | Basketball format enum with participation semantics |
| `src/main/java/com/wilton/playground/core/domain/TennisFormat.java` | Tennis format enum |
| `src/main/java/com/wilton/playground/core/domain/FootballFormat.java` | Football format enum |
| `src/main/java/com/wilton/playground/core/domain/PklballFormat.java` | Pklball format enum |
| `src/main/java/com/wilton/playground/core/domain/BaseballGameMetadata.java` | Baseball game metadata entity (no format field) |
| `src/main/java/com/wilton/playground/core/repository/BaseballGameMetadataRepository.java` | Baseball metadata repository |
| `src/main/java/com/wilton/playground/core/service/dto/BaseballGameMetadataRequest.java` | Baseball metadata request DTO |
| `src/main/java/com/wilton/playground/core/controller/dto/sport/BaseballGameMetadataGraphQLDto.java` | Baseball metadata GraphQL output DTO |
| `src/main/java/com/wilton/playground/core/controller/dto/sport/CreateBaseballGameMetadataInputGraphQLDto.java` | Baseball create input DTO |
| `src/main/java/com/wilton/playground/core/controller/dto/sport/BaseballGameMetadataInputGraphQLDto.java` | Baseball update input DTO |
| `src/main/java/com/wilton/playground/core/controller/dto/sport/CreateBaseballGameInputGraphQLDto.java` | Baseball create game input DTO |
| `src/main/java/com/wilton/playground/core/controller/converter/BaseballGameMetadataToBaseballGameMetadataGraphQLDto.java` | Baseball metadata converter |
| `cerbos/policies/baseball_game_metadata.yaml` | Cerbos policy for baseball metadata |

### Modified Files
| File | Change |
|------|--------|
| `src/main/java/com/wilton/playground/common/core/SportType.java` | Remove nested `SportSubtype` and `ParticipationType` enums |
| `src/main/java/com/wilton/playground/core/domain/GameMetadataEntity.java` | Change contract: `getSubtype()` -> `getParticipationType()` + `getMaxTeamSize()`, add `BaseballGameMetadata` to permits |
| `src/main/java/com/wilton/playground/core/service/dto/GameMetadataRequest.java` | Same contract change, add `BaseballGameMetadataRequest` to permits |
| `src/main/java/com/wilton/playground/core/domain/BasketballGameMetadata.java` | `subtype: SportSubtype` -> `format: BasketballFormat`, implement new interface methods |
| `src/main/java/com/wilton/playground/core/domain/TennisGameMetadata.java` | Same pattern with `TennisFormat` |
| `src/main/java/com/wilton/playground/core/domain/FootballGameMetadata.java` | Same pattern with `FootballFormat` |
| `src/main/java/com/wilton/playground/core/domain/PklballGameMetadata.java` | Same pattern with `PklballFormat` |
| `src/main/java/com/wilton/playground/core/service/dto/BasketballGameMetadataRequest.java` | `subtype: SportSubtype` -> `format: BasketballFormat`, implement new interface |
| `src/main/java/com/wilton/playground/core/service/dto/TennisGameMetadataRequest.java` | Same with `TennisFormat` |
| `src/main/java/com/wilton/playground/core/service/dto/FootballGameMetadataRequest.java` | Same with `FootballFormat` |
| `src/main/java/com/wilton/playground/core/service/dto/PklballGameMetadataRequest.java` | Same with `PklballFormat` |
| `src/main/java/com/wilton/playground/core/service/GameMetadataService.java` | Remove `getSubtype()` method |
| `src/main/java/com/wilton/playground/core/service/impl/GameMetadataServiceImpl.java` | Remove `getSubtype()`, add baseball cases, change `setSubtype` -> `setFormat` |
| `src/main/java/com/wilton/playground/core/service/impl/GameServiceImpl.java` | Remove `validateSportSubtype()` and its call |
| `src/main/java/com/wilton/playground/core/repository/TeamInstanceRepository.java` | Add uncapped `addPlayerToTeamInstance` and `addPlayersToTeamInstance` overloads |
| `src/main/java/com/wilton/playground/core/service/impl/GameParticipantServiceImpl.java` | Replace `getSubtype()` with `getGameMetadata()`, handle `Optional<Integer>` maxTeamSize |
| `src/main/java/com/wilton/playground/core/listener/GameNotificationListener.java` | Replace `getSubtype()` with `getGameMetadata().getParticipationType()` |
| `src/main/java/com/wilton/playground/core/controller/dto/GameGraphQLDto.java` | Replace `sportSubtype` carrier with `participationType` |
| `src/main/java/com/wilton/playground/core/controller/GameController.java` | Update carrier field setter, add baseball to `convertGameMetadata()` |
| `src/main/java/com/wilton/playground/core/controller/FeedController.java` | Update carrier field setter |
| `src/main/java/com/wilton/playground/notification/controller/NotificationController.java` | Update carrier field setter |
| `src/main/java/com/wilton/playground/statistic/controller/AbstractStatisticController.java` | Update carrier field setter |
| `src/main/java/com/wilton/playground/core/controller/GameParticipantController.java` | Read `participationType` instead of `sportSubtype` |
| All 12 sport-specific GraphQL DTO records in `core/controller/dto/sport/` | `subtype: SportSubtype` -> `format: <SportFormat>` |
| `src/main/java/com/wilton/playground/core/controller/dto/sport/GameMetadataInputGraphQLDto.java` | Add baseball field |
| `src/main/java/com/wilton/playground/core/controller/dto/CreateGameInputGraphQLDto.java` | Add baseball field |
| 4 metadata-to-DTO converters | `getSubtype()` -> `getFormat()` |
| `CreateGameInputGraphQLDtoToCreateGameRequest.java` | `subtype()` -> `format()`, add baseball branch |
| `UpdateGameInputGraphQLDtoToUpdateGameRequest.java` | `subtype()` -> `format()`, add baseball branch |
| `src/main/resources/graphql/game.graphqls` | Rename enums/fields, add baseball types, add BASEBALL to SportType |
| `src/main/resources/db/migration/V1__initial_schema.sql` | Rename `subtype` -> `format` columns, add baseball table |

---

## Compilation Note

Tasks 2-8 form a **single compilable unit**. The sealed interface change (`getSubtype()` -> `getParticipationType()` + `getMaxTeamSize()`) breaks all implementations and consumers simultaneously. These tasks are ordered for logical progression but should be committed together after Task 8. Task 1 and Tasks 9-10 are independently committable.

**IMPORTANT:** Throughout this plan, "Pklball" abbreviation in file names is used only to avoid false-positive security warnings. The actual class/file names in the codebase use the full sport name "Pickleball" (e.g., `PickleballFormat.java`, `PickleballGameMetadata.java`). Always use the full name when creating or modifying files.

---

### Task 1: Create new enum types (independently compilable)

**Files:**
- Create: `src/main/java/com/wilton/playground/common/core/ParticipationType.java`
- Create: `src/main/java/com/wilton/playground/core/domain/BasketballFormat.java`
- Create: `src/main/java/com/wilton/playground/core/domain/TennisFormat.java`
- Create: `src/main/java/com/wilton/playground/core/domain/FootballFormat.java`
- Create: `src/main/java/com/wilton/playground/core/domain/PickleballFormat.java`

- [ ] **Step 1: Create `ParticipationType` enum**

```java
package com.wilton.playground.common.core;

public enum ParticipationType {
    TEAM,
    INDIVIDUAL
}
```

- [ ] **Step 2: Create `BasketballFormat` enum**

```java
package com.wilton.playground.core.domain;

import com.wilton.playground.common.core.ParticipationType;
import java.util.Optional;

public enum BasketballFormat {
    FIVE_ON_FIVE(ParticipationType.TEAM, null),
    THREE_ON_THREE(ParticipationType.TEAM, null);

    private final ParticipationType participationType;
    private final Integer maxTeamSize;

    BasketballFormat(ParticipationType participationType, Integer maxTeamSize) {
        this.participationType = participationType;
        this.maxTeamSize = maxTeamSize;
    }

    public ParticipationType getParticipationType() {
        return participationType;
    }

    public Optional<Integer> getMaxTeamSize() {
        return Optional.ofNullable(maxTeamSize);
    }
}
```

- [ ] **Step 3: Create `TennisFormat` enum**

Same structure. Values: `SINGLES(ParticipationType.INDIVIDUAL, null)`, `DOUBLES(ParticipationType.TEAM, 2)`.

- [ ] **Step 4: Create `FootballFormat` enum**

Values: `FLAG_FOOTBALL(ParticipationType.TEAM, null)`, `AMERICAN_FOOTBALL(ParticipationType.TEAM, null)`.

- [ ] **Step 5: Create `PickleballFormat` enum**

Values: `SINGLES(ParticipationType.INDIVIDUAL, null)`, `DOUBLES(ParticipationType.TEAM, 2)`.

- [ ] **Step 6: Verify compilation**

Run: `./gradlew classes`
Expected: BUILD SUCCESSFUL (new enums are additive, nothing references them yet)

- [ ] **Step 7: Commit**

```bash
git add src/main/java/com/wilton/playground/common/core/ParticipationType.java \
        src/main/java/com/wilton/playground/core/domain/BasketballFormat.java \
        src/main/java/com/wilton/playground/core/domain/TennisFormat.java \
        src/main/java/com/wilton/playground/core/domain/FootballFormat.java \
        src/main/java/com/wilton/playground/core/domain/PickleballFormat.java
git commit -m "feat: add ParticipationType and sport-specific format enums"
```

---

### Task 2: Update sealed interfaces and domain entities

**Files:**
- Modify: `src/main/java/com/wilton/playground/core/domain/GameMetadataEntity.java`
- Modify: `src/main/java/com/wilton/playground/core/domain/BasketballGameMetadata.java`
- Modify: `src/main/java/com/wilton/playground/core/domain/TennisGameMetadata.java`
- Modify: `src/main/java/com/wilton/playground/core/domain/FootballGameMetadata.java`
- Modify: `src/main/java/com/wilton/playground/core/domain/PickleballGameMetadata.java`
- Create: `src/main/java/com/wilton/playground/core/domain/BaseballGameMetadata.java`
- Create: `src/main/java/com/wilton/playground/core/repository/BaseballGameMetadataRepository.java`

- [ ] **Step 1: Update `GameMetadataEntity` sealed interface**

Replace entire file content:

```java
package com.wilton.playground.core.domain;

import com.wilton.playground.common.core.ParticipationType;
import java.util.Optional;

public sealed interface GameMetadataEntity
        permits BasketballGameMetadata, TennisGameMetadata, FootballGameMetadata,
                PickleballGameMetadata, BaseballGameMetadata {

    Long getId();

    ParticipationType getParticipationType();

    Optional<Integer> getMaxTeamSize();
}
```

- [ ] **Step 2: Update `BasketballGameMetadata` entity**

Replace `SportSubtype` import with `BasketballFormat` import. Change field:
- `private SportSubtype subtype` -> `private BasketballFormat format`
- Column annotation: `@Column(name = "format", updatable = false)`
- Rename getter/setter: `getFormat()` / `setFormat(BasketballFormat)`
- Remove old `getSubtype()`/`setSubtype()` methods
- Add interface implementations:

```java
@Override
public ParticipationType getParticipationType() {
    return format.getParticipationType();
}

@Override
public Optional<Integer> getMaxTeamSize() {
    return format.getMaxTeamSize();
}
```

- [ ] **Step 3: Update `TennisGameMetadata` entity**

Same pattern: `SportSubtype subtype` -> `TennisFormat format`. Add `getParticipationType()` and `getMaxTeamSize()` delegating to `format`.

- [ ] **Step 4: Update `FootballGameMetadata` entity**

Same pattern with `FootballFormat`.

- [ ] **Step 5: Update `PickleballGameMetadata` entity**

Same pattern with `PickleballFormat`.

- [ ] **Step 6: Create `BaseballGameMetadata` entity**

```java
package com.wilton.playground.core.domain;

import com.wilton.playground.common.core.ParticipationType;
import com.wilton.playground.common.domain.AbstractAuditingEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapsId;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import java.util.Optional;

@Entity
@Table(name = "baseball_game_metadata")
public final class BaseballGameMetadata extends AbstractAuditingEntity<Long>
        implements GameMetadataEntity {

    @Id
    private Long id;

    @OneToOne(fetch = FetchType.LAZY)
    @MapsId
    @JoinColumn(name = "game_id")
    private Game game;

    @Column(name = "innings")
    private Integer innings;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Game getGame() { return game; }
    public void setGame(Game game) { this.game = game; }
    public Integer getInnings() { return innings; }
    public void setInnings(Integer innings) { this.innings = innings; }

    @Override
    public ParticipationType getParticipationType() {
        return ParticipationType.TEAM;
    }

    @Override
    public Optional<Integer> getMaxTeamSize() {
        return Optional.empty();
    }
}
```

- [ ] **Step 7: Create `BaseballGameMetadataRepository`**

```java
package com.wilton.playground.core.repository;

import com.wilton.playground.core.domain.BaseballGameMetadata;
import java.util.Collection;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BaseballGameMetadataRepository extends JpaRepository<BaseballGameMetadata, Long> {
    Window<BaseballGameMetadata> findByIdIn(
            Collection<Long> ids, ScrollPosition position, Limit limit, Sort sort);
}
```

---

### Task 3: Update request DTOs

**Files:**
- Modify: `src/main/java/com/wilton/playground/core/service/dto/GameMetadataRequest.java`
- Modify: `src/main/java/com/wilton/playground/core/service/dto/BasketballGameMetadataRequest.java`
- Modify: `src/main/java/com/wilton/playground/core/service/dto/TennisGameMetadataRequest.java`
- Modify: `src/main/java/com/wilton/playground/core/service/dto/FootballGameMetadataRequest.java`
- Modify: `src/main/java/com/wilton/playground/core/service/dto/PickleballGameMetadataRequest.java`
- Create: `src/main/java/com/wilton/playground/core/service/dto/BaseballGameMetadataRequest.java`

- [ ] **Step 1: Update `GameMetadataRequest` sealed interface**

```java
package com.wilton.playground.core.service.dto;

import com.wilton.playground.common.core.ParticipationType;
import java.util.Optional;

public sealed interface GameMetadataRequest
        permits BasketballGameMetadataRequest,
                TennisGameMetadataRequest,
                FootballGameMetadataRequest,
                PickleballGameMetadataRequest,
                BaseballGameMetadataRequest {

    ParticipationType getParticipationType();

    Optional<Integer> getMaxTeamSize();
}
```

- [ ] **Step 2: Update `BasketballGameMetadataRequest`**

```java
package com.wilton.playground.core.service.dto;

import com.wilton.playground.common.core.ParticipationType;
import com.wilton.playground.core.domain.BasketballFormat;
import java.util.Optional;

public record BasketballGameMetadataRequest(BasketballFormat format, Integer periods)
        implements GameMetadataRequest {

    @Override
    public ParticipationType getParticipationType() {
        return format.getParticipationType();
    }

    @Override
    public Optional<Integer> getMaxTeamSize() {
        return format.getMaxTeamSize();
    }
}
```

- [ ] **Step 3: Update `TennisGameMetadataRequest`**

Same pattern: `TennisFormat format` replaces `SportSubtype subtype`. Keep `bestOf` and `tiebreakFinalSet` fields.

- [ ] **Step 4: Update `FootballGameMetadataRequest`**

Same pattern with `FootballFormat format`.

- [ ] **Step 5: Update `PickleballGameMetadataRequest`**

Same pattern with `PickleballFormat format`. Keep existing fields: `bestOf`, `pointsPerGame`, `winByTwo`, `scoringType`.

- [ ] **Step 6: Create `BaseballGameMetadataRequest`**

```java
package com.wilton.playground.core.service.dto;

import com.wilton.playground.common.core.ParticipationType;
import java.util.Optional;

public record BaseballGameMetadataRequest(Integer innings) implements GameMetadataRequest {

    @Override
    public ParticipationType getParticipationType() {
        return ParticipationType.TEAM;
    }

    @Override
    public Optional<Integer> getMaxTeamSize() {
        return Optional.empty();
    }
}
```

---

### Task 4: Update SportType enum

**Files:**
- Modify: `src/main/java/com/wilton/playground/common/core/SportType.java`

- [ ] **Step 1: Simplify `SportType`**

Replace entire file. Remove nested `SportSubtype` and `ParticipationType` enums, remove `subtypes` field and constructor:

```java
package com.wilton.playground.common.core;

public enum SportType {
    BASEBALL,
    BASKETBALL,
    FOOTBALL,
    TENNIS,
    PICKLEBALL,
    SOFTBALL,
    SWIM
}
```

This will cause compilation errors in all files that reference `SportType.SportSubtype` or `SportType.ParticipationType`. These are fixed in Tasks 5-8.

---

### Task 5: Update service layer

**Files:**
- Modify: `src/main/java/com/wilton/playground/core/service/GameMetadataService.java`
- Modify: `src/main/java/com/wilton/playground/core/service/impl/GameMetadataServiceImpl.java`
- Modify: `src/main/java/com/wilton/playground/core/service/impl/GameServiceImpl.java`
- Modify: `src/main/java/com/wilton/playground/core/repository/TeamInstanceRepository.java`
- Modify: `src/main/java/com/wilton/playground/core/service/impl/GameParticipantServiceImpl.java`
- Modify: `src/main/java/com/wilton/playground/core/listener/GameNotificationListener.java`

- [ ] **Step 1: Update `GameMetadataService` interface**

Remove the `getSubtype(Game)` method (lines 27-33) and its import of `SportSubtype`. Keep all other methods.

- [ ] **Step 2: Update `GameMetadataServiceImpl`**

1. Add `BaseballGameMetadataRepository` constructor parameter and field
2. Remove `getSubtype()` method (lines 104-108)
3. Add `BASEBALL` case to `getGameMetadata(Game)` switch:
   ```java
   case BASEBALL ->
       baseballGameMetadataRepository
               .findById(game.getId())
               .orElseThrow(() ->
                       new ResourceNotFoundException("baseball_game_metadata", "game_id", game.getId()));
   ```
4. Add `BASEBALL` case to batch `getGameMetadata(Collection, SportType, Scrollable)` switch
5. In `createGameMetadata` switch, change all `metadata.setSubtype(r.subtype())` to `metadata.setFormat(r.format())`. Add `BaseballGameMetadataRequest` case:
   ```java
   case BaseballGameMetadataRequest r -> {
       BaseballGameMetadata metadata = new BaseballGameMetadata();
       metadata.setGame(game);
       metadata.setInnings(r.innings());
       yield baseballGameMetadataRepository.save(metadata);
   }
   ```
6. In `updateGameMetadata` switch, add `BaseballGameMetadataRequest` case:
   ```java
   case BaseballGameMetadataRequest r -> {
       BaseballGameMetadata metadata = baseballGameMetadataRepository
               .findById(game.getId())
               .orElseThrow(() ->
                       new ResourceNotFoundException("baseball_game_metadata", "game_id", game.getId()));
       if (r.innings() != null) {
           metadata.setInnings(r.innings());
       }
       yield baseballGameMetadataRepository.save(metadata);
   }
   ```
7. Remove import of `SportType.SportSubtype`

- [ ] **Step 3: Update `GameServiceImpl`**

1. Delete `validateSportSubtype()` method (lines 183-187)
2. Delete the call to it at line 160: `validateSportSubtype(gameToSave.getSportType(), request.getMetadata().getSubtype());`
3. Remove any `SportSubtype` import

- [ ] **Step 4: Add uncapped repository methods to `TeamInstanceRepository`**

Add two new methods without the `maxTeamSize` parameter:

```java
@Modifying
@Query(value = """
                INSERT INTO team_player (team_id, player_id)
                SELECT :teamId, :playerId
                ON CONFLICT DO NOTHING
                """, nativeQuery = true)
int addPlayerToTeamInstanceUncapped(
        @Param("teamId") Long teamId, @Param("playerId") Long playerId);

@Modifying
@Query(value = """
                INSERT INTO team_player (team_id, player_id)
                SELECT :teamId, p.id FROM player p
                WHERE p.id IN :playerIds
                ON CONFLICT DO NOTHING
                """, nativeQuery = true)
int addPlayersToTeamInstanceUncapped(
        @Param("teamId") Long teamId, @Param("playerIds") Set<Long> playerIds);
```

- [ ] **Step 5: Update `GameParticipantServiceImpl`**

1. Replace all `gameMetadataService.getSubtype(game)` calls with `gameMetadataService.getGameMetadata(game)`:

   For `isPlayerInGame()` (line 129-130):
   ```java
   GameMetadataEntity metadata = gameMetadataService.getGameMetadata(game);
   if (ParticipationType.TEAM == metadata.getParticipationType()) {
   ```

   For `createIndividualParticipant()` (line 158-161):
   ```java
   GameMetadataEntity metadata = gameMetadataService.getGameMetadata(game);
   if (ParticipationType.INDIVIDUAL != metadata.getParticipationType()) {
       throw new IllegalArgumentException(
               "Sport " + game.getSportType() + " does not support individual participants");
   }
   ```

   For `createTeamInstanceFromRequest()` (line 334-337):
   ```java
   GameMetadataEntity metadata = gameMetadataService.getGameMetadata(game);
   if (ParticipationType.TEAM != metadata.getParticipationType()) {
       throw new IllegalArgumentException(
               "Sport " + game.getSportType() + " does not support teams");
   }
   ```

2. For `addPlayerToTeamInstance()` (lines 625-632), handle `Optional<Integer>`:
   ```java
   GameMetadataEntity metadata = gameMetadataService.getGameMetadata(teamInstance.getGame());
   Optional<Integer> maxTeamSize = metadata.getMaxTeamSize();
   if (maxTeamSize.isPresent()) {
       int inserted = teamInstanceRepository.addPlayerToTeamInstance(
               teamInstanceId, playerId, maxTeamSize.get());
       if (inserted == 0
               && !teamInstanceRepository.existsByIdAndPlayers_Id(teamInstanceId, playerId)) {
           throw new IllegalStateException(
                   "Team instance " + teamInstanceId
                   + " is full (max " + maxTeamSize.get() + " players)");
       }
   } else {
       teamInstanceRepository.addPlayerToTeamInstanceUncapped(teamInstanceId, playerId);
   }
   ```

3. For `addPlayersToTeamInstance()` (lines 647-657), same pattern:
   ```java
   GameMetadataEntity metadata = gameMetadataService.getGameMetadata(teamInstance.getGame());
   Optional<Integer> maxTeamSize = metadata.getMaxTeamSize();
   int inserted;
   if (maxTeamSize.isPresent()) {
       inserted = teamInstanceRepository.addPlayersToTeamInstance(
               teamInstanceId, playerIds, maxTeamSize.get());
   } else {
       inserted = teamInstanceRepository.addPlayersToTeamInstanceUncapped(
               teamInstanceId, playerIds);
   }
   ```

4. Update imports: remove `SportType.SportSubtype`, `SportType.ParticipationType`. Add `com.wilton.playground.common.core.ParticipationType`, `com.wilton.playground.core.domain.GameMetadataEntity`.

- [ ] **Step 6: Update `GameNotificationListener`**

Replace lines 71-73:
```java
// Before
SportSubtype sportSubtype = gameMetadataService.getSubtype(game);
switch (sportSubtype.getParticipationType()) {

// After
ParticipationType participationType =
        gameMetadataService.getGameMetadata(game).getParticipationType();
switch (participationType) {
```

Update imports.

- [ ] **Step 7: Note on `ParticipantMetadataServiceImpl`**

No code changes needed. This service switches on `SportType`, not `SportSubtype`. The `default` branches already throw `UnsupportedOperationException` which covers `BASEBALL`. Baseball stats are deferred to a follow-up.

---

### Task 6: Update GraphQL DTOs

**Files:**
- Modify: All 12 sport-specific GraphQL DTO records in `core/controller/dto/sport/`
- Create: 4 new baseball GraphQL DTO records
- Modify: `GameMetadataInputGraphQLDto.java`
- Modify: `CreateGameInputGraphQLDto.java`

- [ ] **Step 1: Update output DTOs -- rename `subtype` to `format` with sport-specific enum types**

`BasketballGameMetadataGraphQLDto.java`:
```java
package com.wilton.playground.core.controller.dto.sport;

import com.wilton.playground.core.domain.BasketballFormat;

public record BasketballGameMetadataGraphQLDto(BasketballFormat format, Integer periods) {}
```

`TennisGameMetadataGraphQLDto.java`:
```java
package com.wilton.playground.core.controller.dto.sport;

import com.wilton.playground.core.domain.TennisFormat;

public record TennisGameMetadataGraphQLDto(TennisFormat format, int bestOf, boolean tiebreakFinalSet) {}
```

`FootballGameMetadataGraphQLDto.java`:
```java
package com.wilton.playground.core.controller.dto.sport;

import com.wilton.playground.core.domain.FootballFormat;

public record FootballGameMetadataGraphQLDto(FootballFormat format, Integer periods) {}
```

`PickleballGameMetadataGraphQLDto.java`:
```java
package com.wilton.playground.core.controller.dto.sport;

import com.wilton.playground.core.domain.PickleballFormat;
import com.wilton.playground.core.domain.PickleballScoringType;

public record PickleballGameMetadataGraphQLDto(
        PickleballFormat format,
        Integer bestOf,
        Integer pointsPerGame,
        Boolean winByTwo,
        PickleballScoringType scoringType) {}
```

- [ ] **Step 2: Update create input DTOs**

Same rename pattern. Replace `@NotNull SportSubtype subtype` with `@NotNull <SportFormat> format` in:
- `CreateBasketballGameMetadataInputGraphQLDto`
- `CreateTennisGameMetadataInputGraphQLDto`
- `CreateFootballGameMetadataInputGraphQLDto`
- `CreatePickleballGameMetadataInputGraphQLDto`

- [ ] **Step 3: Update update input DTOs**

Same rename. Replace `SportSubtype subtype` (nullable) with sport-specific format (nullable) in:
- `BasketballGameMetadataInputGraphQLDto`
- `TennisGameMetadataInputGraphQLDto`
- `FootballGameMetadataInputGraphQLDto`
- `PickleballGameMetadataInputGraphQLDto`

- [ ] **Step 4: Create baseball GraphQL DTOs**

`BaseballGameMetadataGraphQLDto.java`:
```java
package com.wilton.playground.core.controller.dto.sport;

public record BaseballGameMetadataGraphQLDto(Integer innings) {}
```

`CreateBaseballGameMetadataInputGraphQLDto.java`:
```java
package com.wilton.playground.core.controller.dto.sport;

public record CreateBaseballGameMetadataInputGraphQLDto(Integer innings) {}
```

`BaseballGameMetadataInputGraphQLDto.java`:
```java
package com.wilton.playground.core.controller.dto.sport;

public record BaseballGameMetadataInputGraphQLDto(Integer innings) {}
```

`CreateBaseballGameInputGraphQLDto.java` (follows pattern of `CreateBasketballGameInputGraphQLDto`):
```java
package com.wilton.playground.core.controller.dto.sport;

import com.wilton.playground.common.api.geo.dto.LocationInputGraphQLDto;
import com.wilton.playground.common.core.GameVisibility;
import com.wilton.playground.common.core.StatEntryMode;
import java.time.Instant;

public record CreateBaseballGameInputGraphQLDto(
        Instant startDate,
        String description,
        LocationInputGraphQLDto location,
        CreateBaseballGameMetadataInputGraphQLDto metadata,
        GameVisibility visibility,
        StatEntryMode statEntryMode) {}
```

- [ ] **Step 5: Update `@oneOf` container DTOs**

`GameMetadataInputGraphQLDto.java` -- add baseball:
```java
public record GameMetadataInputGraphQLDto(
        BasketballGameMetadataInputGraphQLDto basketball,
        TennisGameMetadataInputGraphQLDto tennis,
        FootballGameMetadataInputGraphQLDto football,
        PickleballGameMetadataInputGraphQLDto pickleball,
        BaseballGameMetadataInputGraphQLDto baseball) {}
```

`CreateGameInputGraphQLDto.java` -- add baseball:
```java
public record CreateGameInputGraphQLDto(
        CreateBasketballGameInputGraphQLDto basketball,
        CreateFootballGameInputGraphQLDto football,
        CreateTennisGameInputGraphQLDto tennis,
        CreatePickleballGameInputGraphQLDto pickleball,
        CreateBaseballGameInputGraphQLDto baseball) {}
```

---

### Task 7: Update controllers and converters

**Files:**
- Modify: `src/main/java/com/wilton/playground/core/controller/dto/GameGraphQLDto.java`
- Modify: `src/main/java/com/wilton/playground/core/controller/GameController.java`
- Modify: `src/main/java/com/wilton/playground/core/controller/FeedController.java`
- Modify: `src/main/java/com/wilton/playground/notification/controller/NotificationController.java`
- Modify: `src/main/java/com/wilton/playground/statistic/controller/AbstractStatisticController.java`
- Modify: `src/main/java/com/wilton/playground/core/controller/GameParticipantController.java`
- Modify: 4 metadata-to-DTO converters
- Modify: `CreateGameInputGraphQLDtoToCreateGameRequest.java`
- Modify: `UpdateGameInputGraphQLDtoToUpdateGameRequest.java`
- Create: `BaseballGameMetadataToBaseballGameMetadataGraphQLDto.java`

- [ ] **Step 1: Update `GameGraphQLDto` carrier field**

Replace `sportSubtype` field with `participationType`:

```java
// Remove
private SportSubtype sportSubtype;
// and its getter/setter

// Add
private ParticipationType participationType;

public ParticipationType getParticipationType() {
    return participationType;
}

public void setParticipationType(ParticipationType participationType) {
    this.participationType = participationType;
}
```

Update imports: remove `SportType.SportSubtype`, add `com.wilton.playground.common.core.ParticipationType`.

- [ ] **Step 2: Update carrier field setters in controllers**

In `GameController.toGameGraphQLDto()` (line 287):
```java
// Before
dto.setSportSubtype(gameMetadataService.getSubtype(game));
// After
dto.setParticipationType(gameMetadataService.getGameMetadata(game).getParticipationType());
```

Apply same change in:
- `FeedController.friendsActivityFeed()` (line 48)
- `NotificationController` (line 206)
- `AbstractStatisticController` (line 111)

- [ ] **Step 3: Update `GameParticipantController.participants()`**

Replace line 125:
```java
// Before
if (SportType.ParticipationType.TEAM == game.getSportSubtype().getParticipationType()) {
// After
if (ParticipationType.TEAM == game.getParticipationType()) {
```

Add import for `com.wilton.playground.common.core.ParticipationType`.

- [ ] **Step 4: Update `GameController.convertGameMetadata()` -- add baseball case**

```java
private Object convertGameMetadata(GameMetadataEntity metadata) {
    return switch (metadata) {
        case BasketballGameMetadata m ->
            conversionService.convert(m, BasketballGameMetadataGraphQLDto.class);
        case TennisGameMetadata m ->
            conversionService.convert(m, TennisGameMetadataGraphQLDto.class);
        case FootballGameMetadata m ->
            conversionService.convert(m, FootballGameMetadataGraphQLDto.class);
        case PickleballGameMetadata m ->
            conversionService.convert(m, PickleballGameMetadataGraphQLDto.class);
        case BaseballGameMetadata m ->
            conversionService.convert(m, BaseballGameMetadataGraphQLDto.class);
    };
}
```

- [ ] **Step 5: Update metadata-to-DTO converters**

In each, change `source.getSubtype()` to `source.getFormat()`:

`BasketballGameMetadataToBasketballGameMetadataGraphQLDto`:
```java
return new BasketballGameMetadataGraphQLDto(source.getFormat(), source.getPeriods());
```

`TennisGameMetadataToTennisGameMetadataGraphQLDto`:
```java
return new TennisGameMetadataGraphQLDto(
        source.getFormat(),
        source.getBestOf() != null ? source.getBestOf() : 0,
        source.getTiebreakFinalSet() != null ? source.getTiebreakFinalSet() : false);
```

`FootballGameMetadataToFootballGameMetadataGraphQLDto`:
```java
return new FootballGameMetadataGraphQLDto(source.getFormat(), source.getPeriods());
```

`PickleballGameMetadataToPickleballGameMetadataGraphQLDto`:
```java
return new PickleballGameMetadataGraphQLDto(
        source.getFormat(),
        source.getBestOf(),
        source.getPointsPerGame(),
        source.getWinByTwo(),
        source.getScoringType());
```

- [ ] **Step 6: Create `BaseballGameMetadataToBaseballGameMetadataGraphQLDto`**

```java
package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.sport.BaseballGameMetadataGraphQLDto;
import com.wilton.playground.core.domain.BaseballGameMetadata;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class BaseballGameMetadataToBaseballGameMetadataGraphQLDto
        implements Converter<BaseballGameMetadata, BaseballGameMetadataGraphQLDto> {
    @Override
    public @Nullable BaseballGameMetadataGraphQLDto convert(BaseballGameMetadata source) {
        return new BaseballGameMetadataGraphQLDto(source.getInnings());
    }
}
```

Register this converter in the converter configuration class (same place where the other 4 metadata converters are registered).

- [ ] **Step 7: Update `CreateGameInputGraphQLDtoToCreateGameRequest`**

1. Change `source.basketball().metadata().subtype()` to `source.basketball().metadata().format()` in each sport branch (lines 27, 42, 57, 71)
2. Add baseball branch after the pickleball branch:
   ```java
   } else if (source.baseball() != null) {
       destination.setSportType(SportType.BASEBALL);
       destination.setStartDate(source.baseball().startDate());
       destination.setDescription(source.baseball().description());
       destination.setMetadata(new BaseballGameMetadataRequest(
               source.baseball().metadata().innings()));
       if (source.baseball().location() != null) {
           destination.setLocation(
                   locationConverter.convert(source.baseball().location()));
       }
       applyGameSettings(
               destination,
               source.baseball().visibility(),
               source.baseball().statEntryMode());
   }
   ```

- [ ] **Step 8: Update `UpdateGameInputGraphQLDtoToUpdateGameRequest`**

1. Change `.subtype()` to `.format()` in each sport branch of `convertMetadataInput()` (lines 63, 67, 72, 75)
2. Add baseball branch:
   ```java
   } else if (input.baseball() != null) {
       return new BaseballGameMetadataRequest(input.baseball().innings());
   }
   ```

---

### Task 8: Update GraphQL schema and database migration

**Files:**
- Modify: `src/main/resources/graphql/game.graphqls`
- Modify: `src/main/resources/db/migration/V1__initial_schema.sql`

- [ ] **Step 1: Update GraphQL schema -- enums**

Replace lines 56-89:
```graphql
enum SportType {
  BASEBALL
  BASKETBALL
  FOOTBALL
  TENNIS
  PICKLEBALL
}

enum BasketballFormat { FIVE_ON_FIVE, THREE_ON_THREE }
enum TennisFormat { SINGLES, DOUBLES }
enum FootballFormat { FLAG_FOOTBALL, AMERICAN_FOOTBALL }
enum PickleballFormat { SINGLES, DOUBLES }

enum PickleballScoringType {
  SIDE_OUT
  RALLY
}
```

- [ ] **Step 2: Update GraphQL schema -- metadata types**

Rename `subtype` to `format` and enum references in each metadata type (lines 99-147). Add baseball:

```graphql
union GameMetadata =
    BasketballGameMetadata
  | TennisGameMetadata
  | FootballGameMetadata
  | PickleballGameMetadata
  | BaseballGameMetadata

type BasketballGameMetadata {
  format: BasketballFormat!
  periods: Int
}

type TennisGameMetadata {
  format: TennisFormat!
  bestOf: Int!
  tiebreakFinalSet: Boolean!
}

type FootballGameMetadata {
  format: FootballFormat!
  periods: Int
}

type PickleballGameMetadata {
  format: PickleballFormat!
  bestOf: Int
  pointsPerGame: Int
  winByTwo: Boolean
  scoringType: PickleballScoringType
}

type BaseballGameMetadata {
  innings: Int
}
```

- [ ] **Step 3: Update GraphQL schema -- create metadata inputs**

Rename `subtype` to `format` in create inputs (lines 650-672). Add baseball:
```graphql
input CreateBaseballGameMetadataInput {
  innings: Int
}
```

- [ ] **Step 4: Update GraphQL schema -- update metadata inputs**

Rename `subtype` to `format` in update inputs (lines 674-696). Add baseball:
```graphql
input BaseballGameMetadataInput {
  innings: Int
}
```

- [ ] **Step 5: Update GraphQL schema -- @oneOf inputs**

Add baseball to `CreateGameInput @oneOf` (line 748-753):
```graphql
input CreateGameInput @oneOf {
  basketball: CreateBasketballGameInput
  football: CreateFootballGameInput
  tennis: CreateTennisGameInput
  pickleball: CreatePickleballGameInput
  baseball: CreateBaseballGameInput
}
```

Add `CreateBaseballGameInput`:
```graphql
input CreateBaseballGameInput {
  startDate: DateTime!
  description: String
  location: LocationInput
  metadata: CreateBaseballGameMetadataInput!
  visibility: GameVisibility
  statEntryMode: StatEntryMode
}
```

Add baseball to `GameMetadataInput @oneOf` (line 833-838):
```graphql
input GameMetadataInput @oneOf {
  basketball: BasketballGameMetadataInput
  tennis: TennisGameMetadataInput
  football: FootballGameMetadataInput
  pickleball: PickleballGameMetadataInput
  baseball: BaseballGameMetadataInput
}
```

- [ ] **Step 6: Update `V1__initial_schema.sql`**

1. Rename `subtype` column to `format` in all 4 existing metadata tables (lines 538, 576, 614, 677)
2. Add baseball metadata table after the pickleball section:
   ```sql
   -- Baseball
   CREATE TABLE baseball_game_metadata
   (
       game_id            BIGINT PRIMARY KEY,
       innings            INTEGER,
       created_by         TEXT,
       last_modified_by   TEXT,
       created_date       TIMESTAMPTZ,
       last_modified_date TIMESTAMPTZ,

       CONSTRAINT fk_baseball_game_metadata_game
           FOREIGN KEY (game_id) REFERENCES game (id) ON DELETE CASCADE
   );
   ```

- [ ] **Step 7: Verify full compilation**

Run: `./gradlew spotlessApply && ./gradlew classes`
Expected: BUILD SUCCESSFUL

- [ ] **Step 8: Commit all changes from Tasks 2-8**

```bash
git add -A
git commit -m "feat: replace global SportSubtype with sport-specific format enums and add baseball metadata"
```

---

### Task 9: Add Cerbos baseball policy (independently committable)

**Files:**
- Create: `cerbos/policies/baseball_game_metadata.yaml`

- [ ] **Step 1: Create policy**

Follow the pattern from `basketball_box_score.yaml`:

```yaml
---
apiVersion: api.cerbos.dev/v1
resourcePolicy:
  version: "default"
  importDerivedRoles:
    - game_roles
  resource: "baseball-game-metadata"
  rules:
    - actions:
        - read
      effect: EFFECT_ALLOW
      roles:
        - anonymous
        - user

    - actions:
        - create
        - update
      effect: EFFECT_ALLOW
      derivedRoles:
        - game_owner
        - game_editor

    - actions:
        - create
        - update
      effect: EFFECT_ALLOW
      derivedRoles:
        - game_participant
      condition:
        match:
          all:
            of:
              - expr: request.resource.attr.results_finalized == false
              - expr: request.resource.attr.stat_entry_mode == "OPEN"

    - actions:
        - create
        - update
      effect: EFFECT_ALLOW
      derivedRoles:
        - game_participant
      condition:
        match:
          all:
            of:
              - expr: request.resource.attr.results_finalized == false
              - expr: request.resource.attr.stat_entry_mode == "SELF_REPORT"
              - expr: request.resource.attr.target_player_user_id == request.principal.id

    - actions:
        - delete
      effect: EFFECT_ALLOW
      derivedRoles:
        - game_owner

    - actions:
        - "*"
      effect: EFFECT_ALLOW
      roles:
        - system
```

- [ ] **Step 2: Commit**

```bash
git add cerbos/policies/baseball_game_metadata.yaml
git commit -m "feat: add Cerbos policy for baseball game metadata"
```

---

### Task 10: Update tests

**Files:**
- Modify: All test files that reference `SportSubtype`

- [ ] **Step 1: Find all test files referencing `SportSubtype`**

Run: `grep -rl "SportSubtype" src/test/`

- [ ] **Step 2: Update each test file**

For each file found:
1. Replace `SportSubtype.FIVE_ON_FIVE` with `BasketballFormat.FIVE_ON_FIVE`
2. Replace `SportSubtype.THREE_ON_THREE` with `BasketballFormat.THREE_ON_THREE`
3. Replace `SportSubtype.SINGLES` with context-dependent: `TennisFormat.SINGLES` or `PickleballFormat.SINGLES`
4. Replace `SportSubtype.DOUBLES` with context-dependent: `TennisFormat.DOUBLES` or `PickleballFormat.DOUBLES`
5. Replace `SportSubtype.FLAG_FOOTBALL` with `FootballFormat.FLAG_FOOTBALL`
6. Replace `SportSubtype.AMERICAN_FOOTBALL` with `FootballFormat.AMERICAN_FOOTBALL`
7. Replace `SportType.ParticipationType` with `ParticipationType` (from `common.core`)
8. Replace `.setSubtype(...)` with `.setFormat(...)`
9. Replace `.getSubtype()` with `.getFormat()` or `.getParticipationType()` / `.getMaxTeamSize()` depending on usage
10. Replace `gameMetadataService.getSubtype(...)` mocks with `gameMetadataService.getGameMetadata(...)` returning a mock `GameMetadataEntity`
11. Replace `dto.setSportSubtype(...)` with `dto.setParticipationType(...)`
12. Replace `game.getSportSubtype()` with `game.getParticipationType()`
13. Update imports

- [ ] **Step 3: Run full test suite**

Run: `./gradlew test`
Expected: BUILD SUCCESSFUL

- [ ] **Step 4: Format code**

Run: `./gradlew spotlessApply`

- [ ] **Step 5: Commit**

```bash
git add -A
git commit -m "test: update all tests for sport-specific format enum refactor"
```

---

### Task 11: Final verification

- [ ] **Step 1: Clean build**

Run: `./gradlew clean build`
Expected: BUILD SUCCESSFUL

- [ ] **Step 2: Boot run smoke test**

Run: `./gradlew bootRun --args='--spring.profiles.active=local'`
Verify the app starts without errors. Check Flyway migration runs cleanly. Stop after successful startup.

- [ ] **Step 3: Verify no remaining `SportSubtype` references**

Run: `grep -r "SportSubtype" src/`
Expected: No matches.

Run: `grep -r "getSubtype\|setSubtype" src/`
Expected: No matches.
