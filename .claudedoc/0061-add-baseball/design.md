# 0061: Add Baseball as a Sport

## Summary

Complete the baseball sport type implementation. Game metadata (innings) already exists. This design covers the remaining work: participant metadata, batting statistics, pitching statistics, fielding statistics, Cerbos policies, and tests.

## Design Decisions

### No format variants

Baseball is always baseball — no format enum needed. `ParticipationType.TEAM` and `maxTeamSize = Optional.empty()` are returned as constants from the entity and request DTO. This is already implemented.

### Participant metadata: runs (score)

Team participant metadata tracks `score` (runs) — same simple pattern as football. Individual participant metadata also has `score` for sealed interface completeness, though baseball is team-only so individual metadata won't be created in practice.

GraphQL types:
```graphql
type BaseballParticipantMetadata {
  score: Int!
}

input BaseballParticipantMetadataInput {
  score: Int!
}
```

### Three statistics tables: batting, pitching, fielding

Baseball has distinct batting, pitching, and fielding stat lines. All three are tracked as separate entities following the football offensive/defensive/special-teams split pattern. This supports casual games (batting only) and more structured play like intramural leagues (all three). A player can have any combination — a DH has batting only, a defensive sub has fielding only, a pitcher has pitching + possibly batting/fielding.

#### Batting Statistics

Standard batting line — the stats any scorekeeper would track:

| Field | Type | Description |
|---|---|---|
| atBats | Integer | At bats (AB) |
| runs | Integer | Runs scored (R) |
| hits | Integer | Hits (H) |
| doubles | Integer | Doubles (2B) |
| triples | Integer | Triples (3B) |
| homeRuns | Integer | Home runs (HR) |
| rbi | Integer | Runs batted in (RBI) |
| walks | Integer | Bases on balls (BB) |
| strikeouts | Integer | Strikeouts (K) |
| stolenBases | Integer | Stolen bases (SB) |
| caughtStealing | Integer | Caught stealing (CS) |
| hitByPitch | Integer | Hit by pitch (HBP) |
| sacrifices | Integer | Sacrifice bunts/flies (SAC) |
| battingAverage | Float | Calculated: H / AB |

All fields nullable (partial entry supported via `ArgumentValue`). `battingAverage` is calculated on save like basketball's `fieldGoalPercentage`.

#### Pitching Statistics

Standard pitching line:

| Field | Type | Description |
|---|---|---|
| inningsPitched | Float | Innings pitched (IP) — stored as total thirds (e.g., 19 = 6⅓ innings = 6×3+1). See conversion note below |
| hitsAllowed | Integer | Hits allowed (H) |
| runsAllowed | Integer | Runs allowed (R) |
| earnedRuns | Integer | Earned runs (ER) |
| walks | Integer | Walks (BB) |
| strikeouts | Integer | Strikeouts (K) |
| homeRunsAllowed | Integer | Home runs allowed (HR) |
| hitBatsmen | Integer | Hit batters (HB) |
| wildPitches | Integer | Wild pitches (WP) |
| pitchCount | Integer | Total pitches thrown (PC) |
| win | Boolean | Credited with win |
| loss | Boolean | Credited with loss |
| creditedSave | Boolean | Credited with save (named `creditedSave` to avoid JPA `save` method conflict) |
| era | Float | Calculated: (ER / IP) * 9 — nullable when IP is null/zero |

All fields nullable. `era` is calculated on save.

**`inningsPitched` storage as integer thirds:** Standard baseball notation uses decimals (6.1 = 6⅓, 6.2 = 6⅔) but IEEE 754 floats can't represent 6.1 exactly, which corrupts ERA calculations. Instead, store as an **integer count of thirds** (e.g., 19 = 6⅓ innings = 6×3+1 thirds). The GraphQL API accepts the standard notation (Float) and the converter translates: `6.2` → `20` on input, `20` → `6.2` on output. ERA calculation uses the raw thirds: `(earnedRuns * 27.0) / inningsPitchedThirds`.

DB column: `innings_pitched_thirds INTEGER` (not REAL).

#### Fielding Statistics

Standard fielding line:

| Field | Type | Description |
|---|---|---|
| putouts | Integer | Putouts (PO) |
| assists | Integer | Assists (A) |
| errors | Integer | Errors (E) |
| fieldingPercentage | Float | Calculated: (PO + A) / (PO + A + E) |

