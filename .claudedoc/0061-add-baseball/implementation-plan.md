# Add Baseball Sport Implementation Plan

> **For agentic workers:** REQUIRED: Use superpowers:subagent-driven-development (if subagents available) or superpowers:executing-plans to implement this plan. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Complete baseball sport type by adding participant metadata, batting/pitching/fielding statistics, Cerbos policies, and tests.

**Architecture:** Baseball follows the same sealed-interface + switch-expression pattern as existing sports. No format enum (baseball is always team, uncapped). Three separate statistics tables (batting, pitching, fielding) following football's multi-table split. Innings pitched stored as integer thirds to avoid IEEE 754 precision issues.

**Tech Stack:** Java 25, Spring Boot 4, Spring Data JPA, Spring GraphQL, Cerbos, PostgreSQL, JUnit 5, Mockito, Testcontainers

**Spec:** `.claudedoc/0061-add-baseball/design.md`

**Reference implementations:**
- No-format sport: `BaseballGameMetadata` (already exists)
- Simple participant metadata: `FootballTeamMetadata` / `FootballIndividualMetadata`
- Statistics module: `BasketballBoxScore*` (entity, repo, service, controller, DTOs, converters)
- Multi-table stats: `FootballOffensiveStats` / `FootballDefensiveStats` / `FootballSpecialTeamsStats`

---

## Task 1: Participant Metadata — Domain, Repos, DB

**Files:**
- Create: `src/main/java/com/wilton/playground/core/domain/BaseballTeamMetadata.java`
- Create: `src/main/java/com/wilton/playground/core/domain/BaseballIndividualMetadata.java`
- Modify: `src/main/java/com/wilton/playground/core/domain/TeamParticipantMetadataEntity.java`
- Modify: `src/main/java/com/wilton/playground/core/domain/IndividualParticipantMetadataEntity.java`
- Create: `src/main/java/com/wilton/playground/core/repository/BaseballTeamMetadataRepository.java`
- Create: `src/main/java/com/wilton/playground/core/repository/BaseballIndividualMetadataRepository.java`
- Modify: `src/main/resources/db/migration/V1__initial_schema.sql`

- [ ] **Step 1: Create BaseballTeamMetadata entity**

Follow `FootballTeamMetadata` exactly. File: `src/main/java/com/wilton/playground/core/domain/BaseballTeamMetadata.java`

```java
package com.wilton.playground.core.domain;

import com.wilton.playground.common.domain.AbstractAuditingEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapsId;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

@Entity
@Table(name = "baseball_team_metadata")
public final class BaseballTeamMetadata extends AbstractAuditingEntity<Long> implements TeamParticipantMetadataEntity {

    @Id
    private Long id;

    @OneToOne(fetch = FetchType.LAZY)
    @MapsId
    @JoinColumn(name = "team_instance_id")
    @OnDelete(action = OnDeleteAction.CASCADE)
    private TeamInstance teamInstance;

    @Column(name = "score", nullable = false)
    private int score = 0;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public TeamInstance getTeamInstance() {
        return teamInstance;
    }

    public void setTeamInstance(TeamInstance teamInstance) {
        this.teamInstance = teamInstance;
    }

    public int getScore() {
        return score;
    }

    public void setScore(int score) {
        this.score = score;
    }
}
```

- [ ] **Step 2: Create BaseballIndividualMetadata entity**

Follow `FootballIndividualMetadata` exactly. File: `src/main/java/com/wilton/playground/core/domain/BaseballIndividualMetadata.java`

```java
package com.wilton.playground.core.domain;

import com.wilton.playground.common.domain.AbstractAuditingEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapsId;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

@Entity
@Table(name = "baseball_individual_metadata")
public final class BaseballIndividualMetadata extends AbstractAuditingEntity<Long>
        implements IndividualParticipantMetadataEntity {

    @Id
    private Long id;

    @OneToOne(fetch = FetchType.LAZY)
    @MapsId
    @JoinColumn(name = "individual_participant_id")
    @OnDelete(action = OnDeleteAction.CASCADE)
    private IndividualParticipant individualParticipant;

    @Column(name = "score", nullable = false)
    private int score = 0;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public IndividualParticipant getIndividualParticipant() {
        return individualParticipant;
    }

    public void setIndividualParticipant(IndividualParticipant individualParticipant) {
        this.individualParticipant = individualParticipant;
    }

    public int getScore() {
        return score;
    }

    public void setScore(int score) {
        this.score = score;
    }
}
```

