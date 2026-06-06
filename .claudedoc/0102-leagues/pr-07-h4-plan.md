# PR 7 — Step H4: League-level game defaults (rev 4)

> **⚠️ SUPERSEDED IN PART (post-impl pivot).** H4 shipped as planned, then the SOFTBALL/SWIM
> special-casing described below was removed. `createLeague` now requires `gameDefaults` for
> **every** league; those two sports (no `GameMetadataInput` branch) simply can't back a league
> and are surfaced via `LeagueGameDefaultsRequiredError`. The `LeagueGameDefaultsNotSupported*`
> and `LeagueSportNotSchedulable*` error/exception types this plan introduced are deleted. See
> `pr-07-remaining.md` → "Design pivot" for the current state.

**Status:** Implemented (with the pivot noted above)
**Driver:** Integration tests in `LeagueGameResultIntegrationTest` (uncommitted) all fail with NPE at `GameMetadataServiceImpl.createGameMetadata:136` because `LeagueScheduleServiceImpl.createScheduledGame` builds a `CreateGameRequest` without `metadata`. Real production bug uncovered by the new tests, not test-side. Existing unit tests didn't catch it because they mock `GameService.createGame`.

## Changes from rev 3

GraphQL specialist review caught a **factual error** in rev 3: I claimed `BasketballGameMetadata` / `TennisGameMetadata` / etc. carried `id: ID!` and audit fields, justifying parallel `*LeagueDefaultsType` definitions. **They don't** — they're already plain config types with exactly the shapes I was about to duplicate. Same for the input side (`GameMetadataInput @oneOf` already exists at `game.graphqls:1042`). DB specialist review caught one BLOCKER + several refinements.

The combined fix collapses the schema surface dramatically and auto-resolves the DB blocker:

- **Drop the new output union and 7 new output types.** Reuse existing `GameMetadata` union for `League.gameDefaults` (nullable).
- **Drop the new input type and 6 per-sport input types and the `LeagueGameDefaultsNone` enum.** Reuse existing `GameMetadataInput @oneOf` for `CreateLeagueInput.gameDefaults` (nullable).
- **Drop the `LeagueGameDefaults.None` Java variant.** Sealed interface has 6 variants, matching the 6 sports with metadata support. SOFTBALL/SWIM leagues store NULL.
- **Storage is nullable JSONB** (was `JSONB NOT NULL`). Auto-resolves the DB review's BLOCKER about 4 raw `INSERT INTO league` sites — they get NULL implicitly, no patching needed.
- **3 distinct typed errors on `CreateLeagueResult`** — `LeagueGameDefaultsRequiredError` (re-introduced), `LeagueGameDefaultsNotSupportedError` (new), `LeagueGameDefaultsSportMismatchError`. Reviewer (rev 2) asked for separation; now warranted.
- **`LeagueSportNotSchedulableError` carries `supportedSports: [SportType!]!`** so frontends don't hardcode the list.
- **Schema split to new file `src/main/resources/graphql/league/game-defaults.graphqls`** parallel to `schedule.graphqls` / `game-result.graphqls`.
- **`Type` suffix dropped** anywhere it appeared (codebase convention is bare `PascalCase`).
- **Schema docstring rewritten** to describe behaviour, not implementation member names.
- **SNAKE_CASE Javadoc on `League.gameDefaults`** — `spring.jackson.property-naming-strategy: SNAKE_CASE` means JSONB is stored snake_case-keyed (`win_by_two`, `tiebreak_final_set`, etc.). Round-trips work; raw SQL must use snake_case.
- **Smoke test gains a forward-compat assertion** (raw JSON with extra unknown field, verify `@JsonIgnoreProperties(ignoreUnknown = true)` works on canonical-constructor binding).
- **Fallback estimate corrected** from ~200 LOC to 500–700 LOC. Won't change the smoke-test pass/fail call but shouldn't be glossed.
- **`@JsonTypeInfo(visible = false)`** is now safe — without the `None` variant, no record component shares the discriminator field name.
- **`@oneOf` framing dropped.** It's used in 16 input types already; mature in graphql-java 25.
- **Module-boundary exposures unchanged from rev 3** — `core::dto.sport` and `core::domain.sport` still needed because `LeagueGameDefaults` records reference enums and `GameMetadataRequest` variants.

