# Add Sport Type - Full Checklist

Placeholders: `{Sport}` = PascalCase, `{SPORT}` = UPPER_SNAKE, `{sport}` = lowercase.

Use an existing sport (Basketball or Football for team-based, Tennis for set-based) as a reference implementation. Copy its files and adapt.

---

## Step 1: Java Enum - SportType

**File:** `src/main/java/com/wilton/playground/common/core/SportType.java`

Add the new enum value with its subtypes (if any):

```java
// With subtypes:
{SPORT}(SportSubtype.SOME_SUBTYPE, SportSubtype.ANOTHER_SUBTYPE),

// Without subtypes:
{SPORT},
```

If the sport introduces new subtypes, add them to the `SportSubtype` inner enum:

```java
SOME_SUBTYPE(ParticipationType.TEAM, 100),
ANOTHER_SUBTYPE(ParticipationType.INDIVIDUAL, 1),
```

Each subtype defines a `ParticipationType` (TEAM or INDIVIDUAL) and `maxTeamSize`.

---

## Step 2: GraphQL Schema - game.graphqls

**File:** `src/main/resources/graphql/game.graphqls`

### 2a. Add to SportType enum
```graphql
enum SportType {
  BASKETBALL
  FOOTBALL
  TENNIS
  {SPORT}
}
```

### 2b. Create subtype enum (if sport has subtypes)
```graphql
enum {Sport}Subtype {
  SUBTYPE_ONE
  SUBTYPE_TWO
}
```

### 2c. Game metadata output type
Add to the `GameMetadata` union and create the type:

```graphql
union GameMetadata = BasketballGameMetadata | TennisGameMetadata | FootballGameMetadata | {Sport}GameMetadata

type {Sport}GameMetadata {
  subtype: {Sport}Subtype!
  """Sport-specific fields here"""
  someField: Int
}
```

### 2d. Participant metadata output type
Add to the `ParticipantMetadata` union and create the type:

```graphql
union ParticipantMetadata = BasketballParticipantMetadata | TennisParticipantMetadata | FootballParticipantMetadata | {Sport}ParticipantMetadata

type {Sport}ParticipantMetadata {
  score: Int!
}
```

### 2e. Create game metadata inputs (create + update)
```graphql
input Create{Sport}GameMetadataInput {
  subtype: {Sport}Subtype!
  someField: Int
}

input {Sport}GameMetadataInput {
  subtype: {Sport}Subtype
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
  visibility: GameVisibility
  statEntryMode: StatEntryMode
}
```

---

## Step 3: Domain Entities

All entities extend `AbstractAuditingEntity<Long>` and use the `@MapsId` pattern.

### 3a. Game metadata entity

**Create:** `src/main/java/com/wilton/playground/core/domain/{Sport}GameMetadata.java`

Follow the pattern from `BasketballGameMetadata` or `FootballGameMetadata`:
- `@Entity` with `@Table(name = "{sport}_game_metadata")`
- Implements `GameMetadataEntity` sealed interface
- Has `@Id Long id`, `@OneToOne @MapsId @JoinColumn(name = "id") Game game`
- Has `@Enumerated(EnumType.STRING) SportSubtype subtype`
- Has sport-specific fields

### 3b. Team participant metadata entity

**Create:** `src/main/java/com/wilton/playground/core/domain/{Sport}TeamMetadata.java`

Follow `BasketballTeamMetadata` or `FootballTeamMetadata`:
- Implements `TeamParticipantMetadataEntity` sealed interface
- Has `@OneToOne @MapsId @JoinColumn(name = "id") TeamInstance teamInstance`
- Has sport-specific score fields

### 3c. Individual participant metadata entity

**Create:** `src/main/java/com/wilton/playground/core/domain/{Sport}IndividualMetadata.java`

Follow `BasketballIndividualMetadata` or `FootballIndividualMetadata`:
- Implements `IndividualParticipantMetadataEntity` sealed interface
- Has `@OneToOne @MapsId @JoinColumn(name = "id") IndividualParticipant individualParticipant`
- Has sport-specific score fields

### 3d. Update sealed interface permits

**Update these 3 files** to add the new types to `permits`:

1. `src/main/java/com/wilton/playground/core/domain/GameMetadataEntity.java`
   ```java
   permits BasketballGameMetadata, TennisGameMetadata, FootballGameMetadata, {Sport}GameMetadata
   ```