- [ ] **Step 3: Update sealed interface permits**

In `TeamParticipantMetadataEntity.java`, add `BaseballTeamMetadata` to the permits clause:
```java
permits BasketballTeamMetadata, TennisTeamMetadata, FootballTeamMetadata, PickleballTeamMetadata, BaseballTeamMetadata
```

In `IndividualParticipantMetadataEntity.java`, add `BaseballIndividualMetadata` to the permits clause:
```java
permits BasketballIndividualMetadata, TennisIndividualMetadata, FootballIndividualMetadata, PickleballIndividualMetadata, BaseballIndividualMetadata
```

- [ ] **Step 4: Create repositories**

`src/main/java/com/wilton/playground/core/repository/BaseballTeamMetadataRepository.java`:
```java
package com.wilton.playground.core.repository;

import com.wilton.playground.core.domain.BaseballTeamMetadata;
import java.util.Collection;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BaseballTeamMetadataRepository extends JpaRepository<BaseballTeamMetadata, Long> {
    Optional<BaseballTeamMetadata> findByTeamInstanceId(Long teamInstanceId);

    Window<BaseballTeamMetadata> findByIdIn(Collection<Long> ids, ScrollPosition position, Limit limit, Sort sort);
}
```

`src/main/java/com/wilton/playground/core/repository/BaseballIndividualMetadataRepository.java`:
```java
package com.wilton.playground.core.repository;

import com.wilton.playground.core.domain.BaseballIndividualMetadata;
import java.util.Collection;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BaseballIndividualMetadataRepository extends JpaRepository<BaseballIndividualMetadata, Long> {
    Optional<BaseballIndividualMetadata> findByIndividualParticipantId(Long individualParticipantId);

    Window<BaseballIndividualMetadata> findByIdIn(
            Collection<Long> ids, ScrollPosition position, Limit limit, Sort sort);
}
```

- [ ] **Step 5: Add database tables to V1__initial_schema.sql**

Add after the existing `baseball_game_metadata` table. Follow the `football_team_metadata` / `football_individual_metadata` pattern:

```sql
CREATE TABLE baseball_team_metadata
(
    team_instance_id   BIGINT PRIMARY KEY,
    score              INTEGER NOT NULL,
    created_by         TEXT,
    last_modified_by   TEXT,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,
    CONSTRAINT fk_baseball_team_metadata_team FOREIGN KEY (team_instance_id) REFERENCES team_instance (id) ON DELETE CASCADE
);

CREATE TABLE baseball_individual_metadata
(
    individual_participant_id BIGINT PRIMARY KEY,
    score                    INTEGER NOT NULL,
    created_by               TEXT,
    last_modified_by         TEXT,
    created_date             TIMESTAMPTZ,
    last_modified_date       TIMESTAMPTZ,
    CONSTRAINT fk_baseball_individual_metadata_participant FOREIGN KEY (individual_participant_id) REFERENCES individual_participant (id) ON DELETE CASCADE
);
```

- [ ] **Step 6: Verify compilation**

Run: `./gradlew classes`

This will fail with non-exhaustive switch errors in `GameParticipantController` (`convertTeamMetadata` and `convertIndividualMetadata` use exhaustive pattern matching). `ParticipantMetadataServiceImpl` has default branches so it won't fail. Both are fixed in Task 2.

---

## Task 2: Participant Metadata — GraphQL, DTOs, Converters, Service, Controller

**Files:**
- Modify: `src/main/resources/graphql/game.graphqls`
- Create: `src/main/java/com/wilton/playground/core/controller/dto/sport/BaseballParticipantMetadataGraphQLDto.java`
- Create: `src/main/java/com/wilton/playground/core/controller/dto/sport/BaseballParticipantMetadataInputGraphQLDto.java`
- Modify: `src/main/java/com/wilton/playground/core/controller/dto/sport/ParticipantMetadataInputGraphQLDto.java`
- Create: `src/main/java/com/wilton/playground/core/controller/converter/BaseballTeamMetadataToBaseballParticipantMetadataGraphQLDto.java`
- Create: `src/main/java/com/wilton/playground/core/controller/converter/BaseballIndividualMetadataToBaseballParticipantMetadataGraphQLDto.java`
- Modify: `src/main/java/com/wilton/playground/configuration/WebConfiguration.java`
- Modify: `src/main/java/com/wilton/playground/core/service/impl/ParticipantMetadataServiceImpl.java`
- Modify: `src/main/java/com/wilton/playground/core/controller/GameParticipantController.java`