## Goal

Move sport-format config (basketball format/periods, tennis bestOf, baseball innings, etc.) onto the **League** so:

- `LeagueScheduleServiceImpl.createScheduledGame` has a sound `GameMetadataRequest` to pass through to `GameService.createGame`.
- A league plays one consistent set of rules — no risk of mixed formats inside one season.
- Per-game format follows the existing PR 7 pattern of "snapshot League state onto each scheduled game" (matches roster/team-name snapshotting). Snapshot is automatic: `GameMetadataServiceImpl.createGameMetadata` reads scalar fields off the request and writes a per-game `*_game_metadata` row.

## Non-goals

- Per-Season or per-Game format overrides (resolver wiring deferred; the `season.game_defaults_override` column ships in V1 to avoid a follow-up migration).
- SOFTBALL / SWIM scheduling support — those sports lack `*GameMetadata` entities. Same gap as `ReportWithScoreInput`.
- `updateLeagueGameDefaults` mutation — admins set defaults at create time and live with them.
- Backfilling format defaults across environments. CLAUDE.md says edits go in V1; no live data.

## Design summary

| Concern | Choice | Rationale |
|---|---|---|
| Storage | Nullable `JSONB` column `league.game_defaults`. Nullable `season.game_defaults_override` for the future override hook. | Existing JSONB infra (`Notification.tokenMap`, `SystemChatMessage.metadata`); avoids ~17 nullable per-sport columns + multi-branch CHECK; avoids 6 child tables. **Risk:** Jackson record polymorphism is unprecedented in this codebase — pinned via the smoke test in commit 1. If it fails, fall back to per-column storage (~500–700 LOC swap including 7 `@Embeddable` classes + dispatch + multi-branch CHECK). |
| Java type (entity field) | Sealed `LeagueGameDefaults` in `league.competition.service.dto` with 6 record variants (mirrors `ReportWithScoreInput`) | Modulith-clean. Matches H3b precedent. No `None` variant — null-on-storage represents SOFTBALL/SWIM. |
| Java type (translator output) | Existing `GameMetadataRequest` (in `core.service.dto.sport`) | Required by `CreateGameRequest.setMetadata`. League imports it via newly-exposed named interface. |
| Polymorphic JSON | `@JsonTypeInfo(use = NAME, property = "sport", visible = false)` + `@JsonSubTypes` + `@JsonIgnoreProperties(ignoreUnknown = true)` | `visible = false` is safe now that `None` is gone — no variant has a `sport` record component. Smoke test still verifies round-trip + forward-compat. |
| GraphQL input | Reuse existing `GameMetadataInput @oneOf` at `game.graphqls:1042`. `CreateLeagueInput.gameDefaults: GameMetadataInput` (nullable). | Schema-DTO decoupling: schema reuses, Java DTO can be parallel-defined per Modulith. Deletes 7 type definitions and a sentinel enum from rev 3. |
| GraphQL output | Reuse existing `GameMetadata` union at `game.graphqls:121`. `League.gameDefaults: GameMetadata` (nullable). | Same pattern. Deletes 7 type definitions from rev 3. SOFTBALL/SWIM leagues return null. |
| SOFTBALL / SWIM leagues | Storage is NULL; schema returns null. Scheduling rejects with `LeagueSportNotSchedulableError(supportedSports)`. | Schema literally encodes "no rules config" as null, matching reality. No sentinel needed. |
| Sport-mismatch validation | Service layer, three typed errors on `CreateLeagueResult` | Schema can't enforce semantic correctness across the two fields (`sportType` and `gameDefaults`); service must. Three errors give clients typed dispatch. |

## Module boundary changes

Four single-line edits, mirroring commit `24a32bb`:

1. `src/main/java/com/wilton/playground/core/service/dto/sport/package-info.java` (new file) — `@NamedInterface("dto.sport")`. Required so the schedule service can construct `GameMetadataRequest` variants from the league-side translator.
2. `src/main/java/com/wilton/playground/core/domain/sport/package-info.java` (new file) — `@NamedInterface("domain.sport")`. Required because `LeagueGameDefaults` variant records reference enums living here (`BasketballFormat`, `TennisFormat`, etc.).
3. `src/main/java/com/wilton/playground/league/package-info.java` — add `"core :: dto.sport"` to `allowedDependencies`. Bare module name; the FQN form does not match Modulith's display name and verification fails.
4. Same file — add `"core :: domain.sport"` for the enum imports.

## File-by-file changes

### 1. Database migration (V1, in place)

`src/main/resources/db/migration/V1__initial_schema.sql`

```sql
-- 4. league
CREATE TABLE league (
    ...
    game_defaults      JSONB,             -- NEW. NULL for SOFTBALL/SWIM (unschedulable);
                                          -- {sport: ..., ...} discriminator JSON for the 6
                                          -- sports with metadata support. Property names are
                                          -- snake_case (Spring SNAKE_CASE naming strategy).
    ...
);

-- (season DDL)
CREATE TABLE season (
    ...
    game_defaults_override  JSONB,        -- NEW. Reserved for future per-Season overrides;
                                          -- JPA-mapped this PR but no service writes yet.
    ...
);
```

No raw-insert test sites need patching — the column is nullable.

### 2. Sealed interface — league domain

New file:
`src/main/java/com/wilton/playground/league/competition/service/dto/LeagueGameDefaults.java`

```java
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "sport", visible = false)
@JsonSubTypes({
    @JsonSubTypes.Type(value = LeagueGameDefaults.Basketball.class, name = "BASKETBALL"),
    @JsonSubTypes.Type(value = LeagueGameDefaults.Football.class,   name = "FOOTBALL"),
    @JsonSubTypes.Type(value = LeagueGameDefaults.Baseball.class,   name = "BASEBALL"),
    @JsonSubTypes.Type(value = LeagueGameDefaults.Tennis.class,     name = "TENNIS"),
    @JsonSubTypes.Type(value = LeagueGameDefaults.Volleyball.class, name = "VOLLEYBALL"),
    @JsonSubTypes.Type(value = LeagueGameDefaults.Pickleball.class, name = "PICKLEBALL"),
})
@JsonIgnoreProperties(ignoreUnknown = true)
public sealed interface LeagueGameDefaults {

    SportType sport();

    record Basketball(BasketballFormat format, Integer periods) implements LeagueGameDefaults {
        @Override public SportType sport() { return SportType.BASKETBALL; }
    }
    record Football(FootballFormat format, Integer periods) implements LeagueGameDefaults { ... }
    record Baseball(Integer innings) implements LeagueGameDefaults { ... }
    record Tennis(TennisFormat format, Integer bestOf, Boolean tiebreakFinalSet) implements LeagueGameDefaults { ... }
    record Volleyball(VolleyballFormat format, Integer bestOf, Integer pointsPerSet,
                      Integer pointsPerFinalSet, Boolean winByTwo) implements LeagueGameDefaults { ... }
    record Pickleball(PickleballFormat format, Integer bestOf, Integer pointsPerGame,
                      Boolean winByTwo, PickleballScoringType scoringType) implements LeagueGameDefaults { ... }
}
```

Six variants. SOFTBALL/SWIM are null at storage and schema. Field shapes mirror `core.service.dto.sport.*GameMetadataRequest` records — the inline translator (step 8) is then trivial.

### 3. Entity

`src/main/java/com/wilton/playground/league/competition/domain/League.java`

```java
/**
 * Sport-format defaults applied at scheduling time. Null for SOFTBALL/SWIM leagues
 * (those sports lack {@code *GameMetadata} entities and cannot be scheduled via the
 * league API yet). Stored as JSONB; property names are snake_case in the DB blob
 * because Spring's {@code SNAKE_CASE} naming strategy applies to the shared
 * ObjectMapper used by the JSONB FormatMapper.
 */
@JdbcTypeCode(SqlTypes.JSON)
@Column(name = "game_defaults", columnDefinition = "jsonb")
private LeagueGameDefaults gameDefaults;
```

Plus matching getter/setter. No `@NotNull` — the column is nullable and SOFTBALL/SWIM leagues legitimately have no defaults.

