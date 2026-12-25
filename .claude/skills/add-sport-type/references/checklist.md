# Add Sport Type - Full Checklist

Placeholders: `{Sport}` = PascalCase, `{SPORT}` = UPPER_SNAKE, `{sport}` = lowercase.

Use an existing sport as a reference implementation:
- **With format variants**: Volleyball (team-only) or Tennis (team + individual)
- **Without format variants**: Baseball (no format enum, constant participation type)
- **Statistics module**: Volleyball (one category) or Baseball (several categories)

---

## Step 1: SportType Enum + Format Enum

### 1a. Add to SportType enum

**File:** `src/main/java/com/wilton/playground/common/shared/SportType.java`

`SportType` is a simple enum with no nested types. Just add the value:

```java
{SPORT},
```

### 1b. Create format enum (if sport has format variants)

**Create:** `src/main/java/com/wilton/playground/core/domain/sport/{Sport}Format.java`

Follow the pattern from `VolleyballFormat` or `TennisFormat`. Each format value carries a `ParticipationType` and a nullable `Integer maxTeamSize`:

```java
package com.wilton.playground.core.domain.sport;

import com.wilton.playground.core.domain.ParticipationType;

public enum {Sport}Format {
    SOME_TEAM_FORMAT(ParticipationType.TEAM, null),
    SINGLES(ParticipationType.INDIVIDUAL, null),
    DOUBLES(ParticipationType.TEAM, 2);

    private final ParticipationType participationType;
    private final Integer maxTeamSize;

    {Sport}Format(ParticipationType participationType, Integer maxTeamSize) {
        this.participationType = participationType;
        this.maxTeamSize = maxTeamSize;
    }

    public ParticipationType getParticipationType() {
        return participationType;
    }

    public Integer getMaxTeamSize() {
        return maxTeamSize;
    }
}
```

**Key rules for `maxTeamSize`:**
- `null` for open team sports (basketball 5v5 — casually allows subs/rotation, no format-level cap)
- `null` for individual sports (no teams involved, `ParticipationType.INDIVIDUAL` handles routing)
- A specific number only when it's definitional to the format (doubles = 2 per side, always)
- Future organizational limits (league rosters) would live on `Game` or league entity, not here

**If the sport has NO format variants** (like Baseball), skip this step entirely. The entity and request DTO will return constant values directly.

---

## Step 2: GraphQL Schema - game.graphqls

**File:** `src/main/resources/graphql/game.graphqls` (and `league/game-result.graphqls` in 2g)

### 2a. Add to SportType enum
```graphql
enum SportType {
  BASEBALL
  BASKETBALL
  FOOTBALL
  TENNIS
  PICKLEBALL
  VOLLEYBALL
  {SPORT}
}
```

Every value here must support league and series `gameDefaults` (step 9e); `SchemaConventionsTest` checks it.

### 2b. Create format enum (if sport has format variants)
```graphql
enum {Sport}Format {
  FORMAT_ONE
  FORMAT_TWO
}
```

### 2c. Game metadata output type

Add to the `GameMetadata` union and create the type:

**With format:**
```graphql
union GameMetadata = ... | {Sport}GameMetadata

type {Sport}GameMetadata {
  format: {Sport}Format!
  someField: Int
}
```

**Without format (like Baseball):**
```graphql
union GameMetadata = ... | {Sport}GameMetadata

type {Sport}GameMetadata {
  someField: Int
}
```

### 2d. Participant metadata output type
Add to the `ParticipantMetadata` union and create the type:

```graphql
union ParticipantMetadata = ... | {Sport}ParticipantMetadata

type {Sport}ParticipantMetadata {
  score: Int!
}
```

A sport scored in sets or games has the aggregate plus a list instead, e.g. `setsWon: Int!` and `sets: [VolleyballSetScore!]!`, with a matching `*SetScoreInput` in 2f.

### 2e. Create game metadata inputs (create + update)

**With format:**
```graphql
input Create{Sport}GameMetadataInput {
  format: {Sport}Format!
  someField: Int
}

input {Sport}GameMetadataInput {
  format: {Sport}Format
  someField: Int
}
```

**Without format:**
```graphql
input Create{Sport}GameMetadataInput {
  someField: Int
}

input {Sport}GameMetadataInput {
  someField: Int
}
```

### 2f. Participant metadata input
```graphql
input {Sport}ParticipantMetadataInput {
  score: Int!
}
```

### 2g. Add to @oneOf input unions

Add `{sport}` field to these existing `@oneOf` inputs:

1. **`ParticipantMetadataInput`** - add `{sport}: {Sport}ParticipantMetadataInput`
2. **`CreateGameInput`** - add `{sport}: Create{Sport}GameInput`
3. **`GameMetadataInput`** - add `{sport}: {Sport}GameMetadataInput` (also used by the league and series `gameDefaults`)
4. **`LogGameSportInput`** - add `{sport}: Create{Sport}GameMetadataInput`
5. **`SportScoreInput`** in `src/main/resources/graphql/league/game-result.graphqls` - add `{sport}: TeamScoresInput`, and name the sport's score value in the descriptions of `TeamScoresInput` and `TeamScoreEntryInput.value`

