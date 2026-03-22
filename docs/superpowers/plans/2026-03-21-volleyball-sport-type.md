# Volleyball Sport Type Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking. Use `add-sport-type` skill for pattern reference throughout.

**Goal:** Add volleyball as a new sport type with Indoor and Beach formats, team-only participation, set-based scoring, and a full statistics model.

**Architecture:** Follows the existing sealed-interface sport pattern. Volleyball is team-only (like baseball/football) but with set-based scoring (like tennis/pickleball). The `VolleyballFormat` enum carries `ParticipationType.TEAM` + `null` maxTeamSize for both formats. No individual metadata entities are created.

**Tech Stack:** Spring Boot 4, Spring GraphQL, JPA/Hibernate, PostgreSQL, Cerbos, JUnit 5/Mockito/Testcontainers

**Spec:** `docs/superpowers/specs/2026-03-21-volleyball-sport-type-design.md`

**Reference implementations:** Tennis (set-based scoring pattern), Basketball (team-only with format variants)

---

## Task 1: Format Enum + SportType

**Files:**
- Modify: `src/main/java/com/wilton/playground/common/core/SportType.java`
- Create: `src/main/java/com/wilton/playground/core/domain/sport/VolleyballFormat.java`

- [ ] **Step 1: Add VOLLEYBALL to SportType enum**

Add `VOLLEYBALL` after `SWIM` in `SportType.java`.

- [ ] **Step 2: Create VolleyballFormat enum**

Create `src/main/java/com/wilton/playground/core/domain/sport/VolleyballFormat.java`. Follow `TennisFormat.java` exactly:

```java
package com.wilton.playground.core.domain.sport;

import com.wilton.playground.common.core.ParticipationType;
import java.util.Optional;

public enum VolleyballFormat {
    INDOOR(ParticipationType.TEAM, null),
    BEACH(ParticipationType.TEAM, null);

    private final ParticipationType participationType;
    private final Integer maxTeamSize;

    VolleyballFormat(ParticipationType participationType, Integer maxTeamSize) {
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

- [ ] **Step 3: Verify compilation**

Run: `./gradlew spotlessApply && ./gradlew classes`
Expected: BUILD SUCCESSFUL (additive change, nothing references VOLLEYBALL yet)

- [ ] **Step 4: Commit**

```bash
git add src/main/java/com/wilton/playground/common/core/SportType.java \
       src/main/java/com/wilton/playground/core/domain/sport/VolleyballFormat.java
git commit -m "feat(volleyball): add VolleyballFormat enum and VOLLEYBALL sport type"
```

---

## Task 2: Domain Entities + Sealed Interface Permits

**Files:**
- Create: `src/main/java/com/wilton/playground/core/domain/sport/VolleyballGameMetadata.java`
- Create: `src/main/java/com/wilton/playground/core/domain/sport/VolleyballTeamMetadata.java`
- Create: `src/main/java/com/wilton/playground/core/domain/sport/VolleyballSetScore.java`
- Modify: `src/main/java/com/wilton/playground/core/domain/sport/GameMetadataEntity.java` (permits)
- Modify: `src/main/java/com/wilton/playground/core/domain/sport/TeamParticipantMetadataEntity.java` (permits)

- [ ] **Step 1: Create VolleyballGameMetadata entity**

Follow `TennisGameMetadata.java`. Fields: `id`, `game` (MapsId), `format` (VolleyballFormat, updatable=false), `bestOf` (Integer), `pointsPerSet` (Integer), `pointsPerFinalSet` (Integer), `winByTwo` (Boolean). Delegates `getParticipationType()` and `getMaxTeamSize()` to `format`.

- [ ] **Step 2: Create VolleyballTeamMetadata entity**

Follow `TennisTeamMetadata.java`. Fields: `id`, `teamInstance` (MapsId, OnDelete CASCADE), `setsWon` (int, default 0), `sets` (List<VolleyballSetScore>, OneToMany mappedBy="volleyballTeamMetadata", CASCADE, orphanRemoval, OrderBy "setNumber ASC").

- [ ] **Step 3: Create VolleyballSetScore entity**

Follow `TennisSetScore.java` but with **single FK only** (no individual metadata FK since volleyball is team-only):

```java
package com.wilton.playground.core.domain.sport;

import com.wilton.playground.common.domain.AbstractAuditingEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;

@Entity
@Table(name = "volleyball_set_score")
public class VolleyballSetScore extends AbstractAuditingEntity<Long> {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "volleyball_set_score_seq_gen")
    @SequenceGenerator(
            name = "volleyball_set_score_seq_gen",
            sequenceName = "volleyball_set_score_seq",
            allocationSize = 50)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "volleyball_team_metadata_id")
    private VolleyballTeamMetadata volleyballTeamMetadata;

    @Column(name = "set_number", nullable = false)
    private int setNumber;

    @Column(name = "points_scored", nullable = false)
    private int pointsScored;

    // getters and setters for all fields
}
```

- [ ] **Step 4: Update sealed interface permits**

Add `VolleyballGameMetadata` to `GameMetadataEntity.java` permits clause.
Add `VolleyballTeamMetadata` to `TeamParticipantMetadataEntity.java` permits clause.
Do NOT modify `IndividualParticipantMetadataEntity.java` (volleyball is team-only).

**Note:** After this step, compilation will FAIL due to non-exhaustive switch expressions in services/controllers. This is expected and will be fixed in later tasks.

- [ ] **Step 5: Commit**

```bash
git add src/main/java/com/wilton/playground/core/domain/sport/Volleyball*.java \
       src/main/java/com/wilton/playground/core/domain/sport/GameMetadataEntity.java \
       src/main/java/com/wilton/playground/core/domain/sport/TeamParticipantMetadataEntity.java