All fields nullable. `fieldingPercentage` is calculated on save. Separate table from batting — a defensive substitution has fielding stats without batting, a DH has batting without fielding.

## What Already Exists

These files were created in prior commits on this branch:

- `SportType.BASEBALL` in enum
- `BaseballGameMetadata` entity (innings field)
- `BaseballGameMetadataRequest` service DTO
- `BaseballGameMetadataRepository`
- `BaseballGameMetadataGraphQLDto`, `CreateBaseballGameMetadataInputGraphQLDto`, `BaseballGameMetadataInputGraphQLDto`
- `CreateBaseballGameInputGraphQLDto`
- `BaseballGameMetadataToBaseballGameMetadataGraphQLDto` converter
- `CreateGameInputGraphQLDtoToCreateGameRequest` — baseball branch
- `UpdateGameInputGraphQLDtoToUpdateGameRequest` — baseball branch
- `GameMetadataServiceImpl` — all 4 switch cases for baseball
- `GameController.convertGameMetadata()` — baseball case
- `game.graphqls` — BaseballGameMetadata type, CreateBaseballGameInput, etc.
- `V1__initial_schema.sql` — baseball_game_metadata table
- `baseball_game_metadata.yaml` Cerbos policy
- `CreateGameInputGraphQLDto` / `GameMetadataInputGraphQLDto` @oneOf — baseball fields

**Not yet done:** `BaseballGameMetadata` is in the `GameMetadata` union but `BaseballParticipantMetadata` is NOT in the `ParticipantMetadata` union. Participant metadata (team/individual entities, GraphQL types, service switch cases) is the first thing to implement.

## What Remains

### Step 1: Participant Metadata (core module)

#### Domain entities

| File | Action |
|---|---|
| `core/domain/BaseballTeamMetadata.java` | Create — `@MapsId` with TeamInstance, `int score` field. Follow `FootballTeamMetadata` pattern |
| `core/domain/BaseballIndividualMetadata.java` | Create — `@MapsId` with IndividualParticipant, `int score` field. Follow `FootballIndividualMetadata` pattern |
| `core/domain/TeamParticipantMetadataEntity.java` | Update permits — add `BaseballTeamMetadata` |
| `core/domain/IndividualParticipantMetadataEntity.java` | Update permits — add `BaseballIndividualMetadata` |

#### Repositories

| File | Action |
|---|---|
| `core/repository/BaseballTeamMetadataRepository.java` | Create — `findByTeamInstanceId`, `findByIdIn` |
| `core/repository/BaseballIndividualMetadataRepository.java` | Create — `findByIndividualParticipantId`, `findByIdIn` |

#### GraphQL DTOs

| File | Action |
|---|---|
| `core/controller/dto/sport/BaseballParticipantMetadataGraphQLDto.java` | Create — `record(int score)` |
| `core/controller/dto/sport/BaseballParticipantMetadataInputGraphQLDto.java` | Create — `record(@NotNull Integer score)` |
| `core/controller/dto/ParticipantMetadataInputGraphQLDto.java` | Update @oneOf — add `baseball` field |

#### Converters

| File | Action |
|---|---|
| `core/controller/converter/BaseballTeamMetadataToBaseballParticipantMetadataGraphQLDto.java` | Create |
| `core/controller/converter/BaseballIndividualMetadataToBaseballParticipantMetadataGraphQLDto.java` | Create |
| `configuration/WebConfiguration.java` | Register all 11 new converters: 2 participant metadata (team + individual) + 9 statistics (3 entity-to-DTO + 3 Input-to-SaveRequest + 3 Data-to-SaveRequest) |

#### Service layer

| File | Action |
|---|---|
| `core/service/impl/ParticipantMetadataServiceImpl.java` | Add `BASEBALL` cases to all switch statements (create, get, update for both team and individual) |

#### Controller

| File | Action |
|---|---|
| `core/controller/GameParticipantController.java` | Add `BaseballTeamMetadata` and `BaseballIndividualMetadata` cases to `convertTeamMetadata()` and `convertIndividualMetadata()` |

#### GraphQL schema

| File | Action |
|---|---|
| `game.graphqls` | Add `BaseballParticipantMetadata` to `ParticipantMetadata` union, add type, add input, add to `ParticipantMetadataInput @oneOf` |

#### Database

| File | Action |
|---|---|
| `V1__initial_schema.sql` | Add `baseball_team_metadata` and `baseball_individual_metadata` tables |

### Step 2: Batting Statistics (statistic module)

