# Volleyball Sport Type Design

## Summary

Add volleyball as a new sport type with two formats: **Indoor** and **Beach**. Both formats are team-only with no team size cap. Volleyball is a set-based sport, so it follows the tennis/pickleball pattern for participant metadata (sets won + per-set scores). Includes a full statistics model.

## Design Decisions

| Decision | Choice | Rationale |
|---|---|---|
| Formats | `INDOOR`, `BEACH` | The two most common volleyball variants for casual play |
| Participation type | `TEAM` for both | Both formats are team-based; no individual mode |
| Max team size | `null` for both | Casual games allow flexible rosters and subs |
| Individual metadata | **Not created** | Team-only sport; no `IndividualParticipantMetadataEntity` needed (same as baseball/football) |
| Set scoring model | `setsWon` + nested `VolleyballSetScore` list | Consistent with tennis/pickleball pattern |
| Statistics naming | `VolleyballStatistics` (not "BoxScore") | Matches tennis/pickleball convention; "BoxScore" is basketball-specific |
| `VolleyballSetScore` FK | **Single FK** to `VolleyballTeamMetadata` only | Unlike `TennisSetScore` which has dual FKs (team + individual), volleyball is team-only so the individual FK is not needed |
| All game metadata fields nullable | Yes (except `format`) | Casual app; users may not configure set counts or point rules. Diverges from tennis where `bestOf` is required |
| `points` null handling | If all source fields (`kills`, `aces`, `blocks`) are null, `points` stays null | Consistent with basketball's `calculatePoints()` pattern |
| `BoxScoreSavedEvent` | **Not published** | Tennis and pickleball don't publish stat events; only basketball does. No need for volleyball |

## Format Enum

**File**: `core/domain/sport/VolleyballFormat.java`

```java
public enum VolleyballFormat {
    INDOOR(ParticipationType.TEAM, null),
    BEACH(ParticipationType.TEAM, null);
}
```

Same constructor/getter pattern as `TennisFormat`, `PickleballFormat`.

## Game Metadata

**Entity**: `core/domain/sport/VolleyballGameMetadata.java` -- extends `AbstractAuditingEntity<Long>` implements `GameMetadataEntity`

| Field | Type | Nullable | Description |
|---|---|---|---|
| `id` | `Long` | no | Shared PK with Game via `@MapsId` |
| `game` | `Game` | no | `@OneToOne(fetch = LAZY)` with `@MapsId` |
| `format` | `VolleyballFormat` | no | `@Enumerated(STRING)`, `updatable = false` |
| `bestOf` | `Integer` | yes | Number of sets (e.g., 3 or 5) |
| `pointsPerSet` | `Integer` | yes | Points to win a regular set (e.g., 25 indoor, 21 beach) |
| `pointsPerFinalSet` | `Integer` | yes | Points to win the deciding set (e.g., 15) |
| `winByTwo` | `Boolean` | yes | Whether teams must win by 2 points |

**Repository**: `core/repository/sport/volleyball/VolleyballGameMetadataRepository.java`

**Service DTO**: `core/service/dto/sport/VolleyballGameMetadataRequest.java` -- record implementing `GameMetadataRequest` with the same fields.

## Participant (Team) Metadata

**Entity**: `core/domain/sport/VolleyballTeamMetadata.java` -- extends `AbstractAuditingEntity<Long>` implements `TeamParticipantMetadataEntity`

| Field | Type | Description |
|---|---|---|
| `id` | `Long` | Shared PK with TeamInstance via `@MapsId` |
| `teamInstance` | `TeamInstance` | `@OneToOne(fetch = LAZY)` with `@MapsId`, `@OnDelete(CASCADE)` |
| `setsWon` | `int` | Total sets won, default 0 |
| `sets` | `List<VolleyballSetScore>` | `@OneToMany(mappedBy, CASCADE, orphanRemoval)`, `@OrderBy("setNumber ASC")` |