### 2h. Create the CreateGameInput variant
```graphql
input Create{Sport}GameInput {
  """Made by the app when the form opens. Sending it again returns the game that was created the first time."""
  requestId: ID!
  startDate: DateTime!
  description: String
  location: LocationInput
  metadata: Create{Sport}GameMetadataInput!
  """
  Defaults to PUBLIC if not provided.
  """
  visibility: GameVisibility
  """
  Defaults to OPEN if not provided.
  """
  statEntryMode: StatEntryMode
}
```

---

## Step 3: Domain Entities

All entities extend `AbstractAuditingEntity<Long>` and use the `@MapsId` pattern. The metadata entities are `public final class`: a class permitted by a sealed interface must be final, sealed or non-sealed.

### 3a. Game metadata entity

**Create:** `src/main/java/com/wilton/playground/core/domain/sport/{Sport}GameMetadata.java`

**With format** (follow `VolleyballGameMetadata`):
- `@Entity` with `@Table(name = "{sport}_game_metadata")`
- Implements `GameMetadataEntity` sealed interface
- Has `@Id Long id`, `@OneToOne(fetch = LAZY) @MapsId @JoinColumn(name = "game_id") @OnDelete(action = OnDeleteAction.CASCADE) Game game`
- Has `@NotNull @Enumerated(EnumType.STRING) @Column(name = "format", updatable = false) {Sport}Format format`
- Has sport-specific fields
- `getParticipationType()` delegates to `format.getParticipationType()`
- `getMaxTeamSize()` delegates to `format.getMaxTeamSize()`

**Without format** (follow `BaseballGameMetadata`):
- Same JPA structure but NO format field
- `getParticipationType()` returns a constant (e.g., `ParticipationType.TEAM`)
- `getMaxTeamSize()` returns `null`

### 3b. Team participant metadata entity

**Create:** `src/main/java/com/wilton/playground/core/domain/sport/{Sport}TeamMetadata.java`

Follow `BasketballTeamMetadata` or `FootballTeamMetadata`:
- Implements `TeamParticipantMetadataEntity` sealed interface
- Has `@OneToOne(fetch = LAZY) @MapsId @JoinColumn(name = "team_instance_id") @OnDelete(action = OnDeleteAction.CASCADE) TeamInstance teamInstance`
- Has sport-specific score fields, one of which is the aggregate that decides the winner (`score`, `setsWon`, `gamesWon`)
- If the sport records a score per set or per game, follow `VolleyballTeamMetadata` + `VolleyballSetScore`: a separate entity with its own sequence, held in an `@OneToMany(mappedBy = ..., cascade = ALL, orphanRemoval = true) @OrderBy("setNumber ASC")` list

### 3c. Individual participant metadata entity (only if sport has INDIVIDUAL participation)

**Only create this if the sport has at least one format with `ParticipationType.INDIVIDUAL`** (e.g., tennis SINGLES). Team-only sports like baseball and football do NOT need individual metadata -- it would be dead code that never gets instantiated.

**Create:** `src/main/java/com/wilton/playground/core/domain/sport/{Sport}IndividualMetadata.java`

Follow `TennisIndividualMetadata`:
- Implements `IndividualParticipantMetadataEntity` sealed interface
- Has `@OneToOne(fetch = LAZY) @MapsId @JoinColumn(name = "individual_participant_id") @OnDelete(action = OnDeleteAction.CASCADE) IndividualParticipant individualParticipant`
- Has sport-specific score fields; per-set or per-game scores share one entity with the team side (`TennisSetScore`)

### 3d. Update sealed interface permits

**Update these files** to add the new types to `permits`:

1. `src/main/java/com/wilton/playground/core/domain/sport/GameMetadataEntity.java`
   ```java
   permits ..., {Sport}GameMetadata
   ```

2. `src/main/java/com/wilton/playground/core/domain/sport/TeamParticipantMetadataEntity.java`
   ```java
   permits ..., {Sport}TeamMetadata
   ```

3. `src/main/java/com/wilton/playground/core/domain/sport/IndividualParticipantMetadataEntity.java` **(only if step 3c applies)**
   ```java
   permits ..., {Sport}IndividualMetadata
   ```

---

## Step 4: Database Migration

**File:** `src/main/resources/db/migration/V1__initial_schema.sql`

Per CLAUDE.md, changes go into V1 (the schema is pre-production).

**With format:**
```sql
CREATE TABLE {sport}_game_metadata (
    game_id            BIGINT PRIMARY KEY,
    format             TEXT NOT NULL,
    some_field         INTEGER,
    created_by         BIGINT,
    last_modified_by   BIGINT,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,
    CONSTRAINT fk_{sport}_game_metadata_game
        FOREIGN KEY (game_id) REFERENCES game (id) ON DELETE CASCADE
);
```

**Without format:**
```sql
CREATE TABLE {sport}_game_metadata (
    game_id            BIGINT PRIMARY KEY,
    some_field         INTEGER,
    created_by         BIGINT,
    last_modified_by   BIGINT,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,
    CONSTRAINT fk_{sport}_game_metadata_game
        FOREIGN KEY (game_id) REFERENCES game (id) ON DELETE CASCADE
);
```