Follow `BasketballBoxScore` pattern.

#### Domain

| File | Action |
|---|---|
| `statistic/domain/baseball/BaseballBattingStats.java` | Create — extends `AbstractStatistic`, 14 fields (atBats through battingAverage), `calculateBattingAverage()` method, unique constraint on (player_id, game_id) |

#### Repository

| File | Action |
|---|---|
| `statistic/repository/BaseballBattingStatsRepository.java` | Create — extends `JpaRepository` + `JpaSpecificationExecutor`, `findByGameIdAndPlayerId`, window queries. No `findAllGameScores` aggregate query — baseball team scores come from participant metadata, not aggregated from batting stats |

#### Service

| File | Action |
|---|---|
| `statistic/service/BaseballBattingStatsService.java` | Create interface |
| `statistic/service/impl/BaseballBattingStatsServiceImpl.java` | Create — extends `AbstractStatisticService`, resource name `"baseball-batting-stats"`, implements 5 abstract methods |
| `statistic/service/dto/BaseballBattingStatsSaveRequest.java` | Create — extends `AbstractStatisticSaveRequest`, `ArgumentValue<Integer>` for all stat fields, builder pattern |

#### Controller + DTOs

| File | Action |
|---|---|
| `statistic/controller/BaseballBattingStatsController.java` | Create — extends `AbstractStatisticController`, query + save + delete mutations, `@BatchMapping` for player/game |
| `statistic/controller/dto/BaseballBattingStatsGraphQLDto.java` | Create — extends `AbstractStatisticGraphQLDto` |
| `statistic/controller/dto/BaseballBattingStatsFilterInputGraphQLDto.java` | Create |
| `statistic/controller/dto/BaseballBattingStatsSortInputGraphQLDto.java` | Create |
| `statistic/controller/dto/SaveBaseballBattingStatsInputGraphQLDto.java` | Create — single save input |
| `statistic/controller/dto/SaveBaseballBattingStatsDataGraphQLDto.java` | Create — bulk save data (no gameId) |
| `statistic/controller/dto/SaveBaseballBattingStatsBulkInputGraphQLDto.java` | Create — bulk save wrapper |

#### Converters

| File | Action |
|---|---|
| `statistic/controller/converter/BaseballBattingStatsToBaseballBattingStatsGraphQLDto.java` | Create |
| `statistic/controller/converter/SaveBaseballBattingStatsInputGraphQLDtoToBaseballBattingStatsSaveRequest.java` | Create — single save input to request |
| `statistic/controller/converter/SaveBaseballBattingStatsDataGraphQLDtoToBaseballBattingStatsSaveRequest.java` | Create — bulk save data to request |

### Step 3: Pitching Statistics (statistic module)

Same pattern as batting, parallel structure.

#### Domain

| File | Action |
|---|---|
| `statistic/domain/baseball/BaseballPitchingStats.java` | Create — extends `AbstractStatistic`, 14 fields (inningsPitched through era), `calculateEra()` method, unique constraint on (player_id, game_id) |

#### Repository

| File | Action |
|---|---|
| `statistic/repository/BaseballPitchingStatsRepository.java` | Create |

#### Service

| File | Action |
|---|---|
| `statistic/service/BaseballPitchingStatsService.java` | Create interface |
| `statistic/service/impl/BaseballPitchingStatsServiceImpl.java` | Create — extends `AbstractStatisticService`, resource name `"baseball-pitching-stats"` |
| `statistic/service/dto/BaseballPitchingStatsSaveRequest.java` | Create — `ArgumentValue<Float>` for inningsPitched, `ArgumentValue<Boolean>` for win/loss/save |

#### Controller + DTOs

| File | Action |
|---|---|
| `statistic/controller/BaseballPitchingStatsController.java` | Create |
| `statistic/controller/dto/BaseballPitchingStatsGraphQLDto.java` | Create |
| `statistic/controller/dto/BaseballPitchingStatsFilterInputGraphQLDto.java` | Create |
| `statistic/controller/dto/BaseballPitchingStatsSortInputGraphQLDto.java` | Create |
| `statistic/controller/dto/SaveBaseballPitchingStatsInputGraphQLDto.java` | Create |
| `statistic/controller/dto/SaveBaseballPitchingStatsDataGraphQLDto.java` | Create |
| `statistic/controller/dto/SaveBaseballPitchingStatsBulkInputGraphQLDto.java` | Create |

#### Converters