`Season` (`league.competition.domain.Season`) gets the parallel field:

```java
@JdbcTypeCode(SqlTypes.JSON)
@Column(name = "game_defaults_override", columnDefinition = "jsonb")
private LeagueGameDefaults gameDefaultsOverride;
```

Plus getter/setter. Nullable; no service writes this PR; no GraphQL exposure.

### 4. Service request DTO

`src/main/java/com/wilton/playground/league/competition/service/dto/CreateLeagueRequest.java`

Add nullable `LeagueGameDefaults gameDefaults` field to the record.

### 5. GraphQL schema — input + output + errors

New file: `src/main/resources/graphql/league/game-defaults.graphqls`

```graphql
extend type League {
  """
  Sport-format defaults applied to every Game scheduled in this league. Null for
  SOFTBALL / SWIM leagues, which cannot currently be scheduled via the league API.
  Snapshotted onto each scheduled Game's per-sport metadata row at schedule time —
  changing this field later does not affect already-scheduled Games.
  """
  gameDefaults: GameMetadata
}

extend input CreateLeagueInput {
  """
  Sport-format defaults applied to every Game scheduled in this league. Required
  for sports that have a metadata variant (BASKETBALL, FOOTBALL, BASEBALL, TENNIS,
  VOLLEYBALL, PICKLEBALL); must be omitted for SOFTBALL / SWIM. The set branch
  must match the chosen `sportType`.
  """
  gameDefaults: GameMetadataInput
}

"""
The league's sport requires gameDefaults to be set, but createLeague did not
provide them. `supportedSports` lists the sports that require defaults, so clients
can render an "enter rules for sport X" form without hardcoding the list.
"""
type LeagueGameDefaultsRequiredError implements Error {
  message: String!
  sportType: SportType!
  supportedSports: [SportType!]!
}

"""
The league's sport (SOFTBALL / SWIM) does not currently support gameDefaults, but
createLeague provided them. `unsupportedSports` lists the sports that must omit
defaults.
"""
type LeagueGameDefaultsNotSupportedError implements Error {
  message: String!
  sportType: SportType!
  unsupportedSports: [SportType!]!
}

"""
The gameDefaults branch chosen does not match the league's `sportType`. Clients
should re-render the input with the matching sport branch selected.
"""
type LeagueGameDefaultsSportMismatchError implements Error {
  message: String!
  expectedSport: SportType!
  providedSport: SportType!
}

"""
The league's sport (SOFTBALL / SWIM) cannot be scheduled via the league API yet —
those sports lack `*GameMetadata` entities. `supportedSports` lists the schedulable
sports so clients can guide users toward a different league or sport.
"""
type LeagueSportNotSchedulableError implements Error {
  message: String!
  leagueId: ID!
  sportType: SportType!
  supportedSports: [SportType!]!
}
```

Result-union additions (in `league.graphqls` and `schedule.graphqls`):
- `CreateLeagueResult` += `LeagueGameDefaultsRequiredError | LeagueGameDefaultsNotSupportedError | LeagueGameDefaultsSportMismatchError`
- `CreateScheduledGameResult` += `LeagueSportNotSchedulableError` (and the per-row variant inside `CreateScheduledGamesBatchResult` picks it up via `CreateScheduledGameRowResult.result`)

No new output union, no new input type, no `none` branch, no `LeagueGameDefaultsNoneType` marker, no `LeagueGameDefaultsNone` enum. **Net: 4 new error types, 0 new union types, 0 new input/output object types.**

### 6. GraphQL DTO + converter (input)

The reused `GameMetadataInput` already has a Java DTO at `core.controller.dto.sport.GameMetadataInputGraphQLDto` (verify path during impl) — but importing it from the league module crosses a Modulith boundary into `core.controller.dto.sport.*` which has no named interface.

**Two paths:**
- **(a)** Expose `core.controller.dto.sport` as a named interface (one more package-info), import the existing DTO. Saves duplication.
- **(b)** Define a parallel `LeagueCreateInputGameMetadataGraphQLDto` in the league module (single record with the six per-sport branches as nullable fields) and a converter to `GameMetadataInput`. Per H3b precedent + DB review's preference for module isolation.