**Repository**: `core/repository/sport/volleyball/VolleyballTeamMetadataRepository.java`

**Nested entity**: `core/domain/sport/VolleyballSetScore.java` -- extends `AbstractAuditingEntity<Long>`

| Field | Type | Description |
|---|---|---|
| `id` | `Long` | Auto-generated PK via `@SequenceGenerator(sequenceName = "volleyball_set_score_seq", allocationSize = 50)` |
| `volleyballTeamMetadata` | `VolleyballTeamMetadata` | `@ManyToOne(fetch = LAZY)` FK -- **single FK only** (no individual FK since volleyball is team-only) |
| `setNumber` | `int` | Ordering field |
| `pointsScored` | `int` | Points scored in this set |

## Sealed Interface Updates

| Interface | Add to `permits` |
|---|---|
| `GameMetadataEntity` | `VolleyballGameMetadata` |
| `TeamParticipantMetadataEntity` | `VolleyballTeamMetadata` |
| `GameMetadataRequest` | `VolleyballGameMetadataRequest` |
| `IndividualParticipantMetadataEntity` | **No change** (team-only sport) |

Adding to `permits` will cause compiler errors in every incomplete `switch` expression, guiding the implementation of service/controller logic.

**Controller note**: `GameParticipantController.convertTeamMetadata` needs a new volleyball case. `convertIndividualMetadata` is intentionally **not changed** since volleyball is team-only.

## GraphQL Schema

### Enums (game.graphqls)
```graphql
enum VolleyballFormat {
  INDOOR
  BEACH
}
```

Add `VOLLEYBALL` to `SportType` enum.

### Game Metadata (game.graphqls)
```graphql
# Add to GameMetadata union
union GameMetadata = ... | VolleyballGameMetadata

type VolleyballGameMetadata {
  format: VolleyballFormat!
  bestOf: Int
  pointsPerSet: Int
  pointsPerFinalSet: Int
  winByTwo: Boolean
}
```

### Participant Metadata (game.graphqls)
```graphql
# Add to ParticipantMetadata union
union ParticipantMetadata = ... | VolleyballParticipantMetadata

type VolleyballParticipantMetadata {
  setsWon: Int!
  sets: [VolleyballSetScore!]!
}

type VolleyballSetScore {
  pointsScored: Int!
}
```

Note: `setNumber` is intentionally omitted from the GraphQL type -- it is an internal ordering field. Sets are returned in order via `@OrderBy`. Consistent with `TennisSetScore`.

### Inputs (game.graphqls)
```graphql
input CreateVolleyballGameMetadataInput {
  format: VolleyballFormat!
  bestOf: Int
  pointsPerSet: Int
  pointsPerFinalSet: Int
  winByTwo: Boolean
}

input VolleyballGameMetadataInput {
  format: VolleyballFormat
  bestOf: Int
  pointsPerSet: Int
  pointsPerFinalSet: Int
  winByTwo: Boolean
}

input CreateVolleyballGameInput {
  startDate: DateTime!
  description: String
  location: LocationInput
  metadata: CreateVolleyballGameMetadataInput!
  visibility: GameVisibility
  statEntryMode: StatEntryMode
}

input VolleyballParticipantMetadataInput {
  setsWon: Int!
  sets: [VolleyballSetScoreInput!]!
}

input VolleyballSetScoreInput {
  pointsScored: Int!
}
```

Add `volleyball` field to `CreateGameInput`, `GameMetadataInput`, and `ParticipantMetadataInput` `@oneOf` types.

## Statistics

### Entity

**File**: `statistic/domain/volleyball/VolleyballStatistics.java` -- extends `AbstractStatistic`