| File | Action |
|---|---|
| `statistic/controller/converter/BaseballPitchingStatsToBaseballPitchingStatsGraphQLDto.java` | Create |
| `statistic/controller/converter/SaveBaseballPitchingStatsInputGraphQLDtoToBaseballPitchingStatsSaveRequest.java` | Create — single save input to request |
| `statistic/controller/converter/SaveBaseballPitchingStatsDataGraphQLDtoToBaseballPitchingStatsSaveRequest.java` | Create — bulk save data to request |

### Step 3b: Fielding Statistics (statistic module)

Same pattern as batting and pitching.

#### Domain

| File | Action |
|---|---|
| `statistic/domain/baseball/BaseballFieldingStats.java` | Create — extends `AbstractStatistic`, 4 fields (putouts, assists, errors, fieldingPercentage), `calculateFieldingPercentage()` method, unique constraint on (player_id, game_id) |

#### Repository

| File | Action |
|---|---|
| `statistic/repository/BaseballFieldingStatsRepository.java` | Create |

#### Service

| File | Action |
|---|---|
| `statistic/service/BaseballFieldingStatsService.java` | Create interface |
| `statistic/service/impl/BaseballFieldingStatsServiceImpl.java` | Create — extends `AbstractStatisticService`, resource name `"baseball-fielding-stats"` |
| `statistic/service/dto/BaseballFieldingStatsSaveRequest.java` | Create — `ArgumentValue<Integer>` for putouts/assists/errors, builder pattern |

#### Controller + DTOs

| File | Action |
|---|---|
| `statistic/controller/BaseballFieldingStatsController.java` | Create |
| `statistic/controller/dto/BaseballFieldingStatsGraphQLDto.java` | Create |
| `statistic/controller/dto/BaseballFieldingStatsFilterInputGraphQLDto.java` | Create |
| `statistic/controller/dto/BaseballFieldingStatsSortInputGraphQLDto.java` | Create |
| `statistic/controller/dto/SaveBaseballFieldingStatsInputGraphQLDto.java` | Create |
| `statistic/controller/dto/SaveBaseballFieldingStatsDataGraphQLDto.java` | Create |
| `statistic/controller/dto/SaveBaseballFieldingStatsBulkInputGraphQLDto.java` | Create |

#### Converters

| File | Action |
|---|---|
| `statistic/controller/converter/BaseballFieldingStatsToBaseballFieldingStatsGraphQLDto.java` | Create |
| `statistic/controller/converter/SaveBaseballFieldingStatsInputGraphQLDtoToBaseballFieldingStatsSaveRequest.java` | Create — single save input to request |
| `statistic/controller/converter/SaveBaseballFieldingStatsDataGraphQLDtoToBaseballFieldingStatsSaveRequest.java` | Create — bulk save data to request |

### Step 4: GraphQL Schema (statistics.graphqls)

