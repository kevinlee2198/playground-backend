# 0062: Optional Sport Subtypes

## Problem

The current architecture requires every sport to have at least one subtype. Subtypes serve two purposes:

1. **Participation model** — determines whether a game uses teams or individuals (`ParticipationType.TEAM` vs `INDIVIDUAL`)
2. **Team size limits** — caps the number of players per team (`maxTeamSize`)

This works well for sports with genuine format variants:

| SportType | Subtypes | Why subtypes exist |
|---|---|---|
| BASKETBALL | FIVE_ON_FIVE, THREE_ON_THREE | Different team sizes, different rules |
| FOOTBALL | FLAG_FOOTBALL, AMERICAN_FOOTBALL | Different contact rules |
| TENNIS | SINGLES, DOUBLES | Individual vs team |
| PICKLEBALL | SINGLES, DOUBLES | Individual vs team |

But some sports have no meaningful subtypes — baseball is just baseball. Forcing a subtype like `SportSubtype.BASEBALL` under `SportType.BASEBALL` is redundant and creates noise throughout the stack.

The existing enum already declares sports without subtypes (`SOFTBALL`, `SWIM`), but they have no implementation yet. Adding baseball is the first time we need to actually make the no-subtype path work end-to-end.

## What needs to change

### 1. `SportType` enum — participation model without subtypes

Currently, `ParticipationType` and `maxTeamSize` live on `SportSubtype`. For sports without subtypes, these need to be accessible from `SportType` directly.

**Options:**
- **(a)** Add `defaultParticipationType` and `defaultMaxTeamSize` fields to `SportType` for sports with no subtypes
- **(b)** Make every sport define at least a "default" subtype (status quo — rejected, this is the problem we're solving)
- **(c)** Move participation info to `SportType` as the source of truth, and let subtypes optionally override it

Option (a) is simplest. Option (c) is cleaner long-term but touches more code.

### 2. GraphQL schema — subtype becomes optional

Currently every `*GameMetadata` type has `subtype: {Sport}Subtype!` (non-null). For sports without subtypes:

- No `{Sport}Subtype` enum is defined
- `{Sport}GameMetadata` has no `subtype` field (or it's nullable — but omitting it is cleaner)
- `Create{Sport}GameMetadataInput` has no `subtype` field
- The `GameMetadata` union, `@oneOf` inputs, and `CreateGameInput` all still work — they just don't include a subtype field for that sport

### 3. Domain entities — `subtype` column becomes nullable

`GameMetadataEntity` sealed interface currently requires `SportSubtype getSubtype()`. For sports without subtypes:

- The `subtype` column in the DB table is either absent or nullable
- `GameMetadataEntity.getSubtype()` returns `null` for sports without subtypes (or the interface method becomes `@Nullable`)
- The sealed interface contract changes from "every metadata has a subtype" to "subtype is sport-dependent"

### 4. Service layer — subtype validation becomes conditional

`GameMetadataRequest` sealed interface has `getSubtype()`. For sports without subtypes:

- The request record has no `subtype` field (or it's null)
- Service validation that checks subtype validity skips validation for no-subtype sports
- `ParticipantMetadataServiceImpl` needs to determine participation type from `SportType` when no subtype exists

### 5. Converters and controllers — null-safe subtype handling

- `CreateGameInputGraphQLDtoToCreateGameRequest` — the baseball branch sets no subtype
- `GameController.convertGameMetadata()` — already a sealed switch, just needs the new case
- `getSubtypeFromMetadata()` (frontend concern but mirrors backend) — needs a null/absent case

## Impact scope

The subtype is threaded through many layers. A rough inventory of files that reference `getSubtype()` or assume subtype is non-null:

- `SportType.java` — enum definition
- `GameMetadataEntity.java` — sealed interface
- `GameMetadataRequest.java` — sealed interface
- `*GameMetadata.java` — entity classes (subtype column)
- `*GameMetadataGraphQLDto.java` — output DTOs
- `Create*GameMetadataInputGraphQLDto.java` — create input DTOs
- `*GameMetadataInputGraphQLDto.java` — update input DTOs
- `GameMetadataServiceImpl.java` — create/update logic
- `ParticipantMetadataServiceImpl.java` — participation type resolution
- `CreateGameInputGraphQLDtoToCreateGameRequest.java` — converter
- `UpdateGameInputGraphQLDtoToUpdateGameRequest.java` — converter
- `game.graphqls` — schema definitions
- `V1__initial_schema.sql` — subtype column constraints

## Why this is worth doing now

1. **Baseball is the immediate need** — it's the first sport we're implementing that genuinely has no subtypes
2. **Softball and swim are next** — both already declared without subtypes in the enum
3. **Forcing fake subtypes creates tech debt** — every sport would need a redundant `REGULATION` or `STANDARD` subtype that adds noise to the UI, schema, and data model
4. **The change is contained** — while it touches many files, it's a mechanical change (make subtype nullable/optional) rather than an architectural redesign