- [ ] **Step 1: Update game.graphqls — participant metadata types**

Add `BaseballParticipantMetadata` to the `ParticipantMetadata` union:
```graphql
union ParticipantMetadata = BasketballParticipantMetadata | TennisParticipantMetadata | FootballParticipantMetadata | PickleballParticipantMetadata | BaseballParticipantMetadata
```

Add the output type and input type. Add `baseball` field to `ParticipantMetadataInput @oneOf`. See design doc for exact schema.

- [ ] **Step 2: Create GraphQL DTOs**

`BaseballParticipantMetadataGraphQLDto.java`:
```java
package com.wilton.playground.core.controller.dto.sport;

public record BaseballParticipantMetadataGraphQLDto(int score) {}
```

`BaseballParticipantMetadataInputGraphQLDto.java`:
```java
package com.wilton.playground.core.controller.dto.sport;

import jakarta.validation.constraints.NotNull;

public record BaseballParticipantMetadataInputGraphQLDto(@NotNull Integer score) {}
```

- [ ] **Step 3: Update ParticipantMetadataInputGraphQLDto @oneOf record**

Add `BaseballParticipantMetadataInputGraphQLDto baseball` parameter.

- [ ] **Step 4: Create converters**

`BaseballTeamMetadataToBaseballParticipantMetadataGraphQLDto.java`:
```java
package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.sport.BaseballParticipantMetadataGraphQLDto;
import com.wilton.playground.core.domain.BaseballTeamMetadata;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class BaseballTeamMetadataToBaseballParticipantMetadataGraphQLDto
        implements Converter<BaseballTeamMetadata, BaseballParticipantMetadataGraphQLDto> {
    @Override
    public @Nullable BaseballParticipantMetadataGraphQLDto convert(BaseballTeamMetadata source) {
        return new BaseballParticipantMetadataGraphQLDto(source.getScore());
    }
}
```

`BaseballIndividualMetadataToBaseballParticipantMetadataGraphQLDto.java` — same pattern with `BaseballIndividualMetadata` source.

- [ ] **Step 5: Register converters in WebConfiguration.java**

Add in alphabetical order:
```java
registry.addConverter(new BaseballIndividualMetadataToBaseballParticipantMetadataGraphQLDto());
registry.addConverter(new BaseballTeamMetadataToBaseballParticipantMetadataGraphQLDto());
```

Statistics converters (9 more) registered in Tasks 3-5.

- [ ] **Step 6: Add BASEBALL cases to ParticipantMetadataServiceImpl**

Add `BaseballTeamMetadataRepository` and `BaseballIndividualMetadataRepository` as constructor parameters.

Add `case BASEBALL ->` to all 8 switch statements following the FOOTBALL pattern:

- `createTeamMetadata` — new `BaseballTeamMetadata`, set teamInstance, save
- `createIndividualMetadata` — new `BaseballIndividualMetadata`, set participant, save
- `getTeamMetadata(single)` — `findByTeamInstanceId`
- `getIndividualMetadata(single)` — `findByIndividualParticipantId`
- `getTeamMetadata(batch)` — `findByIdIn` with scrollable
- `getIndividualMetadata(batch)` — `findByIdIn` with scrollable
- `updateTeamMetadata` — validate `metadataInput.baseball()` not null, find existing, set score, save
- `updateIndividualMetadata` — same pattern

- [ ] **Step 7: Add baseball cases to GameParticipantController**

In `convertTeamMetadata()`:
```java
case BaseballTeamMetadata m -> conversionService.convert(m, BaseballParticipantMetadataGraphQLDto.class);
```

In `convertIndividualMetadata()`:
```java
case BaseballIndividualMetadata m -> conversionService.convert(m, BaseballParticipantMetadataGraphQLDto.class);
```

- [ ] **Step 8: Format and verify**

Run: `./gradlew spotlessApply && ./gradlew classes`
Expected: BUILD SUCCESSFUL

- [ ] **Step 9: Commit**

```bash
git add -A && git commit -m "feat: add baseball participant metadata (team + individual)"
```

---

## Task 3: Batting Statistics