git commit -m "feat(volleyball): add domain entities and sealed interface permits"
```

---

## Task 3: Database Migration

**Files:**
- Modify: `src/main/resources/db/migration/V1__initial_schema.sql`

- [ ] **Step 1: Add sequences and tables to V1**

Add at the end of V1__initial_schema.sql (before any sport that comes after alphabetically, or at the end of the sport tables section):

```sql
-- Volleyball
CREATE SEQUENCE volleyball_set_score_seq INCREMENT BY 50;
CREATE SEQUENCE volleyball_statistics_seq INCREMENT BY 50;

CREATE TABLE volleyball_game_metadata (
    game_id            BIGINT PRIMARY KEY,
    format             TEXT NOT NULL,
    best_of            INTEGER,
    points_per_set     INTEGER,
    points_per_final_set INTEGER,
    win_by_two         BOOLEAN,
    created_by         TEXT,
    last_modified_by   TEXT,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,
    CONSTRAINT fk_volleyball_game_metadata_game
        FOREIGN KEY (game_id) REFERENCES game (id) ON DELETE CASCADE
);

CREATE TABLE volleyball_team_metadata (
    team_instance_id   BIGINT PRIMARY KEY,
    sets_won           INTEGER NOT NULL DEFAULT 0,
    created_by         TEXT,
    last_modified_by   TEXT,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,
    CONSTRAINT fk_volleyball_team_metadata_team
        FOREIGN KEY (team_instance_id) REFERENCES team_instance (id) ON DELETE CASCADE
);

CREATE TABLE volleyball_set_score (
    id                          BIGINT DEFAULT nextval('volleyball_set_score_seq') PRIMARY KEY,
    volleyball_team_metadata_id BIGINT NOT NULL,
    set_number                  INTEGER NOT NULL,
    points_scored               INTEGER NOT NULL,
    created_by                  TEXT,
    last_modified_by            TEXT,
    created_date                TIMESTAMPTZ,
    last_modified_date          TIMESTAMPTZ,
    CONSTRAINT fk_volleyball_set_score_team_metadata
        FOREIGN KEY (volleyball_team_metadata_id) REFERENCES volleyball_team_metadata (team_instance_id) ON DELETE CASCADE
);

CREATE TABLE volleyball_statistics (
    id                 BIGINT DEFAULT nextval('volleyball_statistics_seq') PRIMARY KEY,
    player_id          BIGINT NOT NULL,
    game_id            BIGINT NOT NULL,
    kills              INTEGER,
    attack_errors      INTEGER,
    attack_attempts    INTEGER,
    aces               INTEGER,
    service_errors     INTEGER,
    blocks             INTEGER,
    block_errors       INTEGER,
    digs               INTEGER,
    reception_errors   INTEGER,
    assists            INTEGER,
    points             INTEGER,
    created_by         TEXT,
    last_modified_by   TEXT,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,
    CONSTRAINT fk_volleyball_statistics_player FOREIGN KEY (player_id) REFERENCES player (id),
    CONSTRAINT fk_volleyball_statistics_game FOREIGN KEY (game_id) REFERENCES game (id),
    CONSTRAINT uq_volleyball_statistics_player_game UNIQUE (player_id, game_id)
);
```

- [ ] **Step 2: Commit**

```bash
git add src/main/resources/db/migration/V1__initial_schema.sql
git commit -m "feat(volleyball): add database tables and sequences"
```

---

## Task 4: Repositories

**Files:**
- Create: `src/main/java/com/wilton/playground/core/repository/sport/volleyball/VolleyballGameMetadataRepository.java`
- Create: `src/main/java/com/wilton/playground/core/repository/sport/volleyball/VolleyballTeamMetadataRepository.java`

- [ ] **Step 1: Create VolleyballGameMetadataRepository**

Follow `TennisGameMetadataRepository.java` (in `core/repository/sport/tennis/`):

```java
package com.wilton.playground.core.repository.sport.volleyball;

public interface VolleyballGameMetadataRepository extends JpaRepository<VolleyballGameMetadata, Long> {
    Window<VolleyballGameMetadata> findByIdIn(
            Collection<Long> ids, ScrollPosition position, Limit limit, Sort sort);
}
```

- [ ] **Step 2: Create VolleyballTeamMetadataRepository**

Follow `TennisTeamMetadataRepository.java` (in `core/repository/sport/tennis/`):

```java
package com.wilton.playground.core.repository.sport.volleyball;