Also add team metadata table (and individual metadata table only if the sport has INDIVIDUAL participation):
```sql
CREATE TABLE {sport}_team_metadata (
    team_instance_id   BIGINT PRIMARY KEY,
    score              INTEGER NOT NULL DEFAULT 0,
    created_by         BIGINT,
    last_modified_by   BIGINT,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,
    CONSTRAINT fk_{sport}_team_metadata_team
        FOREIGN KEY (team_instance_id) REFERENCES team_instance (id) ON DELETE CASCADE
);

CREATE TABLE {sport}_individual_metadata (
    individual_participant_id BIGINT PRIMARY KEY,
    score                    INTEGER NOT NULL DEFAULT 0,
    created_by               BIGINT,
    last_modified_by         BIGINT,
    created_date             TIMESTAMPTZ,
    last_modified_date       TIMESTAMPTZ,
    CONSTRAINT fk_{sport}_individual_metadata_participant
        FOREIGN KEY (individual_participant_id) REFERENCES individual_participant (id) ON DELETE CASCADE
);
```

A per-set or per-game score needs its own table, sequence and an index on the foreign key: follow `volleyball_set_score`, or `tennis_set_score` when the parent is a team or an individual.

The statistics table is part of step 11.

---

## Step 5: Repositories

**Create repository interfaces** in `src/main/java/com/wilton/playground/core/repository/sport/{sport}/` (2 if team-only, 3 if sport has individual participation):

1. **`{Sport}GameMetadataRepository.java`**
   ```java
   public interface {Sport}GameMetadataRepository extends JpaRepository<{Sport}GameMetadata, Long> {
       Window<{Sport}GameMetadata> findByIdIn(
           Collection<Long> ids, ScrollPosition position, Limit limit, Sort sort);
   }
   ```

2. **`{Sport}TeamMetadataRepository.java`**
   ```java
   public interface {Sport}TeamMetadataRepository extends JpaRepository<{Sport}TeamMetadata, Long> {
       Optional<{Sport}TeamMetadata> findByTeamInstance_Id(Long teamInstanceId);
       Window<{Sport}TeamMetadata> findByIdIn(
           Collection<Long> ids, ScrollPosition position, Limit limit, Sort sort);
   }
   ```

3. **`{Sport}IndividualMetadataRepository.java`** (only if sport has INDIVIDUAL participation)
   ```java
   public interface {Sport}IndividualMetadataRepository extends JpaRepository<{Sport}IndividualMetadata, Long> {
       Optional<{Sport}IndividualMetadata> findByIndividualParticipant_Id(Long individualParticipantId);
       Window<{Sport}IndividualMetadata> findByIdIn(
           Collection<Long> ids, ScrollPosition position, Limit limit, Sort sort);
   }
   ```

If the team or individual metadata has a list of set or game scores, put `@EntityGraph(attributePaths = "sets")` on its `findByIdIn`, as `VolleyballTeamMetadataRepository` does.

In a derived query name, write `_` at every step into a related object (`findByTeamInstance_Id`, `findByGame_IdAndUser_Id`). `RepositoryQueryNamingConventionsTest` fails the build otherwise.

---

## Step 6: Service DTO

### 6a. Create the request record

**Create:** `src/main/java/com/wilton/playground/core/service/dto/sport/{Sport}GameMetadataRequest.java`

**With format:**
```java
public record {Sport}GameMetadataRequest({Sport}Format format, Integer someField)
        implements GameMetadataRequest {
    @Override
    public ParticipationType getParticipationType() {
        return format.getParticipationType();
    }
    @Override
    public Integer getMaxTeamSize() {
        return format.getMaxTeamSize();
    }
}
```

**Without format** (return the participation type that fits the sport):
```java
public record {Sport}GameMetadataRequest(Integer someField)
        implements GameMetadataRequest {
    @Override
    public ParticipationType getParticipationType() {
        return ParticipationType.TEAM;
    }
    @Override
    public Integer getMaxTeamSize() {
        return null;
    }
}
```

### 6b. Update sealed interface permits

**File:** `src/main/java/com/wilton/playground/core/service/dto/sport/GameMetadataRequest.java`

```java
permits ..., {Sport}GameMetadataRequest
```

### 6c. Add the update record

**File:** `src/main/java/com/wilton/playground/core/service/dto/sport/GameMetadataUpdate.java`

Add a nested record with every setting that `updateGame` can change, each as `ArgumentValue<...>`. The format is not one of them:

```java
record {Sport}(ArgumentValue<Integer> someField) implements GameMetadataUpdate {}
```

---

## Step 7: GraphQL DTOs

**Create files** in `src/main/java/com/wilton/playground/core/controller/dto/sport/{sport}/`:

Copy the pattern from an existing sport. These are:

1. **`{Sport}GameMetadataGraphQLDto.java`** - Output DTO for game metadata
   - With format: `record({Sport}Format format, Integer someField)`
   - Without format: `record(Integer someField)`

2. **`Create{Sport}GameMetadataInputGraphQLDto.java`** - Create input for game metadata
   - With format: `@NotNull {Sport}Format format` + sport fields
   - Without format: sport fields only

3. **`{Sport}GameMetadataInputGraphQLDto.java`** - Update input for game metadata: every setting is an `ArgumentValue<...>`, so that null clears it and an omitted one is unchanged. The format, if there is one, stays a plain `{Sport}Format`; an update ignores it

4. **`Create{Sport}GameInputGraphQLDto.java`** - Create game input wrapper (has `@NotNull UUID requestId`, `@NotNull` startDate, description, `@NotNull` metadata, location, visibility, statEntryMode)

5. **`{Sport}ParticipantMetadataGraphQLDto.java`** - Output DTO for participant metadata

