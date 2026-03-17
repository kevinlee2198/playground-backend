# Replace Global SportSubtype with Sport-Specific Format Enums

## Problem

The current architecture uses a global `SportType.SportSubtype` enum shared across all sports. This enum conflates three concerns:

1. **Participation model** — team vs individual, max team size
2. **Format variant** — the specific way a sport is played (5v5, singles, flag)
3. **A single flat namespace** — `SINGLES` is the same value for Tennis and Pickleball

This breaks down when:
- **Sports have no format variants** (baseball, softball) — you're forced to either create a dummy subtype or leave the enum empty with no implementation path
- **Sports have multi-dimensional variation** (swimming has stroke, distance, and relay/individual) — a single subtype axis can't model this
- **The GraphQL schema already knows better** — it defines `BasketballSubtype`, `TennisSubtype`, etc. as separate enums, but the Java backend forces everything through one shared `SportSubtype`

Baseball is the immediate trigger: it's the first sport with no subtypes that needs an end-to-end implementation.

## Solution

Eliminate the global `SportType.SportSubtype` enum. Make format a sport-specific metadata concern. Each sport defines its own format enum (or doesn't, if it has no variants). The sealed interfaces ask for what the system actually needs — `getParticipationType()` and `getMaxTeamSize()` — instead of `getSubtype()`.

`maxTeamSize` is `Optional<Integer>` rather than `int`. Some formats have an inherent team size (doubles = 2 — that's definitional, not organizational), while others have no format-level cap (5v5 basketball casually allows subs/rotation). `Optional.empty()` means no format-level enforcement. Future organizational limits (e.g., league roster caps) would live on the `Game` or league entity as a separate concern.

## Design

### 1. Enum layer

**`SportType`** becomes a simple enum with no nested types:

```java
public enum SportType {
    BASEBALL, BASKETBALL, FOOTBALL, TENNIS, PICKLEBALL, SOFTBALL, SWIM
}
```

**`ParticipationType`** becomes its own top-level enum in `common/core/`:

```java
public enum ParticipationType { TEAM, INDIVIDUAL }
```

**Sport-specific format enums** live in `core/domain/` alongside their sport's metadata entity. Each carries participation semantics:

```java
public enum BasketballFormat {
    FIVE_ON_FIVE(ParticipationType.TEAM, null),
    THREE_ON_THREE(ParticipationType.TEAM, null);

    private final ParticipationType participationType;
    private final Integer maxTeamSize;
    // constructor
    public ParticipationType getParticipationType() { return participationType; }
    public Optional<Integer> getMaxTeamSize() { return Optional.ofNullable(maxTeamSize); }
}

public enum TennisFormat {
    SINGLES(ParticipationType.INDIVIDUAL, null),
    DOUBLES(ParticipationType.TEAM, 2);
    // same pattern
}

public enum FootballFormat {
    FLAG_FOOTBALL(ParticipationType.TEAM, null),
    AMERICAN_FOOTBALL(ParticipationType.TEAM, null);
}

public enum PickleballFormat {
    SINGLES(ParticipationType.INDIVIDUAL, null),
    DOUBLES(ParticipationType.TEAM, 2);
}
```

- **Doubles formats** return `Optional.of(2)` — this is definitional (you can't play doubles with 3 per side)
- **Individual formats** return `Optional.empty()` — no teams involved, `ParticipationType.INDIVIDUAL` handles this
- **Open team formats** return `Optional.empty()` — no format-level cap for casual play

**Important invariant:** Both SINGLES and open team formats (basketball, baseball) return `Optional.empty()` for `maxTeamSize`, but for different reasons. The `ParticipationType` guard in `createTeamInstanceFromRequest()` (`if (ParticipationType.TEAM != metadata.getParticipationType())`) prevents team operations from ever being called on SINGLES games. This guard is the safety net that distinguishes the two cases — `maxTeamSize` is never consulted for INDIVIDUAL sports because they never reach the team code path.

Baseball and softball have no format enum — their participation model is constant (TEAM, no max).

### 2. Sealed interfaces

**`GameMetadataEntity`** stops asking for a subtype and asks for what the system needs:

```java
public sealed interface GameMetadataEntity
        permits BasketballGameMetadata, TennisGameMetadata, FootballGameMetadata,
                PickleballGameMetadata, BaseballGameMetadata {
    Long getId();
    ParticipationType getParticipationType();
    Optional<Integer> getMaxTeamSize();
}
```

**`GameMetadataRequest`** follows the same pattern:

```java
public sealed interface GameMetadataRequest
        permits BasketballGameMetadataRequest, TennisGameMetadataRequest,
                FootballGameMetadataRequest, PickleballGameMetadataRequest,
                BaseballGameMetadataRequest {
    ParticipationType getParticipationType();
    Optional<Integer> getMaxTeamSize();
}
```

Each sport implementation derives these from its format enum (or returns constants for no-format sports).

**Note:** `SOFTBALL` and `SWIM` exist in `SportType` but do not have game metadata implementations yet. They are NOT included in the `permits` clause. The `GameMetadataServiceImpl` switch on `SportType` retains its `default` branch throwing `UnsupportedOperationException` for these sports until they are implemented in follow-up work.

### 3. Entity changes

**Sports with formats** (basketball, tennis, football, pickleball) — the `subtype` field changes type and name:

```java
// Before
@Enumerated(EnumType.STRING)
@Column(name = "subtype", updatable = false)
private SportSubtype subtype;

// After
@Enumerated(EnumType.STRING)
@Column(name = "format", updatable = false)
private BasketballFormat format;

@Override
public ParticipationType getParticipationType() {
    return format.getParticipationType();
}

@Override
public Optional<Integer> getMaxTeamSize() {
    return format.getMaxTeamSize();
}
```

**Sports without formats** (baseball) — no format field, constant participation model:

```java
public final class BaseballGameMetadata extends AbstractAuditingEntity<Long>
        implements GameMetadataEntity {
    // game, innings, etc. — no format field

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

### 4. Request DTO changes

**Sports with formats:**

```java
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

**Sports without formats:**

```java
public record BaseballGameMetadataRequest(Integer innings)
        implements GameMetadataRequest {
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

### 5. Service layer changes

**`GameMetadataService` interface and `GameMetadataServiceImpl`:**
- `getSubtype(Game)` method is removed from both the interface and implementation
- `createGameMetadata` and `updateGameMetadata` sealed switch branches set `format` instead of `subtype`
- New `BaseballGameMetadataRequest` case added to the switch
- All callers of `getSubtype()` migrate to `getGameMetadata(game).getParticipationType()` or `getGameMetadata(game).getMaxTeamSize()` as needed (see section 5a)

**`GameServiceImpl`:**
- `validateSportSubtype(SportType, SportSubtype)` is removed — this method validated that a subtype belongs to its sport type via `sportType.getSubtypes().contains(sportSubtype)`. With sport-specific format enums, this validation is enforced by the Java type system (a `BasketballGameMetadataRequest` can only accept a `BasketballFormat`). No runtime check needed.
- The call at game creation (`validateSportSubtype(gameToSave.getSportType(), request.getMetadata().getSubtype())`) is removed

**`GameParticipantServiceImpl`:**
- `isPlayerInGame()`, `createIndividualParticipant()`, `createTeamInstanceFromRequest()`: replace `gameMetadataService.getSubtype(game).getParticipationType()` with `gameMetadataService.getGameMetadata(game).getParticipationType()`
- `addPlayerToTeamInstance()`, `addPlayersToTeamInstance()`: replace `gameMetadataService.getSubtype(game).getMaxTeamSize()` with `gameMetadataService.getGameMetadata(game).getMaxTeamSize()`. When the `Optional` is present, pass the value to the existing capped repository query (`WHERE COUNT(*) < :maxTeamSize`). When empty, skip the cap query entirely and use a simple insert — no size validation is performed. This requires a second repository method (or conditional service-layer branching) that inserts without the `COUNT(*)` check

**`ParticipantMetadataServiceImpl`:**
- Switches on `SportType` stay as-is (they route to sport-specific repositories, which is correct)
- New baseball cases added to each switch branch

**`GameNotificationListener`:**
- `onGameStart()`: replace `gameMetadataService.getSubtype(game).getParticipationType()` with `gameMetadataService.getGameMetadata(game).getParticipationType()` for the team/individual notification routing switch

### 5a. `GameGraphQLDto.sportSubtype` — carrier field replacement

`GameGraphQLDto` has a `sportSubtype` field (type `SportSubtype`) that is NOT exposed in the GraphQL schema — it's an internal carrier field set by controllers so that downstream `@SchemaMapping` resolvers (like `GameParticipantController.participants()`) can determine participation type without re-querying metadata.

**Current callers that set it:**
- `GameController.toGameGraphQLDto()` — `dto.setSportSubtype(gameMetadataService.getSubtype(game))`
- `FeedController.friendsActivityFeed()` — same pattern
- `NotificationController` — same pattern
- `AbstractStatisticController` — same pattern

**Current callers that read it:**
- `GameParticipantController.participants()` — `game.getSportSubtype().getParticipationType()` to decide team vs individual query

**Change:** Replace `sportSubtype` with a single carrier field:
- `participationType` (type `ParticipationType`)

`maxTeamSize` is NOT carried on the DTO — it has no downstream consumer in the controller layer. Team size enforcement happens at the service layer (`GameParticipantServiceImpl`) where `getGameMetadata()` is called directly. The only consumer of the carrier field is `GameParticipantController.participants()`, which only needs `participationType` to route between team and individual queries.

Setters populate from `gameMetadataService.getGameMetadata(game)`:
```java
GameMetadataEntity metadata = gameMetadataService.getGameMetadata(game);
dto.setParticipationType(metadata.getParticipationType());
```

`GameParticipantController.participants()` reads `game.getParticipationType()` instead of `game.getSportSubtype().getParticipationType()`.

### 6. Converter and controller changes

**`CreateGameInputGraphQLDtoToCreateGameRequest`:**
- Basketball branch: `source.basketball().metadata().subtype()` becomes `source.basketball().metadata().format()`
- New baseball branch added (no format field in input)
- Pattern is identical; just the field name and type change

**`UpdateGameInputGraphQLDtoToUpdateGameRequest`:**
- Same field rename from `subtype()` to `format()` in each sport branch

**`GameController.convertGameMetadata()`:**
- Sealed switch adds `BaseballGameMetadata` case
- Each case maps the sport-specific format to the GraphQL DTO field

**GraphQL DTOs:**
- `*GameMetadataGraphQLDto` records: `subtype` field renamed to `format`, type changes from `SportSubtype` to sport-specific format enum (e.g., `BasketballFormat`)
- `Create*GameMetadataInputGraphQLDto`: same rename
- `*GameMetadataInputGraphQLDto` (update inputs): same rename — these have the field as optional/nullable, that stays the same
- New `BaseballGameMetadataGraphQLDto` and `CreateBaseballGameMetadataInputGraphQLDto` (no format field)
- New `BaseballGameMetadataInputGraphQLDto` (update input, no format field)

### 7. GraphQL schema changes

Rename `subtype` field to `format` and rename the enums for clarity:

```graphql
enum BasketballFormat { FIVE_ON_FIVE, THREE_ON_THREE }
enum TennisFormat { SINGLES, DOUBLES }
enum FootballFormat { FLAG_FOOTBALL, AMERICAN_FOOTBALL }
enum PickleballFormat { SINGLES, DOUBLES }

type BasketballGameMetadata {
  format: BasketballFormat!
  periods: Int
}

type TennisGameMetadata {
  format: TennisFormat!
  bestOf: Int!
  tiebreakFinalSet: Boolean!
}

# Baseball — no format field
type BaseballGameMetadata {
  innings: Int
}
```

Add `BASEBALL` to the `SportType` enum. Add `BaseballGameMetadata` to the `GameMetadata` union. Add `baseball` branch to `CreateGameInput @oneOf`, `GameMetadataInput @oneOf`, and `ParticipantMetadataInput @oneOf`.

The update metadata inputs (`BasketballGameMetadataInput`, `TennisGameMetadataInput`, etc.) also rename `subtype` to `format` with the same nullability (optional for updates).

### 8. Database changes

Since the project uses V1 flyway with breaking changes allowed:

- Rename `subtype` column to `format` in all sport metadata tables (`basketball_game_metadata`, `tennis_game_metadata`, `football_game_metadata`, `pickleball_game_metadata`)
- Create `baseball_game_metadata` table with no `format` column:
  ```sql
  CREATE TABLE baseball_game_metadata (
      game_id BIGINT PRIMARY KEY,
      innings INTEGER,
      created_by VARCHAR(255) NOT NULL,
      last_modified_by VARCHAR(255) NOT NULL,
      created_date TIMESTAMPTZ NOT NULL DEFAULT NOW(),
      last_modified_date TIMESTAMPTZ NOT NULL DEFAULT NOW(),
      CONSTRAINT fk_baseball_game_metadata_game
          FOREIGN KEY (game_id) REFERENCES game (id) ON DELETE CASCADE
  );
  ```
- The stored enum values stay the same (`FIVE_ON_FIVE`, `SINGLES`, etc.) — only the column name changes

### 9. Cerbos policy

Add `baseball` resource policy following the existing pattern in `cerbos/policies/`. The policy structure is identical to other sports — the format/subtype distinction doesn't affect authorization rules.

### 10. Statistics module

Baseball statistics are **deferred to a follow-up change**. This spec covers the format refactor and baseball game metadata only. Adding baseball-specific statistics (entities, converters, controllers, GraphQL types) will follow the `add-sport-type` skill once the format refactor is complete.

## Impact summary

| Layer | Change type |
|-------|------------|
| `SportType.java` | Remove nested `SportSubtype` and `ParticipationType` enums, remove subtype references |
| `ParticipationType.java` | New top-level enum (extracted from `SportType`) |
| `BasketballFormat.java` etc. | New sport-specific format enums (4 total) |
| `GameMetadataEntity.java` | Interface contract: `getSubtype()` to `getParticipationType()` + `getMaxTeamSize()` (returns `Optional<Integer>`) |
| `GameMetadataRequest.java` | Same contract change |
| `*GameMetadata.java` entities | `subtype` field to `format` field with sport-specific enum type |
| `*GameMetadataRequest.java` records | Same field change |
| `GameMetadataService.java` + impl | Remove `getSubtype()`, add baseball case |
| `GameServiceImpl.java` | Remove `validateSportSubtype()` — type system handles this now |
| `GameParticipantServiceImpl.java` | Replace `getSubtype()` calls with `getGameMetadata()` for participation type and max team size |
| `GameNotificationListener.java` | Replace `getSubtype()` call with `getGameMetadata()` for notification routing |
| `GameGraphQLDto.java` | Replace `sportSubtype` carrier field with `participationType` only (no `maxTeamSize` — no downstream consumer) |
| `ParticipantMetadataServiceImpl.java` | Add baseball cases to switches |
| Converters and controllers | Field rename, add baseball branches, update `GameGraphQLDto` population |
| GraphQL DTOs | Field rename, add baseball DTOs |
| `game.graphqls` | Enum rename, field rename, add baseball types/inputs |
| `V1__initial_schema.sql` | Column rename `subtype` to `format`, add baseball table |
| Cerbos policies | Add baseball policy |
| Tests | Update all references, add baseball tests |

## What this does NOT change

- **Sport-specific metadata tables** — each sport still has its own table. No structural DB change beyond the column rename.
- **Sealed interface pattern** — still used for compile-time exhaustiveness. Just different contract methods.
- **GraphQL union pattern** — `GameMetadata` union still works the same way. Each sport has its own type.
- **`@oneOf` input pattern** — `CreateGameInput`, `GameMetadataInput` still use `@oneOf`. Baseball is just another branch.
- **Participant metadata** — team/individual metadata entities and their sport-specific implementations are unaffected by the format refactor.