| Field | Column | Type | Description |
|---|---|---|---|
| `kills` | `kills` | `Integer` | Successful attacks resulting in a point |
| `attackErrors` | `attack_errors` | `Integer` | Attack attempts that result in an error |
| `attackAttempts` | `attack_attempts` | `Integer` | Total attack attempts |
| `aces` | `aces` | `Integer` | Service aces |
| `serviceErrors` | `service_errors` | `Integer` | Failed serve attempts |
| `blocks` | `blocks` | `Integer` | Successful blocks |
| `blockErrors` | `block_errors` | `Integer` | Block attempts that result in an error |
| `digs` | `digs` | `Integer` | Successful digs |
| `receptionErrors` | `reception_errors` | `Integer` | Reception/passing errors |
| `assists` | `assists` | `Integer` | Setting assists |
| `points` | `points` | `Integer` | Computed: `kills + aces + blocks` (null if all three are null) |

`@Table(uniqueConstraints = @UniqueConstraint(columnNames = {"player_id", "game_id"}))` and `@SequenceGenerator(name = "statistic_seq_gen", sequenceName = "volleyball_statistics_seq", allocationSize = 50)`.

### Repository

**File**: `statistic/repository/VolleyballStatisticsRepository.java`

### Service

**Interface**: `statistic/service/VolleyballStatisticsService.java`
**Implementation**: `statistic/service/impl/VolleyballStatisticsServiceImpl.java`
**Save request DTO**: `statistic/service/dto/VolleyballStatisticsSaveRequest.java`

### Controller

**File**: `statistic/controller/VolleyballStatisticsController.java`

### Controller DTOs

- `statistic/controller/dto/VolleyballStatisticsGraphQLDto.java`
- `statistic/controller/dto/VolleyballStatisticsFilterInputGraphQLDto.java`
- `statistic/controller/dto/VolleyballStatisticsSortInputGraphQLDto.java`
- `statistic/controller/dto/VolleyballStatisticsSortFieldInputGraphQLDto.java`

### Converters

- `statistic/controller/converter/SaveVolleyballStatisticsInputGraphQLDtoToVolleyballStatisticsSaveRequest.java`
- `statistic/controller/converter/SaveVolleyballStatisticsDataGraphQLDtoToVolleyballStatisticsSaveRequest.java`
- `statistic/controller/converter/VolleyballStatisticsToVolleyballStatisticsGraphQLDto.java`

### Statistics GraphQL (statistics.graphqls)

```graphql
# ============================================================================
# Volleyball Statistics
# ============================================================================

"""
Filter for volleyball statistics by game and/or player.
At least one of gameIds or playerIds must be provided.
"""
input VolleyballStatisticsFilterInput {
  gameIds: [ID!]
  playerIds: [ID!]
}

"""
Volleyball statistics for a single player in a game.
"""
type VolleyballStatistics implements Node {
  id: ID!
  player: Player!
  game: Game!
  kills: Int
  attackErrors: Int
  attackAttempts: Int
  aces: Int
  serviceErrors: Int
  blocks: Int
  blockErrors: Int
  digs: Int
  receptionErrors: Int
  assists: Int
  """Computed: kills + aces + blocks"""
  points: Int
}

type VolleyballStatisticsEdge implements Edge {
  node: VolleyballStatistics!
  cursor: String!
}

type VolleyballStatisticsConnection implements Connection {
  edges: [VolleyballStatisticsEdge!]!
  pageInfo: PageInfo!
}

enum VolleyballStatisticsSortField {
  KILLS
  POINTS
  ACES
  BLOCKS
  ASSISTS
  DIGS
}

input VolleyballStatisticsSortInput {
  field: VolleyballStatisticsSortField!
  direction: SortDirection = ASC
}

input SaveVolleyballStatisticsInput {
  playerId: ID!
  gameId: ID!
  kills: Int
  attackErrors: Int
  attackAttempts: Int
  aces: Int
  serviceErrors: Int
  blocks: Int
  blockErrors: Int
  digs: Int
  receptionErrors: Int
  assists: Int
}

"""
Volleyball statistics data for a single player within a bulk save (gameId is at parent level).
"""
input SaveVolleyballStatisticsData {
  playerId: ID!
  kills: Int
  attackErrors: Int
  attackAttempts: Int
  aces: Int
  serviceErrors: Int
  blocks: Int
  blockErrors: Int
  digs: Int
  receptionErrors: Int
  assists: Int
}

input SaveVolleyballStatisticsBulkInput {
  gameId: ID!
  statistics: [SaveVolleyballStatisticsData!]!
}

type SaveVolleyballStatisticsResponse {
  volleyballStatistics: VolleyballStatistics!
}

type SaveVolleyballStatisticsBulkResponse {
  statistics: [VolleyballStatistics!]!
}

union SaveVolleyballStatisticsResult = SaveVolleyballStatisticsResponse | GameNotFoundError | InvalidSportTypeError
union SaveVolleyballStatisticsBulkResult = SaveVolleyballStatisticsBulkResponse | GameNotFoundError | InvalidSportTypeError
```