```graphql
# === BASEBALL BATTING ===

type BaseballBattingStats implements Node {
  id: ID!
  player: Player!
  game: Game!
  atBats: Int
  runs: Int
  hits: Int
  doubles: Int
  triples: Int
  homeRuns: Int
  rbi: Int
  walks: Int
  strikeouts: Int
  stolenBases: Int
  caughtStealing: Int
  hitByPitch: Int
  sacrifices: Int
  battingAverage: Float
}

type BaseballBattingStatsConnection { ... }
type BaseballBattingStatsEdge { ... }

enum BaseballBattingStatsSortField {
  HITS
  HOME_RUNS
  RBI
  BATTING_AVERAGE
  RUNS
}

input BaseballBattingStatsFilterInput {
  gameIds: [ID!]
  playerIds: [ID!]
}

input BaseballBattingStatsSortInput {
  field: BaseballBattingStatsSortField!
  direction: SortDirection!
}

input SaveBaseballBattingStatsInput { ... }
input SaveBaseballBattingStatsData { ... }
input SaveBaseballBattingStatsBulkInput { ... }

union SaveBaseballBattingStatsResult = ...
union SaveBaseballBattingStatsBulkResult = ...

# === BASEBALL PITCHING ===

type BaseballPitchingStats implements Node {
  id: ID!
  player: Player!
  game: Game!
  inningsPitched: Float
  hitsAllowed: Int
  runsAllowed: Int
  earnedRuns: Int
  walks: Int
  strikeouts: Int
  homeRunsAllowed: Int
  hitBatsmen: Int
  wildPitches: Int
  pitchCount: Int
  win: Boolean
  loss: Boolean
  creditedSave: Boolean
  era: Float
}

type BaseballPitchingStatsConnection { ... }
type BaseballPitchingStatsEdge { ... }

enum BaseballPitchingStatsSortField {
  INNINGS_PITCHED
  STRIKEOUTS
  ERA
  WALKS
}

input BaseballPitchingStatsFilterInput {
  gameIds: [ID!]
  playerIds: [ID!]
}

input BaseballPitchingStatsSortInput {
  field: BaseballPitchingStatsSortField!
  direction: SortDirection!
}

input SaveBaseballPitchingStatsInput { ... }
input SaveBaseballPitchingStatsData { ... }
input SaveBaseballPitchingStatsBulkInput { ... }

union SaveBaseballPitchingStatsResult = ...
union SaveBaseballPitchingStatsBulkResult = ...

# === BASEBALL FIELDING ===

type BaseballFieldingStats implements Node {
  id: ID!
  player: Player!
  game: Game!
  putouts: Int
  assists: Int
  errors: Int
  fieldingPercentage: Float
}

enum BaseballFieldingStatsSortField {
  PUTOUTS
  ASSISTS
  ERRORS
  FIELDING_PERCENTAGE
}

input BaseballFieldingStatsFilterInput {
  gameIds: [ID!]
  playerIds: [ID!]
}

input BaseballFieldingStatsSortInput {
  field: BaseballFieldingStatsSortField!
  direction: SortDirection!
}

type BaseballFieldingStatsConnection { ... }
type BaseballFieldingStatsEdge { ... }

input SaveBaseballFieldingStatsInput { ... }
input SaveBaseballFieldingStatsData { ... }
input SaveBaseballFieldingStatsBulkInput { ... }

union SaveBaseballFieldingStatsResult = ...
union SaveBaseballFieldingStatsBulkResult = ...
```

### Step 5: Database (V1__initial_schema.sql)

```sql
-- Participant metadata
CREATE TABLE baseball_team_metadata ( ... );
CREATE TABLE baseball_individual_metadata ( ... );

-- Statistics
CREATE SEQUENCE baseball_batting_stats_seq START WITH 1 INCREMENT BY 50 CACHE 50;
CREATE TABLE baseball_batting_stats (
  id BIGINT PRIMARY KEY DEFAULT nextval('baseball_batting_stats_seq'),
  game_id BIGINT NOT NULL,
  player_id BIGINT NOT NULL,
  at_bats INTEGER,
  runs INTEGER,
  hits INTEGER,
  doubles INTEGER,
  triples INTEGER,
  home_runs INTEGER,
  rbi INTEGER,
  walks INTEGER,
  strikeouts INTEGER,
  stolen_bases INTEGER,
  caught_stealing INTEGER,
  hit_by_pitch INTEGER,
  sacrifices INTEGER,
  batting_average REAL,
  -- audit columns + constraints
);

CREATE SEQUENCE baseball_pitching_stats_seq START WITH 1 INCREMENT BY 50 CACHE 50;
CREATE TABLE baseball_pitching_stats (
  id BIGINT PRIMARY KEY DEFAULT nextval('baseball_pitching_stats_seq'),
  game_id BIGINT NOT NULL,
  player_id BIGINT NOT NULL,
  innings_pitched_thirds INTEGER,
  hits_allowed INTEGER,
  runs_allowed INTEGER,
  earned_runs INTEGER,
  walks INTEGER,
  strikeouts INTEGER,
  home_runs_allowed INTEGER,
  hit_batsmen INTEGER,
  wild_pitches INTEGER,
  pitch_count INTEGER,
  win BOOLEAN,
  loss BOOLEAN,
  credited_save BOOLEAN,
  era REAL,
  -- audit columns + constraints
);

CREATE SEQUENCE baseball_fielding_stats_seq START WITH 1 INCREMENT BY 50 CACHE 50;
CREATE TABLE baseball_fielding_stats (
  id BIGINT PRIMARY KEY DEFAULT nextval('baseball_fielding_stats_seq'),
  game_id BIGINT NOT NULL,
  player_id BIGINT NOT NULL,
  putouts INTEGER,
  assists INTEGER,
  errors INTEGER,
  fielding_percentage REAL,
  -- audit columns + constraints
);
```

### Step 6: Cerbos Policies

