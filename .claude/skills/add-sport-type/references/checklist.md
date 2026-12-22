# Add Sport Type - Full Checklist

Placeholders: `{Sport}` = PascalCase, `{SPORT}` = UPPER_SNAKE, `{sport}` = lowercase.

Use an existing sport as a reference implementation:
- **With format variants**: Basketball (team-only) or Tennis (team + individual)
- **Without format variants**: Baseball (no format enum, constant participation type)
- **Statistics module**: Volleyball (preferred — uses current "Stats" naming and latest architecture including `JpaSpecificationExecutor` and game visibility filtering)

---

## Step 1: SportType Enum + Format Enum

### 1a. Add to SportType enum

**File:** `src/main/java/com/wilton/playground/common/core/SportType.java`

`SportType` is a simple enum with no nested types. Just add the value:

```java
{SPORT},
```

### 1b. Create format enum (if sport has format variants)

**Create:** `src/main/java/com/wilton/playground/core/domain/sport/{Sport}Format.java`

Follow the pattern from `BasketballFormat` or `TennisFormat`. Each format value carries a `ParticipationType` and a nullable `Integer maxTeamSize`:

```java
package com.wilton.playground.core.domain.sport;

import com.wilton.playground.common.core.ParticipationType;
import java.util.Optional;

public enum {Sport}Format {
    // For team formats with no inherent size limit:
    SOME_FORMAT(ParticipationType.TEAM, null),
    // For individual formats:
    SINGLES(ParticipationType.INDIVIDUAL, null),
    // For formats with a definitional team size (e.g., doubles = 2):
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

    public Optional<Integer> getMaxTeamSize() {
        return Optional.ofNullable(maxTeamSize);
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

**File:** `src/main/resources/graphql/game.graphqls`

### 2a. Add to SportType enum
```graphql
enum SportType {
  BASEBALL
  BASKETBALL
  FOOTBALL
  TENNIS
  PICKLEBALL
  {SPORT}
}
```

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
  """Sport-specific fields here"""
  someField: Int
}
```

**Without format (like Baseball):**
```graphql
union GameMetadata = ... | {Sport}GameMetadata

type {Sport}GameMetadata {
  """Sport-specific fields only, no format field"""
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
3. **`GameMetadataInput`** - add `{sport}: {Sport}GameMetadataInput`

### 2h. Create the CreateGameInput variant
```graphql
input Create{Sport}GameInput {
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

All entities extend `AbstractAuditingEntity<Long>` and use the `@MapsId` pattern.

### 3a. Game metadata entity

**Create:** `src/main/java/com/wilton/playground/core/domain/sport/{Sport}GameMetadata.java`

**With format** (follow `BasketballGameMetadata`):
- `@Entity` with `@Table(name = "{sport}_game_metadata")`
- Implements `GameMetadataEntity` sealed interface
- Has `@Id Long id`, `@OneToOne(fetch = LAZY) @MapsId @JoinColumn(name = "game_id") Game game`
- Has `@Enumerated(EnumType.STRING) @Column(name = "format", updatable = false) {Sport}Format format`
- Has sport-specific fields
- `getParticipationType()` delegates to `format.getParticipationType()`
- `getMaxTeamSize()` delegates to `format.getMaxTeamSize()`

**Without format** (follow `BaseballGameMetadata`):
- Same JPA structure but NO format field
- `getParticipationType()` returns a constant (e.g., `ParticipationType.TEAM`)
- `getMaxTeamSize()` returns `Optional.empty()`

### 3b. Team participant metadata entity

**Create:** `src/main/java/com/wilton/playground/core/domain/sport/{Sport}TeamMetadata.java`

Follow `BasketballTeamMetadata` or `FootballTeamMetadata`:
- Implements `TeamParticipantMetadataEntity` sealed interface
- Has `@OneToOne @MapsId @JoinColumn(name = "team_instance_id") TeamInstance teamInstance`
- Has sport-specific score fields

### 3c. Individual participant metadata entity (only if sport has INDIVIDUAL participation)

**Only create this if the sport has at least one format with `ParticipationType.INDIVIDUAL`** (e.g., tennis SINGLES). Team-only sports like baseball and football do NOT need individual metadata -- it would be dead code that never gets instantiated.

**Create:** `src/main/java/com/wilton/playground/core/domain/sport/{Sport}IndividualMetadata.java`

Follow `BasketballIndividualMetadata`:
- Implements `IndividualParticipantMetadataEntity` sealed interface
- Has `@OneToOne @MapsId @JoinColumn(name = "individual_participant_id") IndividualParticipant individualParticipant`
- Has sport-specific score fields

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
    -- sport-specific columns
    created_by         TEXT,
    last_modified_by   TEXT,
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
    -- sport-specific columns (no format column)
    created_by         TEXT,
    last_modified_by   TEXT,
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
    -- sport-specific columns
    created_by         TEXT,
    last_modified_by   TEXT,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,
    CONSTRAINT fk_{sport}_team_metadata_team
        FOREIGN KEY (team_instance_id) REFERENCES team_instance (id) ON DELETE CASCADE
);