6. **`{Sport}ParticipantMetadataInputGraphQLDto.java`** - Input for participant metadata

A sport with per-set or per-game scores adds an output and an input record for them (`VolleyballSetScoreGraphQLDto`, `VolleyballSetScoreInputGraphQLDto`).

Also update these existing `@oneOf` DTO records to add the new sport field:

7. **`core/controller/dto/CreateGameInputGraphQLDto.java`** - add `Create{Sport}GameInputGraphQLDto {sport}`
8. **`core/controller/dto/LogGameSportInputGraphQLDto.java`** - add `@Valid Create{Sport}GameMetadataInputGraphQLDto {sport}`
9. **`core/controller/dto/sport/GameMetadataInputGraphQLDto.java`** - add `{Sport}GameMetadataInputGraphQLDto {sport}`
10. **`core/controller/dto/sport/ParticipantMetadataInputGraphQLDto.java`** - add `{Sport}ParticipantMetadataInputGraphQLDto {sport}`

Add a method `{sport}Metadata(...)` to **`core/controller/dto/GameMetadataResponseFactory.java`** that returns a new `{Sport}GameMetadataGraphQLDto`. The league module uses it in step 9e.

---

## Step 8: Converters

**Create the converter classes** (2 if team-only, 3 if the sport has individual participation, plus one for a per-set or per-game score) in `src/main/java/com/wilton/playground/core/controller/converter/sport/{sport}/`:

1. **`{Sport}GameMetadataTo{Sport}GameMetadataGraphQLDto.java`**
   - `Converter<{Sport}GameMetadata, {Sport}GameMetadataGraphQLDto>`
   - With format: maps `source.getFormat()` + sport fields
   - Without format: maps sport fields only

2. **`{Sport}TeamMetadataTo{Sport}ParticipantMetadataGraphQLDto.java`**
   - `Converter<{Sport}TeamMetadata, {Sport}ParticipantMetadataGraphQLDto>`

3. **`{Sport}IndividualMetadataTo{Sport}ParticipantMetadataGraphQLDto.java`** (only if sport has INDIVIDUAL participation)
   - `Converter<{Sport}IndividualMetadata, {Sport}ParticipantMetadataGraphQLDto>`

**Register all of them** in `src/main/java/com/wilton/playground/configuration/WebConfiguration.java` where other sport converters are registered.

**Update 3 existing converters** in `core/controller/converter/`. The compiler flags none of them:

4. **`CreateGameInputGraphQLDtoToCreateGameRequest.java`**
   - Add `else if (source.{sport}() != null)` block
   - Set the request id, `SportType.{SPORT}`, start date, description and location, map metadata fields, and call `applyGameSettings(...)` with visibility and statEntryMode
   - With format: `new {Sport}GameMetadataRequest(source.{sport}().metadata().format(), ...)`
   - Without format: `new {Sport}GameMetadataRequest(source.{sport}().metadata().someField())`

5. **`UpdateGameInputGraphQLDtoToUpdateGameRequest.java`**
   - Add `else if (input.{sport}() != null)` block in `convertMetadataInput()` method that returns `new GameMetadataUpdate.{Sport}(...)`

6. **`LogGameInputGraphQLDtoToLogGameRequest.java`**
   - Add `else if (sport.{sport}() != null)` block that sets `sportType` and `metadata`. Put it before the final `else`, which takes every sport not named above it to be volleyball

---

## Step 9: Service Implementations - Switch Statements

These are the most numerous changes. The Java compiler flags the switches on sealed interfaces, and the switches on `SportType` in 9c. The switches on `SportType` for individual participants in `ParticipantMetadataServiceImpl` have a `default` branch: a missed case there compiles and then fails, or returns nothing, at run time.

### 9a. GameMetadataServiceImpl

**File:** `src/main/java/com/wilton/playground/core/service/impl/GameMetadataServiceImpl.java`

1. **Add constructor parameter** for `{Sport}GameMetadataRepository`
2. **Add cases to 4 switch statements:**
   - `getGameMetadata(Game game)` - add `case {SPORT}` to find by game ID
   - `getGameMetadata(Collection<Long>, SportType, Scrollable)` - add `case {SPORT}` for batch query
   - `createGameMetadata(Game, GameMetadataRequest)` - add `case {Sport}GameMetadataRequest r`:
     - With format: `metadata.setFormat(r.format())`
     - Without format: just set sport-specific fields
   - `updateGameMetadata(Game, GameMetadataUpdate)` - add `case GameMetadataUpdate.{Sport} u`:
     - Call `requireNotNull(...)` first for a setting that may not be cleared, as tennis does
     - Set each field with `setIfChanged(requested, current, setter)`, joined with `|`, and yield whether any changed
     - Leave the format out: it cannot be updated

### 9b. ParticipantMetadataServiceImpl

**File:** `src/main/java/com/wilton/playground/core/service/impl/ParticipantMetadataServiceImpl.java`