### Schema.graphqls additions

**Query** (root Query type):
```graphql
"""
Query and filter volleyball statistics
"""
volleyballStatistics(
  input: VolleyballStatisticsFilterInput!
  sort: [VolleyballStatisticsSortInput!]
  first: Int
  after: String
  last: Int
  before: String
): VolleyballStatisticsConnection!
```

**Mutation** (root Mutation type):
```graphql
"""
Save statistics for a volleyball game.
Only available for games that are IN_PROGRESS or COMPLETE
"""
saveVolleyballStatistics(
  input: SaveVolleyballStatisticsInput!
): SaveVolleyballStatisticsResult!
"""
Save statistics for multiple players in a volleyball game.
Only available for games that are IN_PROGRESS or COMPLETE
"""
saveVolleyballStatisticsBulk(
  input: SaveVolleyballStatisticsBulkInput!
): SaveVolleyballStatisticsBulkResult!
```

No delete mutation -- consistent with all other sports (delete is handled internally by the service).

## Database Migration

All added to `V1__initial_schema.sql` (per CLAUDE.md -- nothing is using this DB, so we modify V1 directly).

### Sequences
- `CREATE SEQUENCE volleyball_set_score_seq INCREMENT BY 50;`
- `CREATE SEQUENCE volleyball_statistics_seq INCREMENT BY 50;`

### Tables

**`volleyball_game_metadata`**:
- PK `game_id BIGINT` references `game(id)`
- `format VARCHAR(255) NOT NULL`
- `best_of INTEGER`
- `points_per_set INTEGER`
- `points_per_final_set INTEGER`
- `win_by_two BOOLEAN`
- Audit columns: `created_by`, `last_modified_by`, `created_date`, `last_modified_date`

**`volleyball_team_metadata`**:
- PK `team_instance_id BIGINT` references `team_instance(id) ON DELETE CASCADE`
- `sets_won INTEGER NOT NULL DEFAULT 0`
- Audit columns

**`volleyball_set_score`**:
- PK `id BIGINT DEFAULT nextval('volleyball_set_score_seq')`
- FK `volleyball_team_metadata_id BIGINT NOT NULL` references `volleyball_team_metadata(team_instance_id)`
- `set_number INTEGER NOT NULL`
- `points_scored INTEGER NOT NULL`
- Audit columns

**`volleyball_statistics`**:
- PK `id BIGINT DEFAULT nextval('volleyball_statistics_seq')`
- FK `player_id BIGINT NOT NULL` references `player(id)`
- FK `game_id BIGINT NOT NULL` references `game(id)`
- `UNIQUE (player_id, game_id)`
- `kills INTEGER`, `attack_errors INTEGER`, `attack_attempts INTEGER`
- `aces INTEGER`, `service_errors INTEGER`
- `blocks INTEGER`, `block_errors INTEGER`
- `digs INTEGER`, `reception_errors INTEGER`
- `assists INTEGER`, `points INTEGER`
- Audit columns