CREATE TABLE {sport}_individual_metadata (
    individual_participant_id BIGINT PRIMARY KEY,
    score                    INTEGER NOT NULL DEFAULT 0,
    -- sport-specific columns
    created_by               TEXT,
    last_modified_by         TEXT,
    created_date             TIMESTAMPTZ,
    last_modified_date       TIMESTAMPTZ,
    CONSTRAINT fk_{sport}_individual_metadata_participant
        FOREIGN KEY (individual_participant_id) REFERENCES individual_participant (id) ON DELETE CASCADE
);
```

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

---

## Step 6: Service DTO

### 6a. Create the request record

**Create:** `src/main/java/com/wilton/playground/core/service/dto/{Sport}GameMetadataRequest.java`

**With format:**
```java
public record {Sport}GameMetadataRequest({Sport}Format format, Integer someField)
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

**Without format:**
```java
public record {Sport}GameMetadataRequest(Integer someField)
        implements GameMetadataRequest {
    @Override
    public ParticipationType getParticipationType() {
        return ParticipationType.TEAM;  // or INDIVIDUAL, depending on the sport
    }
    @Override
    public Optional<Integer> getMaxTeamSize() {
        return Optional.empty();
    }
}
```

### 6b. Update sealed interface permits

**File:** `src/main/java/com/wilton/playground/core/service/dto/GameMetadataRequest.java`