| File | Action |
|---|---|
| `cerbos/policies/baseball_batting_stats.yaml` | Create — resource `"baseball-batting-stats"`, same rules as `basketball_box_score.yaml` |
| `cerbos/policies/baseball_pitching_stats.yaml` | Create — resource `"baseball-pitching-stats"`, same rules |
| `cerbos/policies/baseball_fielding_stats.yaml` | Create — resource `"baseball-fielding-stats"`, same rules |

### Step 7: schema.graphqls (queries + mutations)

Add to root schema:
```graphql
# Queries
baseballBattingStats(input: BaseballBattingStatsFilterInput!, sort: [BaseballBattingStatsSortInput!], ...): BaseballBattingStatsConnection!
baseballPitchingStats(input: BaseballPitchingStatsFilterInput!, sort: [BaseballPitchingStatsSortInput!], ...): BaseballPitchingStatsConnection!
baseballFieldingStats(input: BaseballFieldingStatsFilterInput!, sort: [BaseballFieldingStatsSortInput!], ...): BaseballFieldingStatsConnection!

# Mutations
saveBaseballBattingStats(input: SaveBaseballBattingStatsInput!): SaveBaseballBattingStatsResult!
saveBaseballBattingStatsBulk(input: SaveBaseballBattingStatsBulkInput!): SaveBaseballBattingStatsBulkResult!
saveBaseballPitchingStats(input: SaveBaseballPitchingStatsInput!): SaveBaseballPitchingStatsResult!
saveBaseballPitchingStatsBulk(input: SaveBaseballPitchingStatsBulkInput!): SaveBaseballPitchingStatsBulkResult!
saveBaseballFieldingStats(input: SaveBaseballFieldingStatsInput!): SaveBaseballFieldingStatsResult!
saveBaseballFieldingStatsBulk(input: SaveBaseballFieldingStatsBulkInput!): SaveBaseballFieldingStatsBulkResult!
```

### Step 8: Tests

#### Service unit tests
- `BaseballBattingStatsServiceImplTest.java` — save, get with filters, delete, sport type validation
- `BaseballPitchingStatsServiceImplTest.java` — same pattern
- `BaseballFieldingStatsServiceImplTest.java` — same pattern

#### Converter unit tests
- `BaseballBattingStatsToBaseballBattingStatsGraphQLDtoTest.java`
- `SaveBaseballBattingStatsInputGraphQLDtoToBaseballBattingStatsSaveRequestTest.java`
- `SaveBaseballBattingStatsDataGraphQLDtoToBaseballBattingStatsSaveRequestTest.java`
- `BaseballPitchingStatsToBaseballPitchingStatsGraphQLDtoTest.java`
- `SaveBaseballPitchingStatsInputGraphQLDtoToBaseballPitchingStatsSaveRequestTest.java`
- `SaveBaseballPitchingStatsDataGraphQLDtoToBaseballPitchingStatsSaveRequestTest.java`
- `BaseballFieldingStatsToBaseballFieldingStatsGraphQLDtoTest.java`
- `SaveBaseballFieldingStatsInputGraphQLDtoToBaseballFieldingStatsSaveRequestTest.java`
- `SaveBaseballFieldingStatsDataGraphQLDtoToBaseballFieldingStatsSaveRequestTest.java`
- `BaseballTeamMetadataToBaseballParticipantMetadataGraphQLDtoTest.java`
- `BaseballIndividualMetadataToBaseballParticipantMetadataGraphQLDtoTest.java`
- Update `CreateGameInputGraphQLDtoToCreateGameRequestTest.java` — add baseball test
- Update `UpdateGameInputGraphQLDtoToUpdateGameRequestTest.java` — add baseball test

#### Integration tests
- `BaseballBattingStatsIntegrationTest.java` — create game, add teams, save/query/delete batting stats
- `BaseballPitchingStatsIntegrationTest.java` — same for pitching
- `BaseballFieldingStatsIntegrationTest.java` — same for fielding

## Commit Plan

1. **Participant metadata** — entities, repos, DTOs, converters, service/controller switch cases, GraphQL schema, DB tables
2. **Batting statistics** — entity, repo, service, controller, DTOs, converters, GraphQL schema, DB table
3. **Pitching statistics** — same structure as batting
4. **Fielding statistics** — same structure as batting/pitching
5. **Cerbos policies** — batting, pitching, and fielding policy files
6. **Tests** — all service, converter, and integration tests

## File Count Estimate

~65-75 new/modified files total across all steps.