public interface VolleyballTeamMetadataRepository extends JpaRepository<VolleyballTeamMetadata, Long> {
    Optional<VolleyballTeamMetadata> findByTeamInstanceId(Long teamInstanceId);
    Window<VolleyballTeamMetadata> findByIdIn(
            Collection<Long> ids, ScrollPosition position, Limit limit, Sort sort);
}
```

- [ ] **Step 3: Commit**

```bash
git add src/main/java/com/wilton/playground/core/repository/sport/volleyball/
git commit -m "feat(volleyball): add repository interfaces"
```

---

## Task 5: Service DTO + Sealed Permit

**Files:**
- Create: `src/main/java/com/wilton/playground/core/service/dto/sport/VolleyballGameMetadataRequest.java`
- Modify: `src/main/java/com/wilton/playground/core/service/dto/sport/GameMetadataRequest.java` (permits)

- [ ] **Step 1: Create VolleyballGameMetadataRequest**

Follow `TennisGameMetadataRequest.java`:

```java
package com.wilton.playground.core.service.dto.sport;

import com.wilton.playground.common.core.ParticipationType;
import com.wilton.playground.core.domain.sport.VolleyballFormat;
import java.util.Optional;

public record VolleyballGameMetadataRequest(
        VolleyballFormat format,
        Integer bestOf,
        Integer pointsPerSet,
        Integer pointsPerFinalSet,
        Boolean winByTwo)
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

- [ ] **Step 2: Add to GameMetadataRequest permits**

Add `VolleyballGameMetadataRequest` to the `permits` clause in `GameMetadataRequest.java`.

- [ ] **Step 3: Commit**

```bash
git add src/main/java/com/wilton/playground/core/service/dto/sport/VolleyballGameMetadataRequest.java \
       src/main/java/com/wilton/playground/core/service/dto/sport/GameMetadataRequest.java
git commit -m "feat(volleyball): add service DTO and sealed permit"
```

---

## Task 6: GraphQL Schema (game.graphqls)

**Files:**
- Modify: `src/main/resources/graphql/game.graphqls`

- [ ] **Step 1: Add enums, types, inputs, and union members**

In `game.graphqls`:

1. Add `VOLLEYBALL` to `SportType` enum
2. Add `VolleyballFormat` enum (INDOOR, BEACH)
3. Add `VolleyballGameMetadata` to `GameMetadata` union
4. Add `type VolleyballGameMetadata { format: VolleyballFormat!, bestOf: Int, pointsPerSet: Int, pointsPerFinalSet: Int, winByTwo: Boolean }`
5. Add `VolleyballParticipantMetadata` to `ParticipantMetadata` union
6. Add `type VolleyballParticipantMetadata { setsWon: Int!, sets: [VolleyballSetScore!]! }`
7. Add `type VolleyballSetScore { pointsScored: Int! }`
8. Add `input CreateVolleyballGameMetadataInput`, `input VolleyballGameMetadataInput`
9. Add `input CreateVolleyballGameInput` (startDate, description, location, metadata, visibility, statEntryMode)
10. Add `input VolleyballParticipantMetadataInput`, `input VolleyballSetScoreInput`
11. Add `volleyball` field to `CreateGameInput @oneOf`, `GameMetadataInput @oneOf`, `ParticipantMetadataInput @oneOf`

See spec for exact field definitions.

- [ ] **Step 2: Commit**

```bash
git add src/main/resources/graphql/game.graphqls
git commit -m "feat(volleyball): add GraphQL schema types and inputs"
```

---

## Task 7: GraphQL DTOs

**Files (all in `src/main/java/com/wilton/playground/core/controller/dto/sport/volleyball/`):**
- Create: `VolleyballGameMetadataGraphQLDto.java`
- Create: `VolleyballParticipantMetadataGraphQLDto.java`
- Create: `VolleyballSetScoreGraphQLDto.java`
- Create: `CreateVolleyballGameInputGraphQLDto.java`
- Create: `CreateVolleyballGameMetadataInputGraphQLDto.java`
- Create: `VolleyballGameMetadataInputGraphQLDto.java`
- Create: `VolleyballParticipantMetadataInputGraphQLDto.java`
- Create: `VolleyballSetScoreInputGraphQLDto.java`
- Modify: `src/main/java/com/wilton/playground/core/controller/dto/CreateGameInputGraphQLDto.java`
- Modify: `src/main/java/com/wilton/playground/core/controller/dto/GameMetadataInputGraphQLDto.java`
- Modify: `src/main/java/com/wilton/playground/core/controller/dto/ParticipantMetadataInputGraphQLDto.java`

- [ ] **Step 1: Create output DTOs**

Follow tennis pattern. All are Java records:
- `VolleyballGameMetadataGraphQLDto(VolleyballFormat format, Integer bestOf, Integer pointsPerSet, Integer pointsPerFinalSet, Boolean winByTwo)`
- `VolleyballParticipantMetadataGraphQLDto(int setsWon, List<VolleyballSetScoreGraphQLDto> sets)`
- `VolleyballSetScoreGraphQLDto(int pointsScored)`

- [ ] **Step 2: Create input DTOs**

Follow tennis pattern:
- `CreateVolleyballGameInputGraphQLDto(Instant startDate, String description, CreateVolleyballGameMetadataInputGraphQLDto metadata, LocationInputGraphQLDto location, GameVisibility visibility, StatEntryMode statEntryMode)` -- `@NotNull` on startDate and metadata
- `CreateVolleyballGameMetadataInputGraphQLDto(VolleyballFormat format, Integer bestOf, Integer pointsPerSet, Integer pointsPerFinalSet, Boolean winByTwo)` -- `@NotNull` on format
- `VolleyballGameMetadataInputGraphQLDto(VolleyballFormat format, Integer bestOf, Integer pointsPerSet, Integer pointsPerFinalSet, Boolean winByTwo)` -- no @NotNull (update)
- `VolleyballParticipantMetadataInputGraphQLDto(int setsWon, @NotNull List<VolleyballSetScoreInputGraphQLDto> sets)` -- primitive `int` for setsWon (non-null by definition), `@NotNull` on sets list
- `VolleyballSetScoreInputGraphQLDto(int pointsScored)`