Follow the `BasketballBoxScore` pattern throughout. This is the most detailed task — Tasks 4 and 5 (pitching, fielding) follow the same structure with different fields.

**Files:**
- Create: `src/main/java/com/wilton/playground/statistic/domain/baseball/BaseballBattingStats.java`
- Create: `src/main/java/com/wilton/playground/statistic/repository/BaseballBattingStatsRepository.java`
- Create: `src/main/java/com/wilton/playground/statistic/service/BaseballBattingStatsService.java`
- Create: `src/main/java/com/wilton/playground/statistic/service/impl/BaseballBattingStatsServiceImpl.java`
- Create: `src/main/java/com/wilton/playground/statistic/service/dto/BaseballBattingStatsSaveRequest.java`
- Create: `src/main/java/com/wilton/playground/statistic/controller/BaseballBattingStatsController.java`
- Create: `src/main/java/com/wilton/playground/statistic/controller/dto/BaseballBattingStatsGraphQLDto.java`
- Create: `src/main/java/com/wilton/playground/statistic/controller/dto/BaseballBattingStatsFilterInputGraphQLDto.java`
- Create: `src/main/java/com/wilton/playground/statistic/controller/dto/BaseballBattingStatsSortInputGraphQLDto.java`
- Create: `src/main/java/com/wilton/playground/statistic/controller/dto/BaseballBattingStatsSortFieldInputGraphQLDto.java`
- Create: `src/main/java/com/wilton/playground/statistic/controller/dto/SaveBaseballBattingStatsInputGraphQLDto.java`
- Create: `src/main/java/com/wilton/playground/statistic/controller/dto/SaveBaseballBattingStatsDataGraphQLDto.java`
- Create: `src/main/java/com/wilton/playground/statistic/controller/dto/SaveBaseballBattingStatsBulkInputGraphQLDto.java`
- Create: `src/main/java/com/wilton/playground/statistic/controller/dto/SaveBaseballBattingStatsResponseGraphQLDto.java`
- Create: `src/main/java/com/wilton/playground/statistic/controller/dto/SaveBaseballBattingStatsBulkResponseGraphQLDto.java`
- Create: `src/main/java/com/wilton/playground/statistic/controller/converter/BaseballBattingStatsToBaseballBattingStatsGraphQLDto.java`
- Create: `src/main/java/com/wilton/playground/statistic/controller/converter/SaveBaseballBattingStatsInputGraphQLDtoToBaseballBattingStatsSaveRequest.java`
- Create: `src/main/java/com/wilton/playground/statistic/controller/converter/SaveBaseballBattingStatsDataGraphQLDtoToBaseballBattingStatsSaveRequest.java`
- Modify: `src/main/resources/graphql/statistics.graphqls`
- Modify: `src/main/resources/graphql/schema.graphqls`
- Modify: `src/main/resources/db/migration/V1__initial_schema.sql`
- Modify: `src/main/java/com/wilton/playground/configuration/WebConfiguration.java`

- [ ] **Step 1: Add batting stats database table to V1__initial_schema.sql**

```sql
CREATE SEQUENCE baseball_batting_stats_seq START WITH 1 INCREMENT BY 50 CACHE 50;

CREATE TABLE baseball_batting_stats
(
    id                 BIGINT PRIMARY KEY DEFAULT nextval('baseball_batting_stats_seq'),
    game_id            BIGINT  NOT NULL,
    player_id          BIGINT  NOT NULL,
    at_bats            INTEGER,
    runs               INTEGER,
    hits               INTEGER,
    doubles            INTEGER,
    triples            INTEGER,
    home_runs          INTEGER,
    rbi                INTEGER,
    walks              INTEGER,
    strikeouts         INTEGER,
    stolen_bases       INTEGER,
    caught_stealing    INTEGER,
    hit_by_pitch       INTEGER,
    sacrifices         INTEGER,
    batting_average    REAL,
    created_by         TEXT,
    last_modified_by   TEXT,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,
    CONSTRAINT baseball_batting_stats_player_game_uq UNIQUE (player_id, game_id),
    CONSTRAINT fk_baseball_batting_stats_game FOREIGN KEY (game_id) REFERENCES game (id) ON DELETE CASCADE,
    CONSTRAINT fk_baseball_batting_stats_player FOREIGN KEY (player_id) REFERENCES player (id) ON DELETE CASCADE
);

CREATE INDEX baseball_batting_stats_game_id_idx ON baseball_batting_stats (game_id);
CREATE INDEX baseball_batting_stats_player_id_idx ON baseball_batting_stats (player_id);
```

