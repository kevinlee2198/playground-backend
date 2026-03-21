# Volleyball Sport Type Design

## Summary

Add volleyball as a new sport type with two formats: **Indoor** and **Beach**. Both formats are team-only with no team size cap. Volleyball is a set-based sport, so it follows the tennis/pickleball pattern for participant metadata (sets won + per-set scores). Includes a full statistics/box score model.

## Design Decisions

| Decision | Choice | Rationale |
|---|---|---|
| Formats | `INDOOR`, `BEACH` | The two most common volleyball variants for casual play |
| Participation type | `TEAM` for both | Both formats are team-based; no individual mode |
| Max team size | `null` for both | Casual games allow flexible rosters and subs |
| Individual metadata | **Not created** | Team-only sport; no `IndividualParticipantMetadataEntity` needed (same as baseball/football) |
| Set scoring model | `setsWon` + nested `VolleyballSetScore` list | Consistent with tennis/pickleball pattern |

## Format Enum

```java
public enum VolleyballFormat {
    INDOOR(ParticipationType.TEAM, null),
    BEACH(ParticipationType.TEAM, null);
}
```

Same constructor/getter pattern as `TennisFormat`, `PickleballFormat`.

## Game Metadata

**Entity**: `VolleyballGameMetadata` extends `AbstractAuditingEntity<Long>` implements `GameMetadataEntity`

| Field | Type | Nullable | Description |
|---|---|---|---|
| `id` | `Long` | no | Shared PK with Game via `@MapsId` |
| `game` | `Game` | no | `@OneToOne(fetch = LAZY)` with `@MapsId` |
| `format` | `VolleyballFormat` | no | `@Enumerated(STRING)`, `updatable = false` |
| `bestOf` | `Integer` | yes | Number of sets (e.g., 3 or 5) |
| `pointsPerSet` | `Integer` | yes | Points to win a regular set (e.g., 25 indoor, 21 beach) |
| `pointsPerFinalSet` | `Integer` | yes | Points to win the deciding set (e.g., 15) |
| `winByTwo` | `Boolean` | yes | Whether teams must win by 2 points |

**Service DTO**: `VolleyballGameMetadataRequest` record implementing `GameMetadataRequest` with the same fields.

## Participant (Team) Metadata

**Entity**: `VolleyballTeamMetadata` extends `AbstractAuditingEntity<Long>` implements `TeamParticipantMetadataEntity`

| Field | Type | Description |
|---|---|---|
| `id` | `Long` | Shared PK with TeamInstance via `@MapsId` |
| `teamInstance` | `TeamInstance` | `@OneToOne(fetch = LAZY)` with `@MapsId`, `@OnDelete(CASCADE)` |
| `setsWon` | `int` | Total sets won, default 0 |
| `sets` | `List<VolleyballSetScore>` | `@OneToMany(mappedBy, CASCADE, orphanRemoval)`, `@OrderBy("setNumber ASC")` |

**Nested entity**: `VolleyballSetScore`

| Field | Type | Description |
|---|---|---|
| `id` | `Long` | Auto-generated PK |
| `volleyballTeamMetadata` | `VolleyballTeamMetadata` | `@ManyToOne(fetch = LAZY)` FK |
| `setNumber` | `int` | Ordering field |
| `pointsScored` | `int` | Points scored in this set |

Same pattern as `TennisSetScore`.

## Sealed Interface Updates

| Interface | Add to `permits` |
|---|---|
| `GameMetadataEntity` | `VolleyballGameMetadata` |
| `TeamParticipantMetadataEntity` | `VolleyballTeamMetadata` |
| `GameMetadataRequest` | `VolleyballGameMetadataRequest` |
| `IndividualParticipantMetadataEntity` | **No change** (team-only sport) |

Adding to `permits` will cause compiler errors in every incomplete `switch` expression, guiding the implementation of service/controller logic.

## GraphQL Schema