## Cerbos Policy

**File**: `cerbos/policies/volleyball_statistics.yaml`

Identical structure to `tennis_statistics.yaml` with `resource: "volleyball-statistics"`:
- `read`: all users
- `create`/`update`: game owner/editor always; participants conditionally (OPEN mode or SELF_REPORT + own stats, both require `results_finalized == false`)
- `delete`: game owner only
- `*`: system role

## Core Module GraphQL DTOs

All in `core/controller/dto/sport/volleyball/`:

Output DTOs:
- `VolleyballGameMetadataGraphQLDto.java`
- `VolleyballParticipantMetadataGraphQLDto.java`
- `VolleyballSetScoreGraphQLDto.java`

Input DTOs:
- `CreateVolleyballGameInputGraphQLDto.java`
- `CreateVolleyballGameMetadataInputGraphQLDto.java`
- `VolleyballGameMetadataInputGraphQLDto.java`
- `VolleyballParticipantMetadataInputGraphQLDto.java`
- `VolleyballSetScoreInputGraphQLDto.java`

## Core Module Converters

In `core/controller/converter/sport/volleyball/`:
- `VolleyballGameMetadataToVolleyballGameMetadataGraphQLDto.java` (entity-to-DTO)
- `VolleyballTeamMetadataToVolleyballParticipantMetadataGraphQLDto.java` (entity-to-DTO)
- `VolleyballSetScoreToVolleyballSetScoreGraphQLDto.java` (entity-to-DTO)

Note: The create metadata input-to-request conversion is handled inline inside `CreateGameInputGraphQLDtoToCreateGameRequest.java` (not a separate converter), consistent with all other sports.

## WebConfiguration Registrations

The following converters must be registered in `WebConfiguration.java`:

Core converters:
- `VolleyballGameMetadataToVolleyballGameMetadataGraphQLDto`
- `VolleyballTeamMetadataToVolleyballParticipantMetadataGraphQLDto`
- `VolleyballSetScoreToVolleyballSetScoreGraphQLDto`

Statistics converters:
- `VolleyballStatisticsToVolleyballStatisticsGraphQLDto`
- `SaveVolleyballStatisticsInputGraphQLDtoToVolleyballStatisticsSaveRequest`
- `SaveVolleyballStatisticsDataGraphQLDtoToVolleyballStatisticsSaveRequest`

## Tests

### Unit Tests
- `VolleyballStatisticsServiceImplTest.java` -- service unit test with Mockito
- Converter unit tests for each new converter (input-to-request, entity-to-DTO for game metadata, participant metadata, statistics)

### GraphQL Controller Tests
- Update `CreateGameInputGraphQLDtoToCreateGameRequestTest.java` for the volleyball path
- Update `UpdateGameInputGraphQLDtoToUpdateGameRequestTest.java` for the volleyball path

### Integration Tests
- `VolleyballIntegrationTest.java` -- extends `AbstractIntegrationTest`, uses Testcontainers (PostGIS + Cerbos), creates games via GraphQL mutations, tests:
  - Create volleyball game (indoor + beach formats)
  - Add teams and players
  - Update participant metadata (set scores)
  - Save and query statistics
  - Cerbos authorization (owner vs participant vs anonymous)

## Files Changed (Complete)

**New files (~35):**

Core domain:
- `core/domain/sport/VolleyballFormat.java`
- `core/domain/sport/VolleyballGameMetadata.java`
- `core/domain/sport/VolleyballTeamMetadata.java`
- `core/domain/sport/VolleyballSetScore.java`

Core repositories (in `core/repository/sport/volleyball/`):
- `VolleyballGameMetadataRepository.java`
- `VolleyballTeamMetadataRepository.java`

Core service DTO:
- `core/service/dto/sport/VolleyballGameMetadataRequest.java`