- [ ] **Step 3: Update @oneOf DTO records**

Add `CreateVolleyballGameInputGraphQLDto volleyball` to `CreateGameInputGraphQLDto`.
Add `VolleyballGameMetadataInputGraphQLDto volleyball` to `GameMetadataInputGraphQLDto`.
Add `VolleyballParticipantMetadataInputGraphQLDto volleyball` to `ParticipantMetadataInputGraphQLDto`.

- [ ] **Step 4: Commit**

```bash
git add src/main/java/com/wilton/playground/core/controller/dto/
git commit -m "feat(volleyball): add GraphQL DTOs"
```

---

## Task 8: Core Converters + WebConfiguration

**Files (converters in `src/main/java/com/wilton/playground/core/controller/converter/sport/volleyball/`):**
- Create: `VolleyballGameMetadataToVolleyballGameMetadataGraphQLDto.java`
- Create: `VolleyballTeamMetadataToVolleyballParticipantMetadataGraphQLDto.java`
- Create: `VolleyballSetScoreToVolleyballSetScoreGraphQLDto.java`
- Modify: `src/main/java/com/wilton/playground/core/controller/converter/CreateGameInputGraphQLDtoToCreateGameRequest.java`
- Modify: `src/main/java/com/wilton/playground/core/controller/converter/UpdateGameInputGraphQLDtoToUpdateGameRequest.java`
- Modify: `src/main/java/com/wilton/playground/configuration/WebConfiguration.java`

- [ ] **Step 1: Create VolleyballSetScoreToVolleyballSetScoreGraphQLDto**

Follow `TennisSetScoreToTennisSetScoreGraphQLDto.java`:
```java
// Converter<VolleyballSetScore, VolleyballSetScoreGraphQLDto>
return new VolleyballSetScoreGraphQLDto(source.getPointsScored());
```

- [ ] **Step 2: Create VolleyballGameMetadataToVolleyballGameMetadataGraphQLDto**

Follow `TennisGameMetadataToTennisGameMetadataGraphQLDto.java`:
```java
// Converter<VolleyballGameMetadata, VolleyballGameMetadataGraphQLDto>
return new VolleyballGameMetadataGraphQLDto(
    source.getFormat(), source.getBestOf(), source.getPointsPerSet(),
    source.getPointsPerFinalSet(), source.getWinByTwo());
```

- [ ] **Step 3: Create VolleyballTeamMetadataToVolleyballParticipantMetadataGraphQLDto**

Follow `TennisTeamMetadataToTennisParticipantMetadataGraphQLDto.java`. Instantiate `VolleyballSetScoreToVolleyballSetScoreGraphQLDto` as a field, use it to map sets:
```java
// Converter<VolleyballTeamMetadata, VolleyballParticipantMetadataGraphQLDto>
private final VolleyballSetScoreToVolleyballSetScoreGraphQLDto setScoreConverter = new ...();
return new VolleyballParticipantMetadataGraphQLDto(
    source.getSetsWon(),
    source.getSets().stream().map(setScoreConverter::convert).toList());
```

- [ ] **Step 4: Update CreateGameInputGraphQLDtoToCreateGameRequest**

Add `else if (source.volleyball() != null)` block after pickleball, following the exact same pattern:

```java
} else if (source.volleyball() != null) {
    destination.setSportType(SportType.VOLLEYBALL);
    destination.setStartDate(source.volleyball().startDate());
    destination.setDescription(source.volleyball().description());
    destination.setMetadata(new VolleyballGameMetadataRequest(
            source.volleyball().metadata().format(),
            source.volleyball().metadata().bestOf(),
            source.volleyball().metadata().pointsPerSet(),
            source.volleyball().metadata().pointsPerFinalSet(),
            source.volleyball().metadata().winByTwo()));
    if (source.volleyball().location() != null) {
        destination.setLocation(
                locationConverter.convert(source.volleyball().location()));
    }
    applyGameSettings(
            destination,
            source.volleyball().visibility(),
            source.volleyball().statEntryMode());
}
```

Add `import com.wilton.playground.core.service.dto.sport.VolleyballGameMetadataRequest;`.

- [ ] **Step 5: Update UpdateGameInputGraphQLDtoToUpdateGameRequest**

Add `else if (input.volleyball() != null)` block in `convertMetadataInput()`. Follow the tennis/pickleball pattern.

- [ ] **Step 6: Register core converters in WebConfiguration**

Add 3 core converters in alphabetical position:
```java
registry.addConverter(new VolleyballGameMetadataToVolleyballGameMetadataGraphQLDto());
registry.addConverter(new VolleyballSetScoreToVolleyballSetScoreGraphQLDto());
registry.addConverter(new VolleyballTeamMetadataToVolleyballParticipantMetadataGraphQLDto());
```

- [ ] **Step 7: Commit**

