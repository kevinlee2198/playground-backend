---
name: add-sport-type
description: Step-by-step guide for adding a new sport type to this Spring Boot GraphQL sports app. Covers every file that needs updating - enums, GraphQL schema, domain entities, sealed interfaces, repositories, services, converters, controllers, DTOs, database migrations, statistics, Cerbos policies, and tests. Use this skill whenever the user wants to add a new sport (e.g., wiffleball, volleyball, soccer), support a new game type, or asks about what's needed to add a sport. Also use when adding sport subtypes or sport-specific statistics.
---

# Adding a New Sport Type

This skill walks through every file that must be created or modified when adding a new sport type. The codebase uses sealed interfaces and exhaustive switch expressions, so the Java compiler will catch most missed spots - but the GraphQL schema and database won't.

Throughout this guide, `{Sport}` means the PascalCase sport name (e.g., `Wiffleball`), `{SPORT}` means the UPPER_SNAKE_CASE enum value (e.g., `WIFFLEBALL`), and `{sport}` means the lowercase form (e.g., `wiffleball`).

Before starting, decide:
1. **Does this sport have subtypes?** (e.g., Basketball has FIVE_ON_FIVE and THREE_ON_THREE). If yes, define them. If no, the sport still needs metadata types but subtype will be omitted.
2. **What sport-specific game metadata fields does it need?** (e.g., `periods` for basketball, `bestOf` and `tiebreakFinalSet` for tennis)
3. **What sport-specific participant metadata fields does it need?** (e.g., `score` for basketball, `setsWon` + `sets` for tennis)
4. **What statistics does this sport track?** Every sport needs a statistics/box score model. Research the sport's standard statistics (use web search or context7 for official stat categories) and ask the user which ones to include. For example, basketball tracks points/rebounds/assists/steals/blocks/turnovers/shooting splits. Design the statistics entity, GraphQL types, and Cerbos policy as part of the core work - not as an afterthought.

Read `references/checklist.md` for the full ordered checklist with file paths and code patterns. Follow it top-to-bottom - the order matters because later steps depend on earlier ones.

## Build Order

The dependencies flow like this:

```
1. Java enum (SportType)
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

**Sealed interfaces**: The codebase uses Java sealed interfaces (`GameMetadataEntity`, `TeamParticipantMetadataEntity`, `IndividualParticipantMetadataEntity`, `GameMetadataRequest`) with `permits` clauses. Adding a new type to the `permits` list forces the compiler to flag all incomplete switch expressions.

**`@MapsId` pattern**: Game metadata entities share a primary key with the `Game` entity. Team/individual metadata entities share a primary key with `TeamInstance`/`IndividualParticipant`. This means the metadata table PK is also a FK.

**`@oneOf` GraphQL inputs**: Sport-specific inputs use `@oneOf` to ensure exactly one sport is provided. Adding a new sport means adding a new field to each `@oneOf` input.

**Converter pattern**: Each entity-to-DTO mapping has a dedicated converter class implementing `Converter<S, T>` with `@Component`. These are auto-discovered by Spring's `ConversionService`.