```java
permits ..., {Sport}GameMetadataRequest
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

3. **`{Sport}GameMetadataInputGraphQLDto.java`** - Update input for game metadata (fields nullable)

4. **`Create{Sport}GameInputGraphQLDto.java`** - Create game input wrapper (has startDate, description, location, metadata, visibility, statEntryMode)

5. **`{Sport}ParticipantMetadataGraphQLDto.java`** - Output DTO for participant metadata

6. **`{Sport}ParticipantMetadataInputGraphQLDto.java`** - Input for participant metadata

Also update these existing `@oneOf` DTO records to add the new sport field:

7. **`CreateGameInputGraphQLDto.java`** - add `Create{Sport}GameInputGraphQLDto {sport}`
8. **`GameMetadataInputGraphQLDto.java`** - add `{Sport}GameMetadataInputGraphQLDto {sport}`
9. **`ParticipantMetadataInputGraphQLDto.java`** - add `{Sport}ParticipantMetadataInputGraphQLDto {sport}`

---

## Step 8: Converters

**Create 3 converter classes** in `src/main/java/com/wilton/playground/core/controller/converter/sport/{sport}/`:

1. **`{Sport}GameMetadataTo{Sport}GameMetadataGraphQLDto.java`**
   - `Converter<{Sport}GameMetadata, {Sport}GameMetadataGraphQLDto>`
   - With format: maps `source.getFormat()` + sport fields
   - Without format: maps sport fields only

2. **`{Sport}TeamMetadataTo{Sport}ParticipantMetadataGraphQLDto.java`**
   - `Converter<{Sport}TeamMetadata, {Sport}ParticipantMetadataGraphQLDto>`

3. **`{Sport}IndividualMetadataTo{Sport}ParticipantMetadataGraphQLDto.java`**
   - `Converter<{Sport}IndividualMetadata, {Sport}ParticipantMetadataGraphQLDto>`

**Register all 3 converters** in `WebConfiguration.java` where other sport converters are registered.

**Update 2 existing converters:**

4. **`CreateGameInputGraphQLDtoToCreateGameRequest.java`**
   - Add `else if (source.{sport}() != null)` block
   - Set `SportType.{SPORT}`, map metadata fields
   - With format: `new {Sport}GameMetadataRequest(source.{sport}().metadata().format(), ...)`
   - Without format: `new {Sport}GameMetadataRequest(source.{sport}().metadata().someField())`

5. **`UpdateGameInputGraphQLDtoToUpdateGameRequest.java`**
   - Add `else if (input.{sport}() != null)` block in `convertMetadataInput()` method

---

## Step 9: Service Implementations - Switch Statements

These are the most numerous changes. The Java compiler will flag them as errors due to non-exhaustive switch on sealed interfaces.

### 9a. GameMetadataServiceImpl

**File:** `src/main/java/com/wilton/playground/core/service/impl/GameMetadataServiceImpl.java`

1. **Add constructor parameter** for `{Sport}GameMetadataRepository`
2. **Add cases to 4 switch statements:**
   - `getGameMetadata(Game game)` - add `case {SPORT}` to find by game ID
   - `getGameMetadata(Collection<Long>, SportType, Scrollable)` - add `case {SPORT}` for batch query
   - `createGameMetadata(Game, GameMetadataRequest)` - add `case {Sport}GameMetadataRequest r`:
     - With format: `metadata.setFormat(r.format())`
     - Without format: just set sport-specific fields
   - `updateGameMetadata(Game, GameMetadataRequest)` - add `case {Sport}GameMetadataRequest r`

### 9b. ParticipantMetadataServiceImpl

**File:** `src/main/java/com/wilton/playground/core/service/impl/ParticipantMetadataServiceImpl.java`

1. **Add constructor parameters** for `{Sport}TeamMetadataRepository` and `{Sport}IndividualMetadataRepository`
2. **Add cases to switch statements:**
   - `createTeamMetadata(TeamInstance)` - create {Sport}TeamMetadata
   - `createIndividualMetadata(IndividualParticipant)` - create {Sport}IndividualMetadata
   - `getTeamMetadata(Long, SportType)` - find by team instance ID
   - `getIndividualMetadata(Long, SportType)` - find by individual participant ID
   - `getTeamMetadata(Collection<Long>, SportType, Scrollable)` - batch query team metadata
   - `getIndividualMetadata(Collection<Long>, SportType, Scrollable)` - batch query individual metadata
   - `updateTeamMetadata(...)` - validate input and update team score
   - `updateIndividualMetadata(...)` - validate input and update individual score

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

`convertIndividualMetadata(IndividualParticipantMetadataEntity)`:
```java
case {Sport}IndividualMetadata m -> conversionService.convert(m, {Sport}ParticipantMetadataGraphQLDto.class);
```

---

## Step 11: Statistics Module (Required)

Every sport needs a statistics model. Before implementing, research the sport's standard statistics using web search or context7 to find official stat categories. Ask the user which statistics to include and confirm the list before building.

**Naming convention:** All sports use "Stats" terminology (e.g., `{Sport}Stats`, `{Sport}StatsService`). For sports with multiple stat categories (like football offensive/defensive/special teams or baseball batting/pitching/fielding), use `{Sport}{Category}Stats`. Use `VolleyballStats*` classes as the best reference implementation.

### Files to create:

**Domain:**
- `statistic/domain/{sport}/{Sport}Statistics.java` - extends `AbstractStatistic`
  - If any value follows from others (a percentage, a total), override `recalculate()` and set every derived value there, to null when its inputs are missing. The save path calls it on every save; the service never does

**Repository:**
- `statistic/repository/{Sport}StatisticsRepository.java`
  - Must extend both `JpaRepository<{Sport}Statistics, Long>` AND `JpaSpecificationExecutor<{Sport}Statistics>` — the `JpaSpecificationExecutor` is required for game visibility filtering via Cerbos PlanResources

**Service:**
- `statistic/service/{Sport}StatisticsService.java` - interface with methods: `getStatistics`, `saveStatistics`, `saveStatisticsBulk`, `deleteStatistics`
- `statistic/service/impl/{Sport}StatisticsServiceImpl.java` - extends `AbstractStatisticService<{Sport}Statistics, {Sport}StatisticsSaveRequest>`, implements `{Sport}StatisticsService`
  - Constructor takes: `{Sport}StatisticsRepository`, `GameService`, `GameParticipantService`, `PlaygroundUserRepository`, `PermissionService`, `GameParticipantUserIdResolver`, `GameOwnershipResolver`, `GamePermissionPrincipals`, `GameWriteGate`, `GameResultPresence`, `AdvisoryLock`
  - Calls `super(RESOURCE_NAME, SportType.{SPORT}, ..., advisoryLock, "{rows}")` with the Cerbos resource name (e.g., `"{sport}-statistics"`) and the name of the list field in the bulk save input, which row errors use as their field path
  - The bulk save takes a `Collection` and passes it on in request order; `AbstractStatisticService` locks the rows, orders them, and refuses an empty list, more than 200 rows, a player twice, and a player not in the game
  - Needs `@PersistenceContext EntityManager entityManager` for the `deleteEntities` method (flush + clear)
  - Implements abstract methods: `createNewStatisticEntity`, `updateStatisticEntity`, `findAllByGameAndUserIdPairs`, `deleteEntities`, `getSpecificationExecutor`
  - Game visibility filtering is handled automatically by `AbstractStatisticService.getStatistics()` using `GameVisibilityAttributeMaps`
- `statistic/service/dto/{Sport}StatisticsSaveRequest.java` - extends `AbstractStatisticSaveRequest`, uses Builder pattern with `ArgumentValue<>` fields for partial updates

**Controller:**
- `statistic/controller/{Sport}StatisticsController.java` - extends `AbstractStatisticController`
  - Constructor takes: `{Sport}StatisticsService`, `PlaygroundUserService`, `GameService`, `GameGraphQLDtoFactory`, `ConversionService`
  - `@QueryMapping` for `{sport}Statistics()` with filter, sort, `ScrollSubrange`, `@AuthenticationPrincipal`, `@ContextValue BlockedUserContext`
  - `@BatchMapping` for `user` and `game` fields (delegates to `super.batchMapUser`/`super.batchMapGame`)
  - `@MutationMapping` for `save{Sport}Statistics()` and `save{Sport}StatisticsBulk()` with try/catch returning `GameNotFoundError`, `InvalidSportTypeError`, `GameReadOnlyError` or `InvalidInputError` (the last through `invalidStatsInput(e)`)

**GraphQL DTOs** (flat in `statistic/controller/dto/`, NOT nested by sport):
- `{Sport}StatisticsGraphQLDto.java` - extends `AbstractStatisticGraphQLDto`
- `{Sport}StatisticsFilterInputGraphQLDto.java`
- `{Sport}StatisticsSortInputGraphQLDto.java`
- `{Sport}StatisticsSortFieldInputGraphQLDto.java` (enum)
- `Save{Sport}StatisticsInputGraphQLDto.java` (single save - has gameId + userId + data fields)
- `Save{Sport}StatisticsDataGraphQLDto.java` (data-only, used in bulk save)
- `Save{Sport}StatisticsResponseGraphQLDto.java`
- `Save{Sport}StatisticsBulkInputGraphQLDto.java` (has gameId + list of data)
- `Save{Sport}StatisticsBulkResponseGraphQLDto.java`

**Converters** (flat in `statistic/controller/converter/`):
- `{Sport}StatisticsTo{Sport}StatisticsGraphQLDto.java`
- `Save{Sport}StatisticsInputGraphQLDtoTo{Sport}StatisticsSaveRequest.java`
- `Save{Sport}StatisticsDataGraphQLDtoTo{Sport}StatisticsSaveRequest.java`

**Register all 3 converters** in `WebConfiguration.java`.

**GraphQL Schema:**
- Add types, inputs, queries, and mutations to `statistics.graphqls`
  - The type has `version: Long!`; both save unions include `GameNotFoundError`, `InvalidSportTypeError`, `GameReadOnlyError` and `InvalidInputError`

**Database:**
- Add statistics table + sequence to `V1__initial_schema.sql`, with `version BIGINT NOT NULL DEFAULT 0`
  - Declare the sequence `INCREMENT BY 50` without `CACHE`: a cache is per connection, so ids would not rise in insert order

### GraphQL operations to add:

Add queries and mutations following the volleyball pattern in `statistics.graphqls`:
```graphql
# Queries
{sport}Statistics(filter: {Sport}StatisticsFilterInput!, sort: [{Sport}StatisticsSortInput!], ...): {Sport}StatisticsConnection!