```bash
git add src/main/java/com/wilton/playground/core/controller/converter/ \
       src/main/java/com/wilton/playground/configuration/WebConfiguration.java
git commit -m "feat(volleyball): add core converters and WebConfiguration registrations"
```

---

## Task 9: Service Switch Statements

**Files:**
- Modify: `src/main/java/com/wilton/playground/core/service/impl/GameMetadataServiceImpl.java`
- Modify: `src/main/java/com/wilton/playground/core/service/impl/ParticipantMetadataServiceImpl.java`

- [ ] **Step 1: Update GameMetadataServiceImpl**

1. Add `VolleyballGameMetadataRepository` as a constructor parameter.
2. Add `case VOLLEYBALL ->` in `getGameMetadata(Game)` and `getGameMetadata(Collection, SportType, Scrollable)`.
3. Add `case VolleyballGameMetadataRequest r ->` in `createGameMetadata()`: create entity, set format + all metadata fields from request, save.
4. Add `case VolleyballGameMetadataRequest r ->` in `updateGameMetadata()`: find existing, update non-null fields from request, save.

Follow the pickleball cases as the closest analog (format + multiple optional fields).

- [ ] **Step 2: Update ParticipantMetadataServiceImpl**

1. Add `VolleyballTeamMetadataRepository` as a constructor parameter.
2. Add `case VOLLEYBALL ->` in all switch statements:
   - `createTeamMetadata`: create VolleyballTeamMetadata, set teamInstance, save
   - `getTeamMetadata(Long, SportType)`: findByTeamInstanceId
   - `getTeamMetadata(Collection, SportType, Scrollable)`: findByIdIn
   - `updateTeamMetadata`: validate input (volleyball field present), update setsWon, replace sets list with new VolleyballSetScore entities

**Important for updateTeamMetadata:** Follow the tennis pattern for set replacement -- clear existing sets, create new VolleyballSetScore entities from input, set the parent reference, add to the list.

3. Do NOT add any `case VOLLEYBALL ->` to `createIndividualMetadata`, `getIndividualMetadata`, or `updateIndividualMetadata` -- volleyball is team-only. These switches use `SportType` (not the sealed interface), so the existing `default` or other cases will handle it.

- [ ] **Step 3: Verify compilation**

Run: `./gradlew spotlessApply && ./gradlew classes`
Expected: BUILD SUCCESSFUL (all sealed interface switch cases now covered)

- [ ] **Step 4: Commit**

```bash
git add src/main/java/com/wilton/playground/core/service/impl/GameMetadataServiceImpl.java \
       src/main/java/com/wilton/playground/core/service/impl/ParticipantMetadataServiceImpl.java
git commit -m "feat(volleyball): add service switch cases for game and participant metadata"
```

---

## Task 10: Controller Switch Statements

**Files:**
- Modify: `src/main/java/com/wilton/playground/core/controller/GameController.java`
- Modify: `src/main/java/com/wilton/playground/core/controller/GameParticipantController.java`

- [ ] **Step 1: Update GameController.convertGameMetadata**

Add:
```java
case VolleyballGameMetadata m -> conversionService.convert(m, VolleyballGameMetadataGraphQLDto.class);
```

- [ ] **Step 2: Update GameParticipantController.convertTeamMetadata**

Add:
```java
case VolleyballTeamMetadata m -> conversionService.convert(m, VolleyballParticipantMetadataGraphQLDto.class);
```

Do NOT modify `convertIndividualMetadata` (volleyball is team-only).

- [ ] **Step 3: Verify compilation**

Run: `./gradlew spotlessApply && ./gradlew classes`
Expected: BUILD SUCCESSFUL

- [ ] **Step 4: Commit**

```bash
git add src/main/java/com/wilton/playground/core/controller/GameController.java \
       src/main/java/com/wilton/playground/core/controller/GameParticipantController.java
git commit -m "feat(volleyball): add controller switch cases"
```

---

## Task 11: Statistics Module -- Entity, Repository, Service DTO

**Files:**
- Create: `src/main/java/com/wilton/playground/statistic/domain/volleyball/VolleyballStatistics.java`
- Create: `src/main/java/com/wilton/playground/statistic/repository/VolleyballStatisticsRepository.java`
- Create: `src/main/java/com/wilton/playground/statistic/service/dto/VolleyballStatisticsSaveRequest.java`
- Create: `src/main/java/com/wilton/playground/statistic/service/VolleyballStatisticsService.java`

- [ ] **Step 1: Create VolleyballStatistics entity**

Follow `TennisStatistics.java`. Extends `AbstractStatistic`:

```java
@Entity
@Table(name = "volleyball_statistics",
       uniqueConstraints = @UniqueConstraint(columnNames = {"player_id", "game_id"}))
@SequenceGenerator(name = "statistic_seq_gen",
                   sequenceName = "volleyball_statistics_seq",
                   allocationSize = 50)
public class VolleyballStatistics extends AbstractStatistic {
    // Fields: kills, attackErrors, attackAttempts, aces, serviceErrors,
    //         blocks, blockErrors, digs, receptionErrors, assists, points
    // All Integer, all nullable
    // Add calculatePoints() method: points = kills + aces + blocks (null if all three null)
}
```

- [ ] **Step 2: Create VolleyballStatisticsRepository**

Follow `TennisStatisticsRepository.java`. Standard `JpaRepository<VolleyballStatistics, Long>` with window query methods.