**Picking (b)** for consistency with the rev-2 decision. Schema and DTO are decoupled — schema reuses `GameMetadataInput` even though the league-side Java DTO is parallel-defined.

New files under `src/main/java/com/wilton/playground/league/competition/controller/dto/`:
- `LeagueGameDefaultsInputGraphQLDto.java` — record mapping the six per-sport branches of `GameMetadataInput @oneOf`.

New file:
`src/main/java/com/wilton/playground/league/competition/controller/converter/LeagueGameDefaultsInputGraphQLDtoToLeagueGameDefaults.java`

Mirrors `SportScoreInputGraphQLDtoToReportWithScoreInput`: pick the single set branch, build the matching `LeagueGameDefaults` variant. graphql-java enforces `@oneOf` so the "no branch set" path is defensive only.

`CreateLeagueInputGraphQLDtoToCreateLeagueRequest` updated to convert and pass `gameDefaults` through (or null when omitted).

### 7. Service — createLeague validation

`LeagueServiceImpl.createLeague`, after timezone validation and before Cerbos:

```java
LeagueGameDefaults defaults = request.gameDefaults();
SportType sport = request.sportType();
boolean sportSchedulable = SCHEDULABLE_SPORTS.contains(sport);

if (sportSchedulable && defaults == null) {
    throw new LeagueGameDefaultsRequiredException(sport, SCHEDULABLE_SPORTS);
}
if (!sportSchedulable && defaults != null) {
    throw new LeagueGameDefaultsNotSupportedException(sport, UNSCHEDULABLE_SPORTS);
}
if (defaults != null && defaults.sport() != sport) {
    throw new LeagueGameDefaultsSportMismatchException(sport, defaults.sport());
}
```

`SCHEDULABLE_SPORTS` is a static constant `EnumSet.of(BASKETBALL, FOOTBALL, BASEBALL, TENNIS, VOLLEYBALL, PICKLEBALL)`; `UNSCHEDULABLE_SPORTS` is `EnumSet.of(SOFTBALL, SWIM)`. Co-located with the exception classes, exposed for the error responses to enumerate.

`league.setGameDefaults(defaults)` after the existing setters.

### 8. Service — createScheduledGame uses gameDefaults

`LeagueScheduleServiceImpl.createScheduledGame`, after the existing league-load:

```java
LeagueGameDefaults defaults = league.getGameDefaults();
if (defaults == null) {
    throw new LeagueSportNotSchedulableException(
        league.getId(), league.getSportType(), SCHEDULABLE_SPORTS);
}
gameRequest.setMetadata(toGameMetadataRequest(defaults));
```

The translator stays inside the service:

```java
private static GameMetadataRequest toGameMetadataRequest(LeagueGameDefaults defaults) {
    return switch (defaults) {
        case Basketball b -> new BasketballGameMetadataRequest(b.format(), b.periods());
        case Football f   -> new FootballGameMetadataRequest(f.format(), f.periods());
        case Baseball b   -> new BaseballGameMetadataRequest(b.innings());
        case Tennis t     -> new TennisGameMetadataRequest(t.format(), t.bestOf(), t.tiebreakFinalSet());
        case Volleyball v -> new VolleyballGameMetadataRequest(v.format(), v.bestOf(),
                                  v.pointsPerSet(), v.pointsPerFinalSet(), v.winByTwo());
        case Pickleball p -> new PickleballGameMetadataRequest(p.format(), p.bestOf(),
                                  p.pointsPerGame(), p.winByTwo(), p.scoringType());
    };
}
```

Sealed `switch` is exhaustive across the 6 variants — the compiler enforces completeness, no `default` branch. Single call site, so private method beats default-method-on-sealed-interface.

`createScheduledGames` (batch) catches `LeagueSportNotSchedulableException` per-row and routes through the existing per-row error union.

### 9. Read-side resolver — factory in core, schema reuses GameMetadata