1. **Add constructor parameters** for `{Sport}TeamMetadataRepository` and, if step 3c applies, `{Sport}IndividualMetadataRepository`
2. **Add cases to switch statements** (the `Individual` ones only if step 3c applies):
   - `createTeamMetadata(TeamInstance)` - create {Sport}TeamMetadata
   - `createIndividualMetadata(IndividualParticipant)` - create {Sport}IndividualMetadata
   - `getTeamMetadata(Long, SportType)` - find by team instance ID
   - `getIndividualMetadata(Long, SportType)` - find by individual participant ID
   - `getTeamMetadata(Collection<Long>, SportType, Scrollable)` - batch query team metadata
   - `getIndividualMetadata(Collection<Long>, SportType, Scrollable)` - batch query individual metadata
   - `updateTeamMetadata(...)` - validate input and update team score
   - `updateTeamAggregateScore(Long, SportType, int)` - set only the aggregate that decides the winner, and add the sport to the Javadoc of this method in `ParticipantMetadataService`
   - `updateIndividualMetadata(...)` - validate input and update individual score

### 9c. GameOutcomeServiceImpl

**File:** `src/main/java/com/wilton/playground/core/service/impl/GameOutcomeServiceImpl.java`

Add a constructor parameter for `{Sport}TeamMetadataRepository`, and a `case {SPORT}` in `loadScores(...)` that reads the aggregate score.

### 9d. GameRules

**File:** `src/main/java/com/wilton/playground/core/service/impl/GameRules.java`

Add `SportType.{SPORT}, "{sport}-stats"` to `STAT_RESOURCE_BY_SPORT`. The name is the Cerbos resource of step 12; a sport with several categories names one of them. `Game.can` with `ENTER_STATS` or `ENTER_OWN_STATS` is answered from it, and every save asks it.

### 9e. League module

A league or series stores default game settings per sport, and a league result can be reported with a score per sport. Nothing outside these files is sport-specific there:

1. **`league/shared/service/dto/GameDefaults.java`** - add a nested `record {Sport}(...) implements GameDefaults`, a `@JsonSubTypes.Type(value = GameDefaults.{Sport}.class, name = "{SPORT}")`, the sport in `SUPPORTED_SPORTS`, and a case in the switches of `requireMatching`, `toGameMetadataRequest` and `participationType`
2. **`league/shared/controller/dto/GameDefaultsInputGraphQLDto.java`** - add the component `{Sport} {sport}` and its nested record
3. **`league/shared/controller/converter/GameDefaultsInputGraphQLDtoToGameDefaults.java`** - add an `if (source.{sport}() != null)` block
4. **`league/shared/controller/converter/GameDefaultsToGameMetadataResponse.java`** - add `case GameDefaults.{Sport}`, which calls the factory method of step 7
5. **`league/competition/controller/dto/SportScoreInputGraphQLDto.java`** - add `TeamScoresInputGraphQLDto {sport}`
6. **`league/competition/service/dto/ReportWithScoreInput.java`** - add a nested `record {Sport}(List<TeamScore> teamScores) implements ReportWithScoreInput`
7. **`league/competition/controller/converter/SportScoreInputGraphQLDtoToReportWithScoreInput.java`** - add an `if (source.{sport}() != null)` block

---

## Step 10: Controllers - Switch Statements

### 10a. GameController

**File:** `src/main/java/com/wilton/playground/core/controller/GameController.java`

Update `convertGameMetadata(GameMetadataEntity)`:
```java
case {Sport}GameMetadata m -> conversionService.convert(m, {Sport}GameMetadataGraphQLDto.class);
```

### 10b. GameParticipantController

**File:** `src/main/java/com/wilton/playground/core/controller/GameParticipantController.java`

Update 2 methods:

`convertTeamMetadata(TeamParticipantMetadataEntity)`:
```java
case {Sport}TeamMetadata m -> conversionService.convert(m, {Sport}ParticipantMetadataGraphQLDto.class);
```

`convertIndividualMetadata(IndividualParticipantMetadataEntity)` (only if step 3c applies):
```java
case {Sport}IndividualMetadata m -> conversionService.convert(m, {Sport}ParticipantMetadataGraphQLDto.class);
```

### 10c. Union type resolvers

**File:** `src/main/java/com/wilton/playground/configuration/graphql/GraphQLConfig.java`

Add a case to the type resolvers of `GameMetadata` and `ParticipantMetadata`. Both switches have a `default`, so the compiler does not flag a missing case:
```java
case {Sport}GameMetadataGraphQLDto ignored ->
    env.getSchema().getObjectType("{Sport}GameMetadata");
```
```java
case {Sport}ParticipantMetadataGraphQLDto ignored ->
    env.getSchema().getObjectType("{Sport}ParticipantMetadata");
```

---

## Step 11: Statistics Module (Required)

Every sport needs a statistics model. Before implementing, research the sport's standard statistics using web search or context7 to find official stat categories. Ask the user which statistics to include and confirm the list before building.

**Naming convention:** All sports use "Stats" terminology (e.g., `{Sport}Stats`, `{Sport}StatsService`). For sports with multiple stat categories (like football offensive/defensive/special teams or baseball batting/pitching/fielding), use `{Sport}{Category}Stats` and create everything below once per category. Use `VolleyballStats*` classes as the best reference implementation.

### Files to create:

**Domain:**
- `statistic/domain/{sport}/{Sport}Stats.java` - extends `AbstractStatistic`, which holds the id, user, game and version
  - Has `@Table(name = "{sport}_stats", uniqueConstraints = @UniqueConstraint(columnNames = {"user_id", "game_id"}))` and `@SequenceGenerator(name = "statistic_seq_gen", sequenceName = "{sport}_stats_seq", allocationSize = 50)`
  - If any value follows from others (a percentage, a total), override `recalculate()` and set every derived value there, to null when its inputs are missing. The save path calls it on every save; the service never does
  - Has a `SHEET`, which lists every entered field (never a derived one) with its kind, and the rules between them. The shared save reads and writes the row through it:
    ```java
    public static final StatSheet<{Sport}Stats> SHEET = new StatSheet<>(
            {Sport}Stats::new,
            List.of(
                    count("shotsMade", {Sport}Stats::getShotsMade, {Sport}Stats::setShotsMade),
                    count("shotsAttempted", {Sport}Stats::getShotsAttempted, {Sport}Stats::setShotsAttempted)),
            List.of(StatRule.madeOfAttempted("shotsMade", "shotsAttempted")));
    ```
  - The kinds are the factory methods of `StatField`: `count` (0 to 999), `signedYards` (-99 to 999), `innings` and `flag`. The rules are `StatRule.NotMore` (`madeOfAttempted` is a short form of it) and `StatRule.AtMostOne`; leave the list out if there are none

**Repository:**
- `statistic/repository/{Sport}StatsRepository.java`
  - Must extend `StatisticRepository<{Sport}Stats>`, which brings `JpaRepository`, the `JpaSpecificationExecutor` required for game visibility filtering via Cerbos PlanResources, and the query the shared save reads the stored rows with
  - Has the delete that runs when an account is removed from a game:
    ```java
    @Modifying(flushAutomatically = true)
    @Query("delete from {Sport}Stats s where s.game.id = :gameId and s.user.id in :userIds")
    int deleteForGameAndUsers(@Param("gameId") Long gameId, @Param("userIds") Collection<Long> userIds);
    ```

**Service:**
- `statistic/service/{Sport}StatsService.java` - public interface without methods of its own, extends `StatisticService<{Sport}Stats>`, which declares `getStats` and `saveStats`
- `statistic/service/impl/{Sport}StatsServiceImpl.java` - package-private, extends `AbstractStatisticService<{Sport}Stats>`, implements `{Sport}StatsService`
  - `@Autowired` constructor takes: `{Sport}StatsRepository`, `StatisticSaver`, `PermissionService`, `GamePermissionPrincipals`
  - Calls `super(new StatisticCategory<>("{sport}-stats", SportType.{SPORT}, {Sport}Stats.SHEET, repository), statisticSaver, permissionService, gamePermissionPrincipals)`. The first value is the Cerbos resource name for reading; a save asks the resource in `GameRules.STAT_RESOURCE_BY_SPORT`
  - Has no methods of its own. Only a sport that must act on saved rows overrides `onSaved`, as `BasketballStatsServiceImpl` does to publish an event
  - Saving is done by `StatisticSaver` for every category: it locks the rows, orders them, checks permissions, applies `set`, `increments` and `expect`, checks ranges and rules, and refuses an empty list, more than 200 rows, a player twice, and a player not in the game or in a block with the caller. Each of these refuses the whole save with a `RefusedError`
  - Game visibility filtering is handled automatically by `AbstractStatisticService.getStats()` using `GameVisibilityAttributeMaps`

There is no save request to write: `statistic/service/dto/StatsSaveRequest.java` serves every category.

**Update:** `statistic/service/impl/StatisticParticipantRemovalHook.java` - add the repository to the constructor and `case {SPORT} -> List.of({sport}StatsRepository::deleteForGameAndUsers);` to the switch (one entry per category)

**Controller:**
- `statistic/controller/{Sport}StatsController.java` - package-private, extends `AbstractStatisticController`
  - `@Autowired` constructor takes: `{Sport}StatsService`, `PlaygroundUserRepository`, `GameService`, `GameGraphQLDtoFactory`, `ConversionService`, `HiddenUsers`
  - `@QueryMapping` for `{sport}Stats()` with `@Argument @Valid` filter named `input`, sort, `ScrollSubrange`, `@AuthenticationPrincipal`, `@ContextValue(required = false) BlockedUserContext`. It calls `requireGameOrUserIds`, resolves `input.shareTokens()` with `linkGrants`, and wraps the converted window in `markLinkGranted`
  - `@BatchMapping` for `user` and `game` fields (delegates to `super.batchMapUser`/`super.batchMapGame`)
  - `@PreAuthorize("isAuthenticated()") @MutationMapping` for `save{Sport}Stats()`, which takes `@Argument @Valid SaveStatsInputGraphQLDto input` and returns the inherited `saveStats({sport}StatsService, input, principal, blockedUserContext, {Sport}StatsGraphQLDto.class, Save{Sport}StatsResponseGraphQLDto::new)`. Its return type is `Object`, or `RefusalInterceptor` does not turn a refusal into `RefusedError`

**GraphQL DTOs** (flat in `statistic/controller/dto/`, NOT nested by sport):
- `{Sport}StatsGraphQLDto.java` - extends `AbstractStatisticGraphQLDto`
- `{Sport}StatsFilterInputGraphQLDto.java` - `gameIds`, `userIds` and `@Size(max = 20) Set<@Size(max = 22) String> shareTokens`
- `{Sport}StatsSortInputGraphQLDto.java` - implements `SortInputGraphQLDto`
- `{Sport}StatsSortFieldInputGraphQLDto.java` (enum) - implements `SortFieldGraphQLDto`
- `Save{Sport}StatsResponseGraphQLDto.java` - `List<{Sport}StatsGraphQLDto> stats, List<RefusedStatChangeGraphQLDto> refused` (the lists have these names in every category)