- [ ] **Step 3: Create VolleyballStatisticsSaveRequest**

Follow `TennisStatisticsSaveRequest.java` exactly. Builder pattern with `ArgumentValue<Integer>` for each stat field (kills, attackErrors, attackAttempts, aces, serviceErrors, blocks, blockErrors, digs, receptionErrors, assists). Extends `AbstractStatisticSaveRequest`.

- [ ] **Step 4: Create VolleyballStatisticsService interface**

Follow `TennisStatisticsService.java`:
- `getStatistics(Set<Long> gameIds, Set<Long> playerIds, Scrollable, PlaygroundPrincipal, BlockedUserContext) -> Window<VolleyballStatistics>`
- `saveStatistics(VolleyballStatisticsSaveRequest, PlaygroundPrincipal, BlockedUserContext) -> VolleyballStatistics`
- `saveStatisticsBulk(Set<VolleyballStatisticsSaveRequest>, PlaygroundPrincipal, BlockedUserContext) -> List<VolleyballStatistics>`
- `deleteStatistics(Set<Long> gameIds, Set<Long> playerIds, PlaygroundPrincipal) -> List<VolleyballStatistics>`

- [ ] **Step 5: Commit**

```bash
git add src/main/java/com/wilton/playground/statistic/domain/volleyball/ \
       src/main/java/com/wilton/playground/statistic/repository/VolleyballStatisticsRepository.java \
       src/main/java/com/wilton/playground/statistic/service/dto/VolleyballStatisticsSaveRequest.java \
       src/main/java/com/wilton/playground/statistic/service/VolleyballStatisticsService.java
git commit -m "feat(volleyball): add statistics entity, repository, service DTO, and service interface"
```

---

## Task 12: Statistics Module -- Service Implementation

**Files:**
- Create: `src/main/java/com/wilton/playground/statistic/service/impl/VolleyballStatisticsServiceImpl.java`

- [ ] **Step 1: Create VolleyballStatisticsServiceImpl**

Follow `TennisStatisticsServiceImpl.java`. Extends `AbstractStatisticService`, implements `VolleyballStatisticsService`. Key behavior:
- `saveStatistics`: find-or-create by player+game, apply each `ArgumentValue` field if present, call `calculatePoints()`, save
- `saveStatisticsBulk`: same but for multiple requests, verify all same gameId
- `getStatistics`: use repository with filter, apply blocked user filtering
- `deleteStatistics`: find matching, check Cerbos delete permission, delete
- Cerbos resource name: `"volleyball-statistics"`
- Sport type validation: `SportType.VOLLEYBALL`

- [ ] **Step 2: Commit**

```bash
git add src/main/java/com/wilton/playground/statistic/service/impl/VolleyballStatisticsServiceImpl.java
git commit -m "feat(volleyball): add statistics service implementation"
```

---

## Task 13: Statistics Module -- GraphQL Schema, DTOs, Converters, Controller

**Files:**
- Modify: `src/main/resources/graphql/statistics.graphqls`
- Modify: `src/main/resources/graphql/schema.graphqls`
- Create: `src/main/java/com/wilton/playground/statistic/controller/dto/VolleyballStatisticsGraphQLDto.java`
- Create: `src/main/java/com/wilton/playground/statistic/controller/dto/VolleyballStatisticsFilterInputGraphQLDto.java`
- Create: `src/main/java/com/wilton/playground/statistic/controller/dto/VolleyballStatisticsSortInputGraphQLDto.java`
- Create: `src/main/java/com/wilton/playground/statistic/controller/dto/VolleyballStatisticsSortFieldInputGraphQLDto.java`
- Create: `src/main/java/com/wilton/playground/statistic/controller/converter/SaveVolleyballStatisticsInputGraphQLDtoToVolleyballStatisticsSaveRequest.java`
- Create: `src/main/java/com/wilton/playground/statistic/controller/converter/SaveVolleyballStatisticsDataGraphQLDtoToVolleyballStatisticsSaveRequest.java`
- Create: `src/main/java/com/wilton/playground/statistic/controller/converter/VolleyballStatisticsToVolleyballStatisticsGraphQLDto.java`
- Create: `src/main/java/com/wilton/playground/statistic/controller/VolleyballStatisticsController.java`
- Modify: `src/main/java/com/wilton/playground/configuration/WebConfiguration.java`

- [ ] **Step 1: Add volleyball statistics to statistics.graphqls**

Add the full volleyball statistics block from the spec: FilterInput, type, Edge, Connection, SortField enum, SortInput, SaveInput, SaveData, SaveBulkInput, SaveResponse, SaveBulkResponse, Result unions.

- [ ] **Step 2: Add query and mutations to schema.graphqls**

Add `volleyballStatistics(...)` query and `saveVolleyballStatistics(...)` + `saveVolleyballStatisticsBulk(...)` mutations.

- [ ] **Step 3: Create statistics DTOs**

Follow tennis statistics DTOs:
- `VolleyballStatisticsGraphQLDto` -- record with all stat fields + id/player/game
- `VolleyballStatisticsFilterInputGraphQLDto` -- record(Set<Long> gameIds, Set<Long> playerIds)
- `VolleyballStatisticsSortFieldInputGraphQLDto` -- enum matching `VolleyballStatisticsSortField`
- `VolleyballStatisticsSortInputGraphQLDto` -- record(field, direction)