2. `src/main/java/com/wilton/playground/core/domain/TeamParticipantMetadataEntity.java`
   ```java
   permits BasketballTeamMetadata, TennisTeamMetadata, FootballTeamMetadata, {Sport}TeamMetadata
   ```

3. `src/main/java/com/wilton/playground/core/domain/IndividualParticipantMetadataEntity.java`
   ```java
   permits BasketballIndividualMetadata, TennisIndividualMetadata, FootballIndividualMetadata, {Sport}IndividualMetadata
   ```

---

## Step 4: Database Migration

**File:** `src/main/resources/db/migration/V1__initial_schema.sql`

Per CLAUDE.md, changes go into V1 (the schema is pre-production).

Add sequences and tables:

```sql
-- Sequences
CREATE SEQUENCE {sport}_game_metadata_seq START WITH 1 INCREMENT BY 50 CACHE 50;
CREATE SEQUENCE {sport}_team_metadata_seq START WITH 1 INCREMENT BY 50 CACHE 50;
CREATE SEQUENCE {sport}_individual_metadata_seq START WITH 1 INCREMENT BY 50 CACHE 50;

-- Game metadata table
CREATE TABLE {sport}_game_metadata (
    id          BIGINT PRIMARY KEY REFERENCES game(id) ON DELETE CASCADE,
    subtype     TEXT NOT NULL,
    -- sport-specific columns
    created_by  TEXT,
    created_date TIMESTAMPTZ DEFAULT now(),
    last_modified_by TEXT,
    last_modified_date TIMESTAMPTZ DEFAULT now()
);

-- Team participant metadata
CREATE TABLE {sport}_team_metadata (
    id              BIGINT PRIMARY KEY REFERENCES team_instance(id) ON DELETE CASCADE,
    score           INTEGER NOT NULL DEFAULT 0,
    -- sport-specific columns
    created_by      TEXT,
    created_date    TIMESTAMPTZ DEFAULT now(),
    last_modified_by TEXT,
    last_modified_date TIMESTAMPTZ DEFAULT now()
);

-- Individual participant metadata
CREATE TABLE {sport}_individual_metadata (
    id                      BIGINT PRIMARY KEY REFERENCES individual_participant(id) ON DELETE CASCADE,
    score                   INTEGER NOT NULL DEFAULT 0,
    -- sport-specific columns
    created_by              TEXT,
    created_date            TIMESTAMPTZ DEFAULT now(),
    last_modified_by        TEXT,
    last_modified_date      TIMESTAMPTZ DEFAULT now()
);
```

---

## Step 5: Repositories