**Verified during planning:** `Game.metadata` resolver returns per-sport `*GameMetadataGraphQLDto` instances (`core.controller.dto.sport.{basketball,...}.BasketballGameMetadataGraphQLDto` etc.), and `ResultUnionTypeResolverConfiguration:165-171` dispatches via `obj.getClass().getSimpleName().replace("GraphQLDto", "")`. So the schema's `GameMetadata` union members are bound to specific Java class names — to reuse the union, league's resolver must return instances of those exact classes.

**Decision: factory pattern.** New file `src/main/java/com/wilton/playground/core/controller/dto/GameMetadataResponseFactory.java`:

```java
@Component
public class GameMetadataResponseFactory {

    public Object basketballMetadata(BasketballFormat format, Integer periods) {
        BasketballGameMetadataGraphQLDto dto = new BasketballGameMetadataGraphQLDto();
        dto.setFormat(format);
        dto.setPeriods(periods);
        return dto;
    }

    public Object footballMetadata(FootballFormat format, Integer periods) { ... }
    public Object baseballMetadata(Integer innings) { ... }
    public Object tennisMetadata(TennisFormat format, Integer bestOf, Boolean tiebreakFinalSet) { ... }
    public Object volleyballMetadata(VolleyballFormat format, Integer bestOf, Integer pointsPerSet,
                                     Integer pointsPerFinalSet, Boolean winByTwo) { ... }
    public Object pickleballMetadata(PickleballFormat format, Integer bestOf, Integer pointsPerGame,
                                     Boolean winByTwo, PickleballScoringType scoringType) { ... }
}
```

Lives in `core.controller.dto` (already an exposed named interface). Returns `Object` so callers don't need to import the per-sport DTO classes. ~50 LOC total.

`LeagueController` adds:

```java
@SchemaMapping(typeName = "League", field = "gameDefaults")
public Object gameDefaults(League league) {
    LeagueGameDefaults defaults = league.getGameDefaults();
    if (defaults == null) {
        return null;
    }
    return switch (defaults) {
        case Basketball b -> metadataFactory.basketballMetadata(b.format(), b.periods());
        case Football f   -> metadataFactory.footballMetadata(f.format(), f.periods());
        case Baseball b   -> metadataFactory.baseballMetadata(b.innings());
        case Tennis t     -> metadataFactory.tennisMetadata(t.format(), t.bestOf(), t.tiebreakFinalSet());
        case Volleyball v -> metadataFactory.volleyballMetadata(v.format(), v.bestOf(),
                                  v.pointsPerSet(), v.pointsPerFinalSet(), v.winByTwo());
        case Pickleball p -> metadataFactory.pickleballMetadata(p.format(), p.bestOf(),
                                  p.pointsPerGame(), p.winByTwo(), p.scoringType());
    };
}
```

`metadataFactory` is constructor-injected. League never imports the per-sport DTO classes. Schema dispatch works because the factory returns instances whose simple class names match the existing `GameMetadata` union members.

### 10. Exceptions + controller error mapping

New files under `src/main/java/com/wilton/playground/league/exception/`:
- `LeagueGameDefaultsRequiredException(SportType sport, Set<SportType> supportedSports)`
- `LeagueGameDefaultsNotSupportedException(SportType sport, Set<SportType> unsupportedSports)`
- `LeagueGameDefaultsSportMismatchException(SportType expected, SportType provided)`
- `LeagueSportNotSchedulableException(Long leagueId, SportType sport, Set<SportType> supportedSports)`

`LeagueController.createLeague` and `LeagueScheduleController.createScheduledGame` / `createScheduledGames` catch each exception and map to the typed error union variant (carrying the appropriate context fields).

### 11. ResultUnionTypeResolverConfiguration

`src/main/java/com/wilton/playground/configuration/graphql/ResultUnionTypeResolverConfiguration.java`

Add the four new error types to their result unions:
- `CreateLeagueResult`: `LeagueGameDefaultsRequiredError`, `LeagueGameDefaultsNotSupportedError`, `LeagueGameDefaultsSportMismatchError`
- `CreateScheduledGameResult`: `LeagueSportNotSchedulableError` (the batch-row union picks it up automatically since it embeds `CreateScheduledGameResult`)

No new output union to register (reusing existing `GameMetadata`).

### 12. Tests