- [ ] **Step 4: Create statistics converters**

Follow tennis pattern:
- `SaveVolleyballStatisticsInputGraphQLDtoToVolleyballStatisticsSaveRequest` -- maps singular input (has playerId + gameId)
- `SaveVolleyballStatisticsDataGraphQLDtoToVolleyballStatisticsSaveRequest` -- maps bulk data (no gameId, set separately)
- `VolleyballStatisticsToVolleyballStatisticsGraphQLDto` -- entity to output DTO

- [ ] **Step 5: Register statistics converters in WebConfiguration**

Add 3 statistics converters in alphabetical position:
```java
registry.addConverter(new SaveVolleyballStatisticsDataGraphQLDtoToVolleyballStatisticsSaveRequest());
registry.addConverter(new SaveVolleyballStatisticsInputGraphQLDtoToVolleyballStatisticsSaveRequest());
registry.addConverter(new VolleyballStatisticsToVolleyballStatisticsGraphQLDto());
```

- [ ] **Step 6: Create VolleyballStatisticsController**

Follow `TennisStatisticsController.java`. Extends `AbstractStatisticController`:
- `@QueryMapping volleyballStatistics(...)` -- delegates to service
- `@MutationMapping saveVolleyballStatistics(...)` -- convert input, call service, wrap response
- `@MutationMapping saveVolleyballStatisticsBulk(...)` -- convert bulk input, call service, wrap response
- `@BatchMapping(typeName = "VolleyballStatistics", field = "player")` and `@BatchMapping(typeName = "VolleyballStatistics", field = "game")` for batch-loading related entities (NOT @SchemaMapping -- avoids N+1 queries)

- [ ] **Step 7: Verify compilation**

Run: `./gradlew spotlessApply && ./gradlew classes`
Expected: BUILD SUCCESSFUL

- [ ] **Step 8: Commit**

```bash
git add src/main/resources/graphql/statistics.graphqls \
       src/main/resources/graphql/schema.graphqls \
       src/main/java/com/wilton/playground/statistic/controller/ \
       src/main/java/com/wilton/playground/configuration/WebConfiguration.java
git commit -m "feat(volleyball): add statistics GraphQL schema, DTOs, converters, and controller"
```

---

## Task 14: Cerbos Policy

**Files:**
- Create: `cerbos/policies/volleyball_statistics.yaml`

- [ ] **Step 1: Create Cerbos policy**

Copy `cerbos/policies/tennis_statistics.yaml` and change `resource: "volleyball-statistics"`. Keep all rules identical.

- [ ] **Step 2: Commit**

```bash
git add cerbos/policies/volleyball_statistics.yaml
git commit -m "feat(volleyball): add Cerbos authorization policy"
```

---

## Task 15: Tests -- Converter Unit Tests

**Files:**
- Modify: `src/test/java/com/wilton/playground/core/controller/converter/CreateGameInputGraphQLDtoToCreateGameRequestTest.java`
- Modify: `src/test/java/com/wilton/playground/core/controller/converter/UpdateGameInputGraphQLDtoToUpdateGameRequestTest.java`

- [ ] **Step 1: Add volleyball test to CreateGameInputGraphQLDtoToCreateGameRequestTest**

Add a test method that creates a `CreateGameInputGraphQLDto` with the volleyball field populated (indoor format, bestOf=5, etc.), converts it, and asserts:
- sportType is VOLLEYBALL
- metadata is `VolleyballGameMetadataRequest` with correct field values
- startDate, description, location mapped correctly

- [ ] **Step 2: Add volleyball test to UpdateGameInputGraphQLDtoToUpdateGameRequestTest**

Add a test for the volleyball metadata update path.

- [ ] **Step 3: Run tests**

Run: `./gradlew test --tests "*CreateGameInputGraphQLDtoToCreateGameRequestTest*" --tests "*UpdateGameInputGraphQLDtoToUpdateGameRequestTest*"`
Expected: All tests PASS

- [ ] **Step 4: Commit**

```bash
git add src/test/java/com/wilton/playground/core/controller/converter/
git commit -m "test(volleyball): add converter unit tests for create/update game"
```

---

## Task 16: Tests -- New Converter Unit Tests

**Files:**
- Create: `src/test/java/com/wilton/playground/core/controller/converter/sport/volleyball/VolleyballGameMetadataToVolleyballGameMetadataGraphQLDtoTest.java`
- Create: `src/test/java/com/wilton/playground/core/controller/converter/sport/volleyball/VolleyballTeamMetadataToVolleyballParticipantMetadataGraphQLDtoTest.java`
- Create: `src/test/java/com/wilton/playground/core/controller/converter/sport/volleyball/VolleyballSetScoreToVolleyballSetScoreGraphQLDtoTest.java`
- Create: `src/test/java/com/wilton/playground/statistic/controller/converter/VolleyballStatisticsToVolleyballStatisticsGraphQLDtoTest.java`
- Create: `src/test/java/com/wilton/playground/statistic/controller/converter/SaveVolleyballStatisticsInputGraphQLDtoToVolleyballStatisticsSaveRequestTest.java`
- Create: `src/test/java/com/wilton/playground/statistic/controller/converter/SaveVolleyballStatisticsDataGraphQLDtoToVolleyballStatisticsSaveRequestTest.java`