- [ ] **Step 2: Create BaseballBattingStats entity**

File: `src/main/java/com/wilton/playground/statistic/domain/baseball/BaseballBattingStats.java`

Extends `AbstractStatistic`. 13 Integer fields + 1 calculated Float (`battingAverage`). Key method:
```java
public void calculateBattingAverage() {
    if (atBats != null && atBats > 0 && hits != null) {
        this.battingAverage = (float) hits / atBats;
    }
}
```

Use `@SequenceGenerator(name = "statistic_seq_gen", sequenceName = "baseball_batting_stats_seq", allocationSize = 50)`.

- [ ] **Step 3: Create BaseballBattingStatsRepository**

Extends `JpaRepository<BaseballBattingStats, Long>` and `JpaSpecificationExecutor<BaseballBattingStats>`. Methods: `findByGameIdAndPlayerId`, three `findAllBy*` window queries (byPlayer_IdIn, byGame_IdIn, byGame_IdInAndPlayer_IdIn).

No `findAllGameScores` aggregate query needed — baseball team scores come from participant metadata.

- [ ] **Step 4: Create BaseballBattingStatsSaveRequest**

Extends `AbstractStatisticSaveRequest`. Builder pattern with `ArgumentValue<Integer>` for all 13 stat fields (excluding calculated `battingAverage`).

- [ ] **Step 5: Create BaseballBattingStatsService interface**

Methods: `getBattingStats(...)`, `saveBattingStats(...)`, `saveBattingStatsBulk(...)`, `deleteBattingStats(...)`. Follow `BasketballBoxScoreService`.

- [ ] **Step 6: Create BaseballBattingStatsServiceImpl**

Extends `AbstractStatisticService<BaseballBattingStats, BaseballBattingStatsSaveRequest>`. Resource name: `"baseball-batting-stats"`, sport: `SportType.BASEBALL`.

Implement 5 abstract methods:
- `createNewStatisticEntity` — set all fields from `req.getField().value()`, call `calculateBattingAverage()`
- `updateStatisticEntity` — use `callIfNotOmitted()` for each field, call `calculateBattingAverage()`
- `findAllByGameAndPlayerIdPairs` — query by game+player pairs
- `deleteEntities` — `repository.deleteAllByIdInBatch(ids)`
- `fetchFromDb` — delegate to repository window queries based on which IDs are present

- [ ] **Step 7: Create 9 GraphQL DTO files**

All in `src/main/java/com/wilton/playground/statistic/controller/dto/`:

1. `BaseballBattingStatsGraphQLDto` — extends `AbstractStatisticGraphQLDto`, 14 fields with getters/setters
2. `BaseballBattingStatsFilterInputGraphQLDto` — `record(Set<Long> gameIds, Set<Long> playerIds)`
3. `BaseballBattingStatsSortFieldInputGraphQLDto` — enum with HITS, HOME_RUNS, RBI, BATTING_AVERAGE, RUNS
4. `BaseballBattingStatsSortInputGraphQLDto` — `record(field, direction) implements SortInputGraphQLDto`
5. `SaveBaseballBattingStatsInputGraphQLDto` — `record(@NotNull Long playerId, @NotNull Long gameId, ArgumentValue<Integer>...)`
6. `SaveBaseballBattingStatsDataGraphQLDto` — same but no `gameId`
7. `SaveBaseballBattingStatsBulkInputGraphQLDto` — `record(@NotNull Long gameId, @Size(min=1,max=50) List<SaveBaseballBattingStatsDataGraphQLDto> battingStats)`
8. `SaveBaseballBattingStatsResponseGraphQLDto` — single save response (wraps `BaseballBattingStatsGraphQLDto`)
9. `SaveBaseballBattingStatsBulkResponseGraphQLDto` — bulk save response (wraps list)

- [ ] **Step 8: Create 3 converters**

1. `BaseballBattingStatsToBaseballBattingStatsGraphQLDto` — entity fields to DTO (simple field-by-field)
2. `SaveBaseballBattingStatsInputGraphQLDtoToBaseballBattingStatsSaveRequest` — pass through `ArgumentValue` fields to builder
3. `SaveBaseballBattingStatsDataGraphQLDtoToBaseballBattingStatsSaveRequest` — same but no `gameId`