**JSONB round-trip smoke test (commit 1, FIRST):**
`src/test/java/.../league/competition/repository/LeagueGameDefaultsRoundTripTest.java`
A `@DataJpaTest` extending `AbstractDataJpaTest` that:
- Saves a `League` with `gameDefaults = new LeagueGameDefaults.Basketball(FIVE_ON_FIVE, 4)`
- Flushes, clears the persistence context, finds by id
- Asserts the loaded `LeagueGameDefaults` is `instanceof Basketball` with `format == FIVE_ON_FIVE && periods == 4`
- Same for one variant carrying a `Boolean` field (e.g. `Tennis(SINGLES, 3, true)`) to verify JSON boolean round-trip
- **Forward-compat assertion:** insert raw JSON via native query (`'{"sport":"BASKETBALL","format":"FIVE_ON_FIVE","periods":4,"future_field":"x"}'::jsonb`), load via JPA, verify it deserializes without exception (proves `@JsonIgnoreProperties(ignoreUnknown = true)` works on canonical-constructor binding for unknown fields)
- **Null round-trip:** save `League` with `gameDefaults = null`, load, assert null. (Trivial but pins the column-nullable path.)

**If smoke test fails:** stop. Fall back to per-column storage (~500–700 LOC: discriminator column + 14 nullable scalar columns + 7 `@Embeddable` classes + dispatch converter + multi-branch CHECK constraint).

**Service unit tests:**
- `LeagueServiceImplTest` extension: `createLeague_rejectsBasketballWithoutDefaults` (LeagueGameDefaultsRequiredError); `createLeague_rejectsSoftballWithDefaults` (LeagueGameDefaultsNotSupportedError); `createLeague_rejectsMismatchedSport` (LeagueGameDefaultsSportMismatchError); `createLeague_acceptsBasketballWithBasketballDefaults`; `createLeague_acceptsSoftballWithoutDefaults`.
- `LeagueScheduleServiceImplTest` (uncommitted from step I): every test now stubs `league.getGameDefaults()` to return basketball defaults. New: `createScheduledGame_throwsLeagueSportNotSchedulable_whenDefaultsAreNull`.

**GraphQL controller tests:**
- `LeagueControllerGraphQlTest` (verify exists; if not, new): cover the three new `CreateLeagueResult` error variants.
- `LeagueScheduleControllerGraphQlTest` (uncommitted from step I): cover `LeagueSportNotSchedulableError` on `createScheduledGame` (with `supportedSports` populated) and per-row variant on `createScheduledGames`.

**Test helper to bound blast radius:**
New file: `src/test/java/.../integration/LeagueGameDefaultsTestHelpers.java`

```java
public final class LeagueGameDefaultsTestHelpers {
    /** GraphQL fragment for the gameDefaults input field, defaults sensible per sport. */
    public static String defaultGameDefaultsGqlFor(SportType sport) {
        return switch (sport) {
            case BASKETBALL -> "{ basketball: { format: FIVE_ON_FIVE, periods: 4 } }";
            case FOOTBALL   -> "{ football: { format: ELEVEN_ON_ELEVEN, periods: 4 } }";
            case BASEBALL   -> "{ baseball: { innings: 9 } }";
            case TENNIS     -> "{ tennis: { format: SINGLES, bestOf: 3, tiebreakFinalSet: true } }";
            case VOLLEYBALL -> "{ volleyball: { format: SIX_ON_SIX, bestOf: 5, pointsPerSet: 25, pointsPerFinalSet: 15, winByTwo: true } }";
            case PICKLEBALL -> "{ pickleball: { format: SINGLES, bestOf: 3, pointsPerGame: 11, winByTwo: true, scoringType: SIDE_OUT } }";
            case SOFTBALL, SWIM -> null;  // omit field for unschedulable sports
        };
    }
}
```

The `createLeague(...)` helpers in `LeagueIntegrationTest`, `LeagueCompetitionIntegrationTest`, and `LeagueGameResultIntegrationTest` are updated to inject the helper-produced fragment when sport is BASKETBALL (the default everywhere). Tests that pick a non-default sport pass through the helper. Tests that don't care omit the field for SOFTBALL/SWIM via the null return.