- [ ] **Step 1: Create core converter unit tests**

For each of the 3 core converters, write a test that:
- Creates a source entity with all fields populated
- Converts it
- Asserts every field maps correctly to the destination DTO

For `VolleyballTeamMetadataToVolleyballParticipantMetadataGraphQLDtoTest`, verify that nested `VolleyballSetScore` entities are correctly mapped to `VolleyballSetScoreGraphQLDto` list items.

- [ ] **Step 2: Create statistics converter unit tests**

For each of the 3 statistics converters, write a test that:
- Creates a source DTO/entity with all fields populated
- Converts it
- Asserts every field maps correctly

For `SaveVolleyballStatisticsInputGraphQLDtoToVolleyballStatisticsSaveRequestTest`, verify that `playerId` and `gameId` are mapped in addition to stat fields.
For `SaveVolleyballStatisticsDataGraphQLDtoToVolleyballStatisticsSaveRequestTest`, verify that `gameId` is NOT in the source (it comes from the parent bulk input).

- [ ] **Step 3: Run tests**

Run: `./gradlew test --tests "*volleyball*" --tests "*Volleyball*"`
Expected: All converter tests PASS

- [ ] **Step 4: Commit**

```bash
git add src/test/java/com/wilton/playground/core/controller/converter/sport/volleyball/ \
       src/test/java/com/wilton/playground/statistic/controller/converter/SaveVolleyballStatistics* \
       src/test/java/com/wilton/playground/statistic/controller/converter/VolleyballStatistics*
git commit -m "test(volleyball): add unit tests for all new converters"
```

---

## Task 17: Tests -- Statistics Service Unit Tests

**Files:**
- Create: `src/test/java/com/wilton/playground/statistic/service/impl/VolleyballStatisticsServiceImplTest.java`

- [ ] **Step 1: Create VolleyballStatisticsServiceImplTest**

Follow `TennisStatisticsServiceImplTest.java` or `BasketballBoxScoreServiceImplTest.java`. Use `MockitoAnnotations.openMocks(this)` + manual constructor injection. Test:
- Save single (new + update existing)
- Save bulk
- Get with filters (by game, by player, by both)
- Delete
- Sport type validation (rejects wrong sport type)
- `calculatePoints()` computes correctly (kills + aces + blocks)
- `calculatePoints()` stays null when all three inputs are null

- [ ] **Step 2: Run tests**

Run: `./gradlew test --tests "*VolleyballStatisticsServiceImplTest*"`
Expected: All tests PASS

- [ ] **Step 3: Commit**

```bash
git add src/test/java/com/wilton/playground/statistic/service/impl/VolleyballStatisticsServiceImplTest.java
git commit -m "test(volleyball): add statistics service unit tests"
```

---

## Task 18: Tests -- Integration Tests

**Files:**
- Create: `src/test/java/com/wilton/playground/integration/VolleyballIntegrationTest.java`

- [ ] **Step 1: Create VolleyballIntegrationTest**

Follow existing integration test patterns (extend `AbstractIntegrationTest`). Tests via GraphQL mutations/queries against real PostGIS + Cerbos containers:

1. **Create volleyball game (indoor)** -- mutation, verify response has correct format and metadata
2. **Create volleyball game (beach)** -- mutation, verify beach format
3. **Add teams and players** -- use addTeamInstance and addPlayerToTeamInstance mutations
4. **Update participant metadata** -- set scores (setsWon + set list), verify persistence
5. **Save volleyball statistics** -- singular save, verify all fields persisted + points computed
6. **Save volleyball statistics bulk** -- bulk save for multiple players
7. **Query volleyball statistics** -- filter by gameId, verify results
8. **Cerbos authorization** -- verify owner can save stats, non-participant cannot (when mode is not OPEN)

- [ ] **Step 2: Run integration tests**

Run: `./gradlew test --tests "*VolleyballIntegrationTest*"`
Expected: All tests PASS

- [ ] **Step 3: Commit**

```bash
git add src/test/java/com/wilton/playground/integration/VolleyballIntegrationTest.java
git commit -m "test(volleyball): add integration tests"
```

---

## Task 19: Final Verification

- [ ] **Step 1: Format all code**

Run: `./gradlew spotlessApply`

- [ ] **Step 2: Full build + all tests**

Run: `./gradlew clean build`
Expected: BUILD SUCCESSFUL, all tests pass

- [ ] **Step 3: Boot the app to verify GraphQL schema loads**

Run: `./gradlew bootRun --args='--spring.profiles.active=local'`
Expected: App starts, navigate to `/graphiql` and verify `VolleyballFormat`, `VolleyballGameMetadata`, `VolleyballStatistics` types are present.

- [ ] **Step 4: Manual checklist verification**

- [ ] GraphQL schema has volleyball in all unions and @oneOf inputs
- [ ] Database tables created with correct FK relationships
- [ ] Cerbos policy exists at `cerbos/policies/volleyball_statistics.yaml`
- [ ] No `IndividualParticipantMetadataEntity` changes (team-only)
- [ ] `GameParticipantController.convertIndividualMetadata` NOT modified
- [ ] All tests pass

- [ ] **Step 5: Final commit if any formatting changes**

```bash
git add -A && git commit -m "chore: format code"
```