There is no input DTO to write for the save: `SaveStatsInputGraphQLDto` serves every category.

**Converter** (flat in `statistic/controller/converter/`):
- `{Sport}StatsTo{Sport}StatsGraphQLDto.java` - also maps `version`

**Register the converter** in `WebConfiguration.java`. The one for the save input is there already.

**GraphQL Schema:**
- Add types and inputs to `statistics.graphqls`: `{Sport}StatsFilterInput`, `{Sport}Stats`, `{Sport}StatsEdge`, `{Sport}StatsConnection`, `{Sport}StatsSortField`, `{Sport}StatsSortInput`, `Save{Sport}StatsInput`, `{Sport}StatsChange`, `{Sport}StatIncrement`, `{Sport}StatField`, `{Sport}StatsValues`, `Save{Sport}StatsResponse`, `Save{Sport}StatsResult`
  - `{Sport}Stats` implements `Node` and has `user: GameUser!`, `game: Game!` and `version: Long!`. Copy the descriptions of `user` and `version`, that of `shareTokens`, and all those of the save types: `StatsSaveSchemaTest` compares them with basketball's
  - `{Sport}StatsValues` has every field of the `SHEET` under the same name: `Int`, or `Float` for `innings` and `Boolean` for `flag`. `{Sport}StatField` has the same fields in upper snake case and in the order of the `SHEET`, without the flags
  - The save union is `Save{Sport}StatsResponse | RefusedError`
- Add the query and the mutation to `Query` and `Mutation` in `schema.graphqls` (below)

**Database:**
- Add statistics table + sequence `{sport}_stats_seq` to `V1__initial_schema.sql`, with `version BIGINT NOT NULL DEFAULT 0`. Every statistic column is nullable
  - Declare the sequence `INCREMENT BY 50` without `CACHE`: a cache is per connection, so ids would not rise in insert order
  - Foreign keys to `playground_user` and `game` with `ON DELETE CASCADE`
  - `UNIQUE (user_id, game_id)` in that order, and an index on `game_id`. Do not add an index on `user_id`: the unique key serves reads by user
  - Two CHECK constraints that repeat the `SHEET`: `{sport}_stats_ranges` with the range of every entered column except flags, and, only if the `SHEET` has rules, `{sport}_stats_rules`. `StatsCheckConstraintsTest` compares both with the `SHEET`:
    ```sql
    CONSTRAINT {sport}_stats_ranges CHECK (
        shots_made BETWEEN 0 AND 999
        AND shots_attempted BETWEEN 0 AND 999
    ),
    CONSTRAINT {sport}_stats_rules CHECK (
        shots_made <= shots_attempted
    )
    ```

### GraphQL operations to add:

Add the query and the mutation following the volleyball pattern in `schema.graphqls`, with the same descriptions:
```graphql
{sport}Stats(
  input: {Sport}StatsFilterInput!
  sort: [{Sport}StatsSortInput!]
  first: Int
  after: String
  last: Int
  before: String
): {Sport}StatsConnection!
```
```graphql
save{Sport}Stats(
  input: Save{Sport}StatsInput!
): Save{Sport}StatsResult!
```

There is no delete mutation; a value is cleared by setting it to null.

---

## Step 12: Cerbos Policy

**Create:** `cerbos/policies/{sport}_stats.yaml` (one per category). `StatPoliciesIntegrationTest` finds the policies by this file name and checks each against the table of who may enter statistics and when.

Copy an existing sport policy (e.g., `volleyball_stats.yaml`) and change:
- `resource: "{sport}-stats"` — this must match the resource name the service implementation passes to `StatisticCategory`, and is the file name with `-` for `_`