# Mutations
save{Sport}Statistics(input: Save{Sport}StatisticsInput!): Save{Sport}StatisticsResult!
save{Sport}StatisticsBulk(input: Save{Sport}StatisticsBulkInput!): Save{Sport}StatisticsBulkResult!
```

---

## Step 12: Cerbos Policy

**Create:** `cerbos/policies/{sport}_statistics.yaml`

Copy an existing sport policy (e.g., `volleyball_statistics.yaml`) and change:
- `resource: "{sport}-statistics"` — this must match the `RESOURCE_NAME` constant in the service implementation
- Keep the same permission rules (read for all, create/update for owner/editor/participants, delete for owner)
- Keep the import of the `stat_entry` variables: `V.staff_may_enter` and `V.player_may_enter` say when stats may be entered, for every sport
- The read action should produce `ALWAYS_ALLOWED` — game visibility filtering is handled separately by `AbstractStatisticService` via `GameVisibilityAttributeMaps`

---

## Step 13: Tests (Required)

Tests are a hard requirement - do not skip this step or defer it. Write tests as part of the same implementation pass, not as a follow-up task. The sport type is not done until tests exist and pass.

### Service unit tests (1 per statistics entity):

Follow `VolleyballStatsServiceImplTest` pattern (preferred — uses the current architecture). For each statistics entity, test:
- Save (create new + update existing)
- Get with filters (by game, by user, by both)
- Delete
- Sport type validation (rejects wrong sport type)
- Mocks needed: `{Sport}StatisticsRepository`, `GameService`, `GameParticipantService`, `PlaygroundUserRepository`, `PermissionService`, `GameParticipantUserIdResolver`, `GameOwnershipResolver`, `GameWriteGate`, `GameResultPresence`, `AdvisoryLock`, `EntityManager`
- Add the entity to `StatisticRecalculateTest`, and the bulk mutation to `StatsMutation` and `StatsSaveIntegrationTest`

**Files to create:**
- `src/test/java/com/wilton/playground/statistic/service/impl/{Sport}StatisticsServiceImplTest.java`
- (etc. for each statistics entity)

### Converter unit tests (1 per converter):

Test that every field maps correctly. Follow existing converter test patterns.

**Files to create/update:**
- `src/test/java/com/wilton/playground/statistic/controller/converter/` - test each entity-to-DTO and input-to-request converter
- `src/test/java/com/wilton/playground/core/controller/converter/CreateGameInputGraphQLDtoToCreateGameRequestTest.java` - add test for {sport} input
- `src/test/java/com/wilton/playground/core/controller/converter/UpdateGameInputGraphQLDtoToUpdateGameRequestTest.java` - add test for {sport} metadata

### Integration tests:

Follow `VolleyballIntegrationTest` pattern (preferred) using `HttpGraphQlTester` + Testcontainers. Test:
- Creating a game with the new sport type
- Querying game metadata
- Updating participant metadata
- Statistics CRUD (save single, save bulk, query, delete)
- Game visibility filtering (statistics respect game visibility settings)

**Files to create:**
- `src/test/java/com/wilton/playground/integration/{Sport}IntegrationTest.java`

---

## Commit Structure

Adding a sport type touches ~50-60 files across many layers. Organize commits by dependency order so each one compiles on its own and the PR is reviewable:

1. **Format enum** (if applicable) - New `{Sport}Format.java` (additive, nothing breaks)
2. **Core scaffolding** - SportType enum, game.graphqls changes, domain entities, sealed permits, repositories, service DTOs, GraphQL DTOs, converters, service impls, controllers, DB migration
3. **Statistics module** - Statistics entity, repository, service, controller, DTOs, converters, GraphQL schema, DB table
4. **Cerbos policies** - Authorization policy YAML files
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

The Java compiler is your best friend here - sealed interfaces mean any missed `switch` case is a compile error. But manually verify:
- [ ] GraphQL schema has all new types in unions and @oneOf inputs
- [ ] Database tables are created with correct FK relationships
- [ ] Cerbos policy exists for the sport's statistics
- [ ] Statistics entity covers the sport's standard stat categories
- [ ] Service unit tests exist and pass for each statistics entity
- [ ] Converter unit tests exist and pass for each converter
- [ ] Integration tests exist and pass for each statistics entity