**Audit step:** before adding the helper, grep `src/test/java` for `createLeague(input:` to enumerate every callsite. Expected count: 5–10 files.

## Build sequence

Five sub-commits, ordered so the test suite is never broken.

1. **JSONB round-trip smoke test.** Sealed interface (`LeagueGameDefaults`, 6 variants) + module-boundary edits (4 single-line additions) + V1 column edits (`game_defaults JSONB` nullable on `league`, `game_defaults_override JSONB` on `season`) + entity fields on `League` and `Season` + `LeagueGameDefaultsRoundTripTest`. Smoke test runs as `@DataJpaTest`. **Decision gate:** if `@JsonTypeInfo(visible = false)` + record polymorphism round-trip fails, swap to per-column storage and re-run. Commit 1.

2. **Service request DTO + new exception types + ResultUnionTypeResolver registrations.** `CreateLeagueRequest` gains `gameDefaults`. Four exception classes added (no throw sites yet). Union resolver registrations are inert until commit 3 ships the schema additions. Commit 2.

3. **GraphQL schema additions + DTOs + converters + controller wiring + ALL service-layer validation + scheduled-game wiring + ALL test caller updates via the new helper.** This is the largest commit. End-to-end behaviour lands. Commit 3. Suite green; the previously-failing `LeagueGameResultIntegrationTest` now passes.

4. **New service unit tests + GraphQL controller test extensions** for the new validation paths and error variants. Commit 4.

5. **Final full-suite verification.** `./gradlew test` to confirm everything plays together. If step I integration tests are still uncommitted, ride them in here.

Sub-commits stay distinct for bisect-friendliness; squash only if the eventual PR reviewer requests it.

## Open questions

1. **Sport defaults for the test helper.** The helper's hard-coded `FIVE_ON_FIVE`, 4 periods, etc. are guesses. Confirm during impl by reading the existing `Create*GameMetadataInput` test fixtures.

## Risks (status post-rev-4)

- **Jackson record polymorphism:** MITIGATED — smoke test in commit 1 verifies round-trip + forward-compat. Without `None`, no record component shadows the discriminator.
- **Schema evolution forward-compat:** RESOLVED — `@JsonIgnoreProperties(ignoreUnknown = true)` annotation on the sealed interface.
- **Modulith violations:** RESOLVED — parallel sealed interface in league module + named-interface exposures for `core :: dto.sport` AND `core :: domain.sport`.
- **Test caller blast radius:** RESOLVED — `defaultGameDefaultsGqlFor` helper; updates land in commit 3 alongside the schema change.
- **Raw `INSERT INTO league` test sites:** RESOLVED — column is nullable, no patching needed.
- **Snapshot semantics:** VERIFIED — `GameMetadataServiceImpl.createGameMetadata` writes scalar fields into per-game `*_game_metadata` rows; updating `League.gameDefaults` later does not change historical games.
- **`@oneOf` enforcement:** VERIFIED — graphql-java 25 enforces "exactly one branch set" regardless of nullability; pattern is used in 16 existing input types.
- **Translator placement:** RESOLVED — private method in `LeagueScheduleServiceImpl`; sealed `switch` is exhaustive over 6 variants with no `default`.
- **SNAKE_CASE JSON keys:** DOCUMENTED — Javadoc on entity field; raw SQL must use snake_case keys.
- **Schema duplication concern (rev 3):** RESOLVED — reuse existing `GameMetadata` and `GameMetadataInput` types; 0 new schema object/input types.

## What this fixes vs. what stays open

**Fixes:**
- The NPE in `createScheduledGame` end-to-end.
- All 5 `LeagueGameResultIntegrationTest` scenarios.
- The architectural mismatch between `League.sportType` and "no rules config".
- Sets up `Season.gameDefaultsOverride` as a future hook without a follow-up V2 migration.

**Stays open (deferred, surface in commit body):**
- `updateLeagueGameDefaults` mutation.
- Per-Season override resolver (column ships, resolver doesn't).
- Per-Game override on `CreateScheduledGameInput`.
- SOFTBALL / SWIM scheduling support (gated on those sports getting `*GameMetadata` entities).
- Whether `gameDefaults` should also feed `Game.statEntryMode` or other Game-level config.