**Create 3 repository interfaces** in `src/main/java/com/wilton/playground/core/repository/`:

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
       Optional<{Sport}TeamMetadata> findByTeamInstanceId(Long teamInstanceId);
       Window<{Sport}TeamMetadata> findByIdIn(
           Collection<Long> ids, ScrollPosition position, Limit limit, Sort sort);
   }
   ```

3. **`{Sport}IndividualMetadataRepository.java`**
   ```java
   public interface {Sport}IndividualMetadataRepository extends JpaRepository<{Sport}IndividualMetadata, Long> {
       Optional<{Sport}IndividualMetadata> findByIndividualParticipantId(Long individualParticipantId);
       Window<{Sport}IndividualMetadata> findByIdIn(
           Collection<Long> ids, ScrollPosition position, Limit limit, Sort sort);
   }
   ```

---

## Step 6: Service DTO

### 6a. Create the request record

**Create:** `src/main/java/com/wilton/playground/core/service/dto/{Sport}GameMetadataRequest.java`

```java
public record {Sport}GameMetadataRequest(
    SportType.SportSubtype subtype,
    // sport-specific fields
    Integer someField
) implements GameMetadataRequest {
    @Override
    public SportType.SportSubtype getSubtype() {
        return subtype;
    }
}
```

### 6b. Update sealed interface permits

**File:** `src/main/java/com/wilton/playground/core/service/dto/GameMetadataRequest.java`

```java
permits BasketballGameMetadataRequest, TennisGameMetadataRequest, FootballGameMetadataRequest, {Sport}GameMetadataRequest
```

---

## Step 7: GraphQL DTOs

**Create 6 files** in `src/main/java/com/wilton/playground/core/controller/dto/sport/`:

Copy the pattern from an existing sport (Basketball is simplest). These are:

1. **`{Sport}GameMetadataGraphQLDto.java`** - Output DTO for game metadata
2. **`Create{Sport}GameMetadataInputGraphQLDto.java`** - Create input for game metadata
3. **`{Sport}GameMetadataInputGraphQLDto.java`** - Update input for game metadata
4. **`Create{Sport}GameInputGraphQLDto.java`** - Create game input wrapper (has startDate, description, location, metadata, visibility, statEntryMode)
5. **`{Sport}ParticipantMetadataGraphQLDto.java`** - Output DTO for participant metadata
6. **`{Sport}ParticipantMetadataInputGraphQLDto.java`** - Input for participant metadata

Also update these existing `@oneOf` DTO records to add the new sport field:

7. **`CreateGameInputGraphQLDto.java`** - add `{Sport} {sport}()` accessor
8. **`GameMetadataInputGraphQLDto.java`** - add `{Sport} {sport}()` accessor
9. **`ParticipantMetadataInputGraphQLDto.java`** - add `{Sport} {sport}()` accessor

---

## Step 8: Converters

**Create 3 converter classes** in `src/main/java/com/wilton/playground/core/controller/converter/`:

1. **`{Sport}GameMetadataTo{Sport}GameMetadataGraphQLDto.java`**
   - `Converter<{Sport}GameMetadata, {Sport}GameMetadataGraphQLDto>`

2. **`{Sport}TeamMetadataTo{Sport}ParticipantMetadataGraphQLDto.java`**
   - `Converter<{Sport}TeamMetadata, {Sport}ParticipantMetadataGraphQLDto>`

3. **`{Sport}IndividualMetadataTo{Sport}ParticipantMetadataGraphQLDto.java`**
   - `Converter<{Sport}IndividualMetadata, {Sport}ParticipantMetadataGraphQLDto>`

**Update 2 existing converters:**

4. **`CreateGameInputGraphQLDtoToCreateGameRequest.java`**
   - Add `else if (source.{sport}() != null)` block following the Basketball/Football/Tennis pattern
   - Set `SportType.{SPORT}`, map metadata fields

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
   - `createGameMetadata(Game, GameMetadataRequest)` - add `case {Sport}GameMetadataRequest r` to create entity
   - `updateGameMetadata(Game, GameMetadataRequest)` - add `case {Sport}GameMetadataRequest r` to update entity

### 9b. ParticipantMetadataServiceImpl

**File:** `src/main/java/com/wilton/playground/core/service/impl/ParticipantMetadataServiceImpl.java`

1. **Add constructor parameters** for `{Sport}TeamMetadataRepository` and `{Sport}IndividualMetadataRepository`
2. **Add cases to 10 switch statements:**
   - `createTeamMetadata(TeamInstance)` - create {Sport}TeamMetadata
   - `createIndividualMetadata(IndividualParticipant)` - create {Sport}IndividualMetadata
   - `getTeamMetadata(Long, SportType)` - find by team instance ID
   - `getIndividualMetadata(Long, SportType)` - find by individual participant ID
   - `getTeamMetadata(Collection<Long>, SportType, Scrollable)` - batch query team metadata
   - `getIndividualMetadata(Collection<Long>, SportType, Scrollable)` - batch query individual metadata
   - `updateTeamMetadata(Long, SportType, ParticipantMetadataInputGraphQLDto)` - validate input and update team score
   - `updateIndividualMetadata(Long, SportType, ParticipantMetadataInputGraphQLDto)` - validate input and update individual score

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

Every sport needs a statistics/box score model. Before implementing, research the sport's standard statistics using web search or context7 to find official stat categories. Ask the user which statistics to include and confirm the list before building.

Follow the pattern from `statistic/domain/basketball/` and `statistic/controller/BasketballBoxScoreController.java`.

### Files to create:

**Domain:**
- `statistic/domain/{sport}/{Sport}Statistics.java` - extends `AbstractStatistic`

**Repository:**
- `statistic/repository/{Sport}StatisticsRepository.java`

**Service:**
- `statistic/service/{Sport}StatisticsService.java` - interface
- `statistic/service/impl/{Sport}StatisticsServiceImpl.java` - extends `AbstractStatisticService`
- `statistic/service/dto/{Sport}StatisticsSaveRequest.java` - extends `AbstractStatisticSaveRequest`

**Controller:**
- `statistic/controller/{Sport}StatisticsController.java` - extends `AbstractStatisticController`
- `statistic/controller/dto/` - GraphQL DTOs (filter input, sort input, save input, response)
- `statistic/controller/converter/` - Entity-to-DTO and input-to-request converters

**GraphQL Schema:**
- Add types, inputs, and mutations to `statistics.graphqls`

**Database:**
- Add statistics table to `V1__initial_schema.sql`

**Event listener (if auto-updating scores):**
- `statistic/listener/{Sport}GameListener.java` - listens for score change events

### GraphQL operations to add to schema.graphqls:

Add queries and mutations following the basketball pattern in `schema.graphqls`:
```graphql
# Queries
{sport}Statistics(filter: {Sport}StatisticsFilterInput!, ...): {Sport}StatisticsConnection!

