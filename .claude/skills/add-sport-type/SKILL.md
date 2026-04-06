---
name: add-sport-type
description: Step-by-step guide for adding a new sport type to this Spring Boot GraphQL sports app. Covers every file that needs updating - enums, GraphQL schema, domain entities, sealed interfaces, repositories, services, converters, controllers, DTOs, database migrations, statistics, Cerbos policies, and tests. Use this skill whenever the user wants to add a new sport (e.g., wiffleball, volleyball, soccer), support a new game type, or asks about what's needed to add a sport. Also use when adding sport formats or sport-specific statistics.
---

# Adding a New Sport Type

This skill walks through every file that must be created or modified when adding a new sport type. The codebase uses sealed interfaces and exhaustive switch expressions, so the Java compiler will catch most missed spots - but the GraphQL schema and database won't.

Throughout this guide, `{Sport}` means the PascalCase sport name (e.g., `Wiffleball`), `{SPORT}` means the UPPER_SNAKE_CASE enum value (e.g., `WIFFLEBALL`), and `{sport}` means the lowercase form (e.g., `wiffleball`).

Before starting, decide:
1. **Does this sport have format variants?** (e.g., Basketball has FIVE_ON_FIVE and THREE_ON_THREE; Tennis has SINGLES and DOUBLES). If yes, create a `{Sport}Format` enum. If no (like Baseball), the sport still needs metadata types but has no format field — participation type and max team size are constants.
2. **What is the participation model?** Each format variant (or the sport itself if no formats) is either `ParticipationType.TEAM` or `ParticipationType.INDIVIDUAL`. Some sports have both (e.g., Tennis SINGLES is INDIVIDUAL, DOUBLES is TEAM).
3. **Does any format have a definitional team size limit?** Doubles formats use `maxTeamSize = 2` because doubles literally means 2 per side. Open team sports use `null` (no format-level cap). Individual formats use `null` (no teams involved). Store as nullable `Integer`, return via `Optional.ofNullable()`.
4. **What sport-specific game metadata fields does it need?** (e.g., `periods` for basketball, `bestOf` and `tiebreakFinalSet` for tennis, `innings` for baseball)
5. **What sport-specific participant metadata fields does it need?** (e.g., `score` for basketball, `setsWon` + `sets` for tennis)
6. **What statistics does this sport track?** Every sport needs a statistics model. Research the sport's standard statistics (use web search or context7 for official stat categories) and ask the user which ones to include. Design the statistics entity, GraphQL types, and Cerbos policy as part of the core work - not as an afterthought.

Read `references/checklist.md` for the full ordered checklist with file paths and code patterns. Follow it top-to-bottom - the order matters because later steps depend on earlier ones.

## Build Order

The dependencies flow like this:

```
1. SportType enum + format enum (if applicable)
2. GraphQL schema (game.graphqls, statistics.graphqls)
3. Domain entities + sealed interface permits
4. Database migration (V1__initial_schema.sql)
5. Repositories
6. Service DTOs + sealed interface permits
7. GraphQL DTOs (controller/dto/sport/)
8. Converters
9. Service implementations (switch statements)
10. Controllers (switch statements)
11. Statistics module
12. Cerbos policies
13. Tests
```

Steps 1-6 are foundational. Steps 7-8 can be done in parallel. Steps 9-10 depend on everything above. Steps 11-12 are required for every sport.

**Tests are not optional.** Step 13 is a hard requirement, not a "nice to have." Every new sport needs service unit tests, converter unit tests, and GraphQL integration tests. Write tests alongside the implementation - do not treat them as a separate follow-up task.

## Key Architectural Patterns

**Sport-specific format enums**: Each sport that has format variants defines its own format enum (e.g., `BasketballFormat`, `TennisFormat`) in `core/domain/sport/`. The format enum carries `ParticipationType` and nullable `Integer maxTeamSize`, exposed via `getParticipationType()` and `getMaxTeamSize()` (returning `Optional<Integer>`). Sports without format variants (like Baseball) have no format enum — they return constants directly from the entity/request.

**Sealed interfaces**: The codebase uses Java sealed interfaces (`GameMetadataEntity`, `TeamParticipantMetadataEntity`, `IndividualParticipantMetadataEntity` in `core/domain/sport/`, and `GameMetadataRequest` in `core/service/dto/`) with `permits` clauses. The `GameMetadataEntity` and `GameMetadataRequest` interfaces expose `getParticipationType()` and `getMaxTeamSize()` -- not a format or subtype. Adding a new type to the `permits` list forces the compiler to flag all incomplete switch expressions.

**Individual metadata is conditional**: Only create `{Sport}IndividualMetadata` (entity, repo, converter, DB table, sealed permits, service/controller switch cases) if the sport has at least one format with `ParticipationType.INDIVIDUAL`. Team-only sports (baseball, football) do NOT need individual metadata -- it would be dead code. Currently basketball, tennis, and pball have individual metadata because they have SINGLES or similar individual formats.

**`@MapsId` pattern**: Game metadata entities share a primary key with the `Game` entity. Team/individual metadata entities share a primary key with `TeamInstance`/`IndividualParticipant`. This means the metadata table PK is also a FK.

**`@oneOf` GraphQL inputs**: Sport-specific inputs use `@oneOf` to ensure exactly one sport is provided. Adding a new sport means adding a new field to each `@oneOf` input.

**Converter pattern**: Each entity-to-DTO mapping has a dedicated converter class implementing `Converter<S, T>`. These are registered in `WebConfiguration`.

**`GameGraphQLDto` carrier field**: The `participationType` field on `GameGraphQLDto` is an internal carrier (not in the GraphQL schema) set by controllers so downstream `@SchemaMapping` resolvers can determine team vs individual routing without re-querying metadata. When populating this, use `gameMetadataService.getGameMetadata(game).getParticipationType()`.

**Optional team size enforcement**: When `getMaxTeamSize()` returns `Optional.empty()`, the uncapped repository methods (`addPlayerToTeamInstanceUncapped`, `addPlayersToTeamInstanceUncapped`) are used — no `COUNT(*)` check. When present, the capped methods enforce the limit.

**Statistics naming convention**: All sports use "Stats" terminology (e.g., `BasketballStats`, `VolleyballStats`, `TennisStats`, `FootballOffensiveStats`). New sports must use the `{Sport}Stats` (or `{Sport}{Category}Stats` for sports with multiple stat categories like football/baseball) naming pattern. Use the Volleyball implementation as the primary reference — it reflects the latest architecture including `JpaSpecificationExecutor` and game visibility filtering.

**Game visibility filtering**: Statistic read queries enforce game visibility via `GameVisibilityAttributeMaps`, which maps Cerbos resource attributes to JPA predicates. This is handled by `AbstractStatisticService.getStatistics()` automatically — the statistic repository just needs to extend `JpaSpecificationExecutor`.