Core GraphQL DTOs (all in `core/controller/dto/sport/volleyball/`):
- `VolleyballGameMetadataGraphQLDto.java`
- `VolleyballParticipantMetadataGraphQLDto.java`
- `VolleyballSetScoreGraphQLDto.java`
- `CreateVolleyballGameInputGraphQLDto.java`
- `CreateVolleyballGameMetadataInputGraphQLDto.java`
- `VolleyballGameMetadataInputGraphQLDto.java`
- `VolleyballParticipantMetadataInputGraphQLDto.java`
- `VolleyballSetScoreInputGraphQLDto.java`

Core converters (all in `core/controller/converter/sport/volleyball/`):
- `VolleyballGameMetadataToVolleyballGameMetadataGraphQLDto.java`
- `VolleyballTeamMetadataToVolleyballParticipantMetadataGraphQLDto.java`
- `VolleyballSetScoreToVolleyballSetScoreGraphQLDto.java`

Statistics:
- `statistic/domain/volleyball/VolleyballStatistics.java`
- `statistic/repository/VolleyballStatisticsRepository.java`
- `statistic/service/VolleyballStatisticsService.java`
- `statistic/service/impl/VolleyballStatisticsServiceImpl.java`
- `statistic/service/dto/VolleyballStatisticsSaveRequest.java`
- `statistic/controller/VolleyballStatisticsController.java`
- `statistic/controller/dto/VolleyballStatisticsGraphQLDto.java`
- `statistic/controller/dto/VolleyballStatisticsFilterInputGraphQLDto.java`
- `statistic/controller/dto/VolleyballStatisticsSortInputGraphQLDto.java`
- `statistic/controller/dto/VolleyballStatisticsSortFieldInputGraphQLDto.java`
- `statistic/controller/converter/SaveVolleyballStatisticsInputGraphQLDtoToVolleyballStatisticsSaveRequest.java`
- `statistic/controller/converter/SaveVolleyballStatisticsDataGraphQLDtoToVolleyballStatisticsSaveRequest.java`
- `statistic/controller/converter/VolleyballStatisticsToVolleyballStatisticsGraphQLDto.java`

Cerbos:
- `cerbos/policies/volleyball_statistics.yaml`

Tests:
- `VolleyballStatisticsServiceImplTest.java`
- `VolleyballIntegrationTest.java`
- Converter unit tests

**Modified files (~18):**
- `common/core/SportType.java` -- add `VOLLEYBALL`
- `core/domain/sport/GameMetadataEntity.java` -- add to `permits`
- `core/domain/sport/TeamParticipantMetadataEntity.java` -- add to `permits`
- `core/service/dto/sport/GameMetadataRequest.java` -- add to `permits`
- `core/controller/dto/CreateGameInputGraphQLDto.java` -- add `volleyball` field to `@oneOf`
- `core/controller/dto/GameMetadataInputGraphQLDto.java` -- add `volleyball` field to `@oneOf`
- `core/controller/dto/ParticipantMetadataInputGraphQLDto.java` -- add `volleyball` field to `@oneOf`
- `core/controller/converter/CreateGameInputGraphQLDtoToCreateGameRequest.java` -- volleyball case
- `game.graphqls` -- enums, types, inputs, unions
- `statistics.graphqls` -- full volleyball statistics section
- `schema.graphqls` -- query + mutations
- `V1__initial_schema.sql` -- sequences + 4 tables
- `GameMetadataService` -- switch cases
- `TeamParticipantMetadataService` -- switch cases
- `GameController` / `GameMetadataController` -- switch cases
- `GameParticipantController` -- `convertTeamMetadata` switch case only (not `convertIndividualMetadata`)
- `WebConfiguration.java` -- register 6 converters (3 core + 3 statistics)
- `CreateGameInputGraphQLDtoToCreateGameRequestTest.java`
- `UpdateGameInputGraphQLDtoToUpdateGameRequestTest.java`