- [ ] **Step 9: Register 3 batting converters in WebConfiguration.java**

```java
registry.addConverter(new BaseballBattingStatsToBaseballBattingStatsGraphQLDto());
registry.addConverter(new SaveBaseballBattingStatsDataGraphQLDtoToBaseballBattingStatsSaveRequest());
registry.addConverter(new SaveBaseballBattingStatsInputGraphQLDtoToBaseballBattingStatsSaveRequest());
```

- [ ] **Step 10: Create BaseballBattingStatsController**

Extends `AbstractStatisticController`. Methods:
- `@QueryMapping baseballBattingStats(...)` — query with filter, sort, pagination
- `@MutationMapping saveBaseballBattingStats(...)` — single save, returns union result
- `@MutationMapping saveBaseballBattingStatsBulk(...)` — bulk save
- `@BatchMapping player(...)` and `@BatchMapping game(...)` — batch resolvers

- [ ] **Step 11: Add batting stats to statistics.graphqls**

Full batting statistics section: type, connection, edge, sort enum, filter input, sort input, save inputs, response types, result unions. See design doc Step 4.

- [ ] **Step 12: Add batting queries and mutations to schema.graphqls**

Query: `baseballBattingStats(input: BaseballBattingStatsFilterInput!, sort: [BaseballBattingStatsSortInput!], first: Int, after: String, last: Int, before: String): BaseballBattingStatsConnection!`

Note: Uses `input:` not `filter:` to match existing convention (`basketballBoxScores(input: ...)`, `footballOffensiveStats(input: ...)`).

Mutations: `saveBaseballBattingStats`, `saveBaseballBattingStatsBulk`

- [ ] **Step 13: Format and verify**

Run: `./gradlew spotlessApply && ./gradlew classes`

- [ ] **Step 14: Commit**

```bash
git add -A && git commit -m "feat: add baseball batting statistics module"
```

---

## Task 4: Pitching Statistics

**Identical structure to Task 3 with these key differences:**

- Resource name: `"baseball-pitching-stats"`
- Entity fields: `inningsPitchedThirds` (Integer, column `innings_pitched_thirds`), `hitsAllowed`, `runsAllowed`, `earnedRuns`, `walks`, `strikeouts`, `homeRunsAllowed`, `hitBatsmen`, `wildPitches`, `pitchCount` (Integer), `win`, `loss`, `creditedSave` (Boolean, column `credited_save`), `era` (Float, calculated)
- Calculated method: `calculateEra()` — `(float)(earnedRuns * 27.0 / inningsPitchedThirds)` when both non-null and thirds > 0
- **Innings pitched conversion happens in the converter layer** (not the service layer), keeping the service consistent with other sports:
  - `SaveRequest` carries `ArgumentValue<Integer> inningsPitchedThirds` (already converted)
  - Input-to-SaveRequest converter: converts GraphQL float to thirds: `float ip = source.value(); int thirds = (int)(ip) * 3 + Math.round((ip % 1) * 10);`
  - Entity-to-DTO converter: converts thirds back to GraphQL float: `int thirds = source.getInningsPitchedThirds(); float ip = (thirds / 3) + (thirds % 3) * 0.1f;`
- SaveRequest uses `ArgumentValue<Integer>` for inningsPitchedThirds (already converted), `ArgumentValue<Boolean>` for win/loss/creditedSave
- Sort fields: `INNINGS_PITCHED`, `STRIKEOUTS`, `ERA`, `WALKS` (removed `WINS` — sorting by Boolean `win` is not meaningful)