# Mutations
save{Sport}Statistics(input: Save{Sport}StatisticsInput!): Save{Sport}StatisticsResult!
```

---

## Step 12: Cerbos Policy

**Create:** `cerbos/policies/{sport}_statistics.yaml`

Copy `cerbos/policies/basketball_box_score.yaml` and change:
- `resource: "{sport}-statistics"` (or `{sport}-box-score` etc.)
- Keep the same permission rules (read for all, create/update for owner/editor/participants, delete for owner)

---

## Step 13: Tests (Required)

Tests are a hard requirement - do not skip this step or defer it. Write tests as part of the same implementation pass, not as a follow-up task. The sport type is not done until tests exist and pass.

### Service unit tests (1 per statistics entity):

Follow `BasketballBoxScoreServiceImplTest` pattern. For each statistics entity, test:
- Save (create new + update existing)
- Get with filters (by game, by player, by both)
- Delete
- Sport type validation (rejects wrong sport type)

**Files to create:**
- `src/test/java/com/wilton/playground/statistic/service/impl/{Sport}OffensiveStatsServiceImplTest.java`
- `src/test/java/com/wilton/playground/statistic/service/impl/{Sport}DefensiveStatsServiceImplTest.java`
- (etc. for each statistics entity)

### Converter unit tests (1 per converter):

Test that every field maps correctly. Follow existing converter test patterns.

**Files to create/update:**
- `src/test/java/com/wilton/playground/statistic/controller/converter/` - test each entity→DTO and input→request converter
- `src/test/java/com/wilton/playground/core/controller/converter/CreateGameInputGraphQLDtoToCreateGameRequestTest.java` - add test for {sport} input
- `src/test/java/com/wilton/playground/core/controller/converter/UpdateGameInputGraphQLDtoToUpdateGameRequestTest.java` - add test for {sport} metadata

### Integration tests (1 per statistics entity):

Follow `BasketballBoxScoreIntegrationTest` pattern using `HttpGraphQlTester` + Testcontainers. Test:
- Creating a game with the new sport type
- Querying game metadata
- Updating participant metadata
- Statistics CRUD (save single, save bulk, query, delete)

**Files to create:**
- `src/test/java/com/wilton/playground/integration/{Sport}OffensiveStatsIntegrationTest.java`
- (etc. for each statistics entity)

---

## Commit Structure

Adding a sport type touches ~50-60 files across many layers. Organize commits by dependency order so each one compiles on its own and the PR is reviewable:

1. **Schema + migration** - GraphQL schema additions (`statistics.graphqls`, `schema.graphqls`) + DB migration (`V1__initial_schema.sql`)
2. **Domain + repositories** - Entity classes + repository interfaces
3. **Service layer** - Service interfaces + implementations + save request DTOs
4. **DTOs + converters** - All GraphQL DTOs + converter classes
5. **Controllers + config** - Controller classes + WebConfiguration + ResultUnionTypeResolverConfiguration registrations
6. **Cerbos policies** - Authorization policy YAML files
7. **Tests** - All new/updated test files

If the sport type enum, GraphQL game schema, game metadata entities, sealed interface permits, and core service switch statements are also new (steps 1-10), add an earlier commit:

0. **Core sport type scaffolding** - Enum, game.graphqls changes, domain entities, sealed permits, repositories, service DTOs, GraphQL DTOs, converters, service impls, controllers

Run `./gradlew spotlessApply && ./gradlew compileJava` before each commit to ensure it compiles cleanly.

---

## Verification

After all changes, run:

```bash
# Compile - sealed interface exhaustiveness will catch missed switch cases
./gradlew compileJava

# Format
./gradlew spotlessApply

# Full test suite
./gradlew test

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