Leave the rest as it is:
- Keep the same permission rules (read for all; create/update for owner, editor, group admin and league admin, and for participants as the game's `stat_entry_mode` allows)
- Keep the import of the `stat_entry` variables: `V.staff_may_enter` and `V.player_may_enter` say when stats may be entered, for every sport
- The read action should produce `ALWAYS_ALLOWED` — game visibility filtering is handled separately by `AbstractStatisticService` via `GameVisibilityAttributeMaps`

Add the sport to the table "Statistics by Sport" and to the list of statistics queries in `docs/authorization.md`.

---

## Step 13: Tests (Required)

Tests are a hard requirement - do not skip this step or defer it. Write tests as part of the same implementation pass, not as a follow-up task. The sport type is not done until tests exist and pass.

### Service unit tests (shared by all statistics entities):

There is no test class per statistics service. Add each statistics entity to these shared tests:
- `src/test/java/com/wilton/playground/statistic/service/impl/StatisticServicesTest.java` - `categories()`: reads, for every category
- `src/test/java/com/wilton/playground/statistic/domain/StatRuleCheckerTest.java` - `cases()`: a row that keeps and a row that breaks each rule of the `SHEET`
- `src/test/java/com/wilton/playground/statistic/domain/StatisticRecalculateTest.java` - derived values, if the entity overrides `recalculate()`; otherwise `statisticsWithoutDerivedValues()`
- The tests under "Every statistics category" below, which cover the save, the schema and the database

### Converter unit tests (1 per converter):

Test that every field maps correctly. Follow existing converter test patterns.

**Files to create/update:**
- `src/test/java/com/wilton/playground/statistic/controller/converter/` - test the entity-to-DTO converter; the save has one converter for every category, which has its test
- `src/test/java/com/wilton/playground/core/controller/converter/sport/{sport}/` - test each metadata converter
- `src/test/java/com/wilton/playground/core/controller/converter/CreateGameInputGraphQLDtoToCreateGameRequestTest.java` - add test for {sport} input
- `src/test/java/com/wilton/playground/core/controller/converter/UpdateGameInputGraphQLDtoToUpdateGameRequestTest.java` - add test for {sport} metadata

### Integration tests:

Follow `VolleyballIntegrationTest` pattern (preferred) using `HttpGraphQlTester` + Testcontainers. It extends `AbstractGameRecordingIntegrationTest` and saves through `StatsTestClient.save(...)` with a `StatsMutation`. Test:
- Creating a game with the new sport type
- Querying game metadata
- Updating participant metadata
- Statistics: save for one player and for several, query. `StatsSaveIntegrationTest` covers a player not in the game and a game of another sport for every category
- Game visibility filtering (`assertStatsReadableOnlyWithToken`)

**Files to create:**
- `src/test/java/com/wilton/playground/integration/{Sport}IntegrationTest.java`

### Existing tests to extend:

These list every sport or every statistics category by hand. Some fail until the new one is there; the others just do not cover it.

Every sport:
- `integration/AbstractIntegrationTest` - add the new tables to the `TRUNCATE` list
- `integration/ConfirmFinalizesIntegrationTest` - `leagueSports()`
- `core/service/impl/GameMetadataServiceImplTest`, `ParticipationRuleTest`, `GameOutcomeServiceImplTest`, `GameRecordingServiceImplTest`
- `league/shared/service/dto/GameDefaultsTest`
- `league/competition/controller/GameResultSchemaContributorTest` - `SportAllowsDraws`
- Tests that call the constructor of a record or class that got a new component, e.g. `new ParticipantMetadataInputGraphQLDto(...)`

Every statistics category:
- `integration/StatsMutation` - add the mutation; `StatsSaveIntegrationTest.everyMutation()` and `everySheet()` and `StatsHiddenPlayersIntegrationTest.everyStatistic()` use it. Derived values also get a test in `StatsSaveIntegrationTest.DerivedValues`, and each rule of the `SHEET` a row in `StatsSaveIntegrationTest.Rules.oneBrokenRulePerSheetRule()`
- `statistic/domain/StatisticRecalculateTest` and `StatRuleCheckerTest`
- `statistic/controller/StatsFilterValidationGraphQlTest` and `StatsHiddenPlayersGraphQlTest`
- `statistic/repository/StatsByUserIndexTest`, `StatsDeleteForGameAndUsersTest` and `StatsCheckConstraintsTest` (`statsTables()`)
- `statistic/service/impl/StatisticServicesTest` and `StatisticParticipantRemovalHookTest`
- `configuration/graphql/SchemaConventionsTest` - add `statsUser("{Sport}Stats.user")`
- `configuration/graphql/StatsSaveSchemaTest` - `categories()`; it checks the save input, the answers and the union

---

## Commit Structure

Adding a sport type touches ~90 files, tests included, across many layers. Organize commits by dependency order so each one compiles on its own and the PR is reviewable:

1. **Format enum** (if applicable) - New `{Sport}Format.java` (additive, nothing breaks)
2. **Core scaffolding** - SportType enum, game.graphqls and game-result.graphqls changes, domain entities, sealed permits, repositories, service DTOs, GraphQL DTOs, converters, service impls, league module, controllers, type resolvers, DB migration. The switch in `StatisticParticipantRemovalHook` needs the new value to compile: add `case {SPORT} -> List.of();` until commit 3
3. **Statistics module** - Statistics entity, repository, service, removal hook, controller, DTOs, converters, GraphQL schema, DB table
4. **Cerbos policies** - Authorization policy YAML files, `STAT_RESOURCE_BY_SPORT` (step 9d), `docs/authorization.md`
5. **Tests** - All new/updated test files

Run `./gradlew spotlessApply && ./gradlew classes` before each commit to ensure it compiles cleanly.

---

## Verification

After all changes, run:

```bash
# Format
./gradlew spotlessApply

# Full build + tests
./gradlew clean build

# Boot the app to verify GraphQL schema loads
./gradlew bootRun --args='--spring.profiles.active=local'
```

The Java compiler is your best friend here - a missed `case` in a switch without a `default` is a compile error. But manually verify:
- [ ] GraphQL schema has all new types in unions and @oneOf inputs
- [ ] The switches with a `default` have the new case: the individual-participant switches in `ParticipantMetadataServiceImpl`, the type resolvers in `GraphQLConfig`
- [ ] The three `if`/`else` input converters of step 8 and the two of the league module know the sport
- [ ] Database tables are created with correct FK relationships
- [ ] Cerbos policy exists for the sport's statistics, and `STAT_RESOURCE_BY_SPORT` names it
- [ ] Statistics entity covers the sport's standard stat categories
- [ ] The shared statistics tests of step 13 list each statistics entity and pass
- [ ] Converter unit tests exist and pass for each converter
- [ ] Integration tests exist and pass for each statistics entity