**Steps:**
- [ ] **Step 1:** Add pitching stats database table + sequence + indexes to V1
- [ ] **Step 2:** Create `BaseballPitchingStats` entity with `calculateEra()`
- [ ] **Step 3:** Create `BaseballPitchingStatsRepository`
- [ ] **Step 4:** Create `BaseballPitchingStatsSaveRequest` with builder. Uses `ArgumentValue<Integer>` for most fields including `inningsPitchedThirds` (already converted by converter), `ArgumentValue<Boolean>` for win/loss/creditedSave. Annotate `creditedSave` with `@Column(name = "credited_save")`.
- [ ] **Step 5:** Create `BaseballPitchingStatsService` interface
- [ ] **Step 6:** Create `BaseballPitchingStatsServiceImpl` — IP conversion already handled by converter, service just stores `inningsPitchedThirds` directly like any other Integer field
- [ ] **Step 7:** Create 9 GraphQL DTO files (7 inputs/filters + 2 response DTOs: `SaveBaseballPitchingStatsResponseGraphQLDto`, `SaveBaseballPitchingStatsBulkResponseGraphQLDto`)
- [ ] **Step 8:** Create 3 converters — Input/Data converters convert `inningsPitched` float to thirds; entity-to-DTO converter converts thirds back to standard notation
- [ ] **Step 9:** Register 3 pitching converters in WebConfiguration.java
- [ ] **Step 10:** Create `BaseballPitchingStatsController`
- [ ] **Step 11:** Add pitching stats to `statistics.graphqls`
- [ ] **Step 12:** Add pitching queries/mutations to `schema.graphqls`
- [ ] **Step 13:** Format and verify: `./gradlew spotlessApply && ./gradlew classes`
- [ ] **Step 14:** Commit: `git commit -m "feat: add baseball pitching statistics module"`

---

## Task 5: Fielding Statistics

**Identical structure to Task 3 with these key differences:**

- Resource name: `"baseball-fielding-stats"`
- Entity fields: `putouts`, `assists`, `errors` (Integer), `fieldingPercentage` (Float, calculated)
- Calculated: `calculateFieldingPercentage()` — `(float)(putouts + assists) / (putouts + assists + errors)` when all non-null and total > 0 (explicit float cast for floating-point division)
- Sort fields: `PUTOUTS`, `ASSISTS`, `ERRORS`, `FIELDING_PERCENTAGE`
- Smallest of the three — only 3 input stat fields

**Steps:**
- [ ] **Step 1:** Add fielding stats database table + sequence + indexes to V1
- [ ] **Step 2:** Create `BaseballFieldingStats` entity with `calculateFieldingPercentage()`
- [ ] **Step 3:** Create `BaseballFieldingStatsRepository`
- [ ] **Step 4:** Create `BaseballFieldingStatsSaveRequest` with builder
- [ ] **Step 5:** Create `BaseballFieldingStatsService` interface
- [ ] **Step 6:** Create `BaseballFieldingStatsServiceImpl`
- [ ] **Step 7:** Create 9 GraphQL DTO files (7 inputs/filters + 2 response DTOs: `SaveBaseballFieldingStatsResponseGraphQLDto`, `SaveBaseballFieldingStatsBulkResponseGraphQLDto`)
- [ ] **Step 8:** Create 3 converters
- [ ] **Step 9:** Register 3 fielding converters in WebConfiguration.java
- [ ] **Step 10:** Create `BaseballFieldingStatsController`
- [ ] **Step 11:** Add fielding stats to `statistics.graphqls`
- [ ] **Step 12:** Add fielding queries/mutations to `schema.graphqls` (use `input:` argument name, not `filter:`)
- [ ] **Step 13:** Format and verify: `./gradlew spotlessApply && ./gradlew classes`
- [ ] **Step 14:** Commit: `git commit -m "feat: add baseball fielding statistics module"`

---

## Task 6: Cerbos Policies

**Files:**
- Create: `cerbos/policies/baseball_batting_stats.yaml`
- Create: `cerbos/policies/baseball_pitching_stats.yaml`
- Create: `cerbos/policies/baseball_fielding_stats.yaml`

- [ ] **Step 1: Create all 3 Cerbos policies**

Copy `cerbos/policies/basketball_box_score.yaml` three times. Change only the `resource:` field:

- `baseball_batting_stats.yaml` -> `resource: "baseball-batting-stats"`
- `baseball_pitching_stats.yaml` -> `resource: "baseball-pitching-stats"`
- `baseball_fielding_stats.yaml` -> `resource: "baseball-fielding-stats"`

All rules remain identical (read for all, create/update for owner/editor/participant with conditions, delete for owner, system wildcard).

- [ ] **Step 2: Commit**

```bash
git add cerbos/policies/baseball_*.yaml && git commit -m "feat: add Cerbos policies for baseball statistics"
```

---

## Task 7: Tests — Converter Unit Tests