### Enums
```graphql
enum VolleyballFormat {
  INDOOR
  BEACH
}
```

Add `VOLLEYBALL` to `SportType` enum.

### Game Metadata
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

### Participant Metadata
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

### Inputs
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

## Statistics (Box Score)

**Entity**: `VolleyballBoxScore` extends `AbstractStatistic`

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
| `points` | `points` | `Integer` | Total points scored |

`@Table(uniqueConstraints = @UniqueConstraint(columnNames = {"player_id", "game_id"}))` and `@SequenceGenerator(name = "statistic_seq_gen", sequenceName = "volleyball_box_score_seq", allocationSize = 50)`.

`points` is computed (not in the save input): `points = kills + aces + blocks`.

### Statistics GraphQL
```graphql
type VolleyballBoxScore implements Node {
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
  points: Int
}

input SaveVolleyballBoxScoreInput {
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
```

Add `VolleyballBoxScore` to the statistics union and add `saveVolleyballBoxScore` / `deleteVolleyballBoxScore` mutations.

## Database Migration

All added to `V1__initial_schema.sql` (per CLAUDE.md -- nothing is using this DB, so we modify V1 directly).

### Tables

- `volleyball_game_metadata` -- PK `game_id` references `game(id)`, columns: `format`, `best_of`, `points_per_set`, `points_per_final_set`, `win_by_two`, audit columns
- `volleyball_team_metadata` -- PK `team_instance_id` references `team_instance(id) ON DELETE CASCADE`, columns: `sets_won`, audit columns
- `volleyball_set_score` -- PK auto-generated, FK `volleyball_team_metadata_id`, columns: `set_number`, `points_scored`
- `volleyball_box_score` -- PK auto-generated via sequence `volleyball_box_score_seq`, FKs to `player(id)` and `game(id)`, unique constraint on `(player_id, game_id)`, all stat columns

## Cerbos Policy

**File**: `cerbos/policies/volleyball_box_score.yaml`

Identical structure to `basketball_box_score.yaml` with `resource: "volleyball-box-score"`:
- `read`: all users
- `create`/`update`: game owner/editor always; participants conditionally (OPEN mode or SELF_REPORT + own stats, both require `results_finalized == false`)
- `delete`: game owner only
- `*`: system role

## Files Changed (Summary)

**New files (~15):**
- `VolleyballFormat.java` (enum)
- `VolleyballGameMetadata.java` (entity)
- `VolleyballTeamMetadata.java` (entity)
- `VolleyballSetScore.java` (entity)
- `VolleyballGameMetadataRepository.java`
- `VolleyballTeamMetadataRepository.java`
- `VolleyballGameMetadataRequest.java` (service DTO)
- GraphQL DTOs: `VolleyballGameMetadataGraphQLDto`, `VolleyballParticipantMetadataGraphQLDto`, `VolleyballSetScoreGraphQLDto`
- Converters: game metadata (entity-to-DTO, input-to-request), participant metadata (entity-to-DTO)
- `VolleyballBoxScore.java` (statistics entity)
- `VolleyballBoxScoreRepository.java`
- `VolleyballBoxScoreService.java`
- `VolleyballBoxScoreController.java`
- Statistics DTOs + converters
- `cerbos/policies/volleyball_box_score.yaml`

**Modified files (~15):**
- `SportType.java` enum
- `GameMetadataEntity.java` sealed permits
- `TeamParticipantMetadataEntity.java` sealed permits
- `GameMetadataRequest.java` sealed permits
- `game.graphqls` schema
- `statistics.graphqls` schema
- `V1__initial_schema.sql`
- `GameMetadataService` (switch cases)
- `TeamParticipantMetadataService` (switch cases)
- `GameController` / `GameMetadataController` (switch cases)
- `ParticipantMetadataController` (switch cases)
- Various converter registrations in `WebConfiguration`
- Statistics controller/service switch cases for sport routing