**Files:**
- Create: `src/test/java/com/wilton/playground/core/controller/converter/BaseballTeamMetadataToBaseballParticipantMetadataGraphQLDtoTest.java`
- Create: `src/test/java/com/wilton/playground/core/controller/converter/BaseballIndividualMetadataToBaseballParticipantMetadataGraphQLDtoTest.java`
- Modify: `src/test/java/com/wilton/playground/core/controller/converter/CreateGameInputGraphQLDtoToCreateGameRequestTest.java`
- Modify: `src/test/java/com/wilton/playground/core/controller/converter/UpdateGameInputGraphQLDtoToUpdateGameRequestTest.java`
- Create: 3 test files for batting converters (entity-to-DTO, Input-to-SaveRequest, Data-to-SaveRequest)
- Create: 3 test files for pitching converters
- Create: 3 test files for fielding converters

- [ ] **Step 1: Create participant metadata converter tests** — verify `score` maps correctly
- [ ] **Step 2: Update CreateGameInputGraphQLDtoToCreateGameRequestTest** — baseball input, verify SportType + innings
- [ ] **Step 3: Update UpdateGameInputGraphQLDtoToUpdateGameRequestTest** — baseball metadata update
- [ ] **Step 4: Create 3 batting converter tests** — all 14 fields map correctly, `ArgumentValue` pass-through
- [ ] **Step 5: Create 3 pitching converter tests** — extra: `inningsPitched` 6.1 -> 19 and 19 -> 6.1 round-trip
- [ ] **Step 6: Create 3 fielding converter tests** — 4 fields
- [ ] **Step 7: Run converter tests**

Run: `./gradlew test --tests "com.wilton.playground.*.converter.*Baseball*"`

- [ ] **Step 8: Commit**

```bash
git add -A && git commit -m "test: add baseball converter unit tests"
```

---

## Task 8: Tests — Service Unit Tests

**Files:**
- Create: `src/test/java/com/wilton/playground/statistic/service/impl/BaseballBattingStatsServiceImplTest.java`
- Create: `src/test/java/com/wilton/playground/statistic/service/impl/BaseballPitchingStatsServiceImplTest.java`
- Create: `src/test/java/com/wilton/playground/statistic/service/impl/BaseballFieldingStatsServiceImplTest.java`

- [ ] **Step 1: Create BaseballBattingStatsServiceImplTest** — save new, save existing (update), get by game, get by player, get by both, delete, wrong sport type rejection
- [ ] **Step 2: Create BaseballPitchingStatsServiceImplTest** — same + verify IP float-to-thirds conversion
- [ ] **Step 3: Create BaseballFieldingStatsServiceImplTest** — same with 4 fields
- [ ] **Step 4: Run service tests**

Run: `./gradlew test --tests "com.wilton.playground.statistic.service.impl.Baseball*"`

- [ ] **Step 5: Commit**

```bash
git add -A && git commit -m "test: add baseball statistics service unit tests"
```

---

## Task 9: Tests — Integration Tests

**Files:**
- Create: `src/test/java/com/wilton/playground/integration/BaseballBattingStatsIntegrationTest.java`
- Create: `src/test/java/com/wilton/playground/integration/BaseballPitchingStatsIntegrationTest.java`
- Create: `src/test/java/com/wilton/playground/integration/BaseballFieldingStatsIntegrationTest.java`

- [ ] **Step 1: Create BaseballBattingStatsIntegrationTest** — create game with innings, add teams, add players, start game, save stats, query stats, verify `battingAverage` calculated, bulk save, delete
- [ ] **Step 2: Create BaseballPitchingStatsIntegrationTest** — same + verify `inningsPitched` round-trip, `era` calculation
- [ ] **Step 3: Create BaseballFieldingStatsIntegrationTest** — same + verify `fieldingPercentage` calculation
- [ ] **Step 4: Run all integration tests**

Run: `./gradlew test --tests "com.wilton.playground.integration.Baseball*"`

- [ ] **Step 5: Commit**

```bash
git add -A && git commit -m "test: add baseball statistics integration tests"
```

---

## Task 10: Final Verification

- [ ] **Step 1: Run full test suite**

Run: `./gradlew clean build`
Expected: BUILD SUCCESSFUL, all tests pass.

- [ ] **Step 2: Boot the app locally**

Run: `./gradlew bootRun --args='--spring.profiles.active=local'`
Verify: App starts, GraphQL schema loads at `/graphiql`.

- [ ] **Step 3: Final format pass**

Run: `./gradlew spotlessApply`
Verify: No formatting changes (should be clean).
