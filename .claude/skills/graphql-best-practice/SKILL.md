---
name: graphql-best-practice
description: Spring GraphQL schema design and API patterns for this Spring Boot 4 project. Covers schema-first design with .graphqls files, Relay cursor-based connections (without totalCount), Node interface, @oneOf inputs, interfaces/unions with type resolution, custom scalars (DateTime, JSON, Long), nullability conventions, and naming. Use when designing GraphQL schemas, adding types/fields, implementing pagination, or reviewing GraphQL API design decisions.
---

# GraphQL Best Practice (Spring GraphQL)

Schema design and API patterns for this project's Spring GraphQL stack.

## Core Principles

- **Schema-first**: Define types in `.graphqls` files under `src/main/resources/graphql/`, not in Java code
- **Relay connections**: Cursor-based pagination with `Edge`/`Connection`/`PageInfo` — never add `totalCount`
- **Node interface**: All entity types implement `Node { id: ID! }` — IDs are unique per-type, not globally
- **@oneOf for polymorphic inputs**: When a mutation accepts one of several input shapes, use `@oneOf`
- **No breaking-change anxiety**: Nothing consumes this API yet — always aim for the most correct design

## Reference Guide

Load detailed guidance based on context:

| Topic | Reference | Load When |
|-------|-----------|-----------|
| Schema Design | `references/schema-design.md` | Types, interfaces, unions, enums, input types, nullability |
| Resolvers | `references/resolvers.md` | @QueryMapping, @SchemaMapping, @BatchMapping, type resolution, N+1 prevention |
| Security | `references/security.md` | Authentication in GraphQL context, @PreAuthorize, query depth/complexity |

## Quick Reference

### ID Conventions

| Type | ID Source | GraphQL Type |
|------|-----------|-------------|
| User, CurrentUser | JWT `sub` claim (string) | `ID!` |
| All other entities | PostgreSQL BIGINT | `ID!` (backed by `Long`) |

### Custom Scalars

All scalars live in `com.wilton.playground.configuration.graphql` as custom `Coercing<JavaType, String>` classes and are registered in `GraphQLConfig.runtimeWiringConfigurer()`:

- `DateTime` — `java.time.Instant` (ISO 8601 via `DateTimeFormatter.ISO_INSTANT`)
- `JSON` — Generic JSON values (maps, arrays)
- `Long` — 64-bit integers (safe in JSON range, string fallback)
- `Date` — `java.time.LocalDate` (ISO 8601 via `DateTimeFormatter.ISO_LOCAL_DATE`)

**Adding a new scalar:**

1. Create `XxxScalar.java` in `configuration/graphql/` mirroring `DateTimeScalar.java` — three override methods (`serialize`, `parseValue`, `parseLiteral`) using pattern-switch on `Object` / `Value<?>`.
2. Add `scalar Xxx` to `schema.graphqls` with a `"""doc"""` block comment matching the existing style.
3. Register in `GraphQLConfig.runtimeWiringConfigurer()` with `GraphQLScalarType.newScalar().name("Xxx").description("...").coercing(new XxxScalar()).build()`.

**Do NOT** add `graphql-java-extended-scalars` as a dependency. Reference its conventions for format choices (ISO 8601, etc.) but keep the `Coercing` class in this repo for consistency with the existing three scalars.

### Pagination Patterns

```graphql
type GameConnection {
  edges: [GameEdge!]!
  pageInfo: PageInfo!
  # No totalCount — unnecessary COUNT(*) overhead
}

type GameEdge {
  node: Game!
  cursor: String!
}
```

- **Top-down (feed, notifications)**: Sort DESC, client uses `first`/`after`
- **Bottom-up (chat)**: Sort ASC, client uses `last`/`before`

### Naming Conventions

- Types: `PascalCase` — `Game`, `ChatRoom`, `GameParticipant`
- Fields: `camelCase` — `createdAt`, `sportType`, `chatRoom`
- Enums: `UPPER_SNAKE_CASE` values — `BASKETBALL`, `IN_PROGRESS`
- Inputs: `PascalCase` with `Input` suffix — `CreateGameInput`, `SendChatMessageInput`
- Connections: `{Type}Connection`, `{Type}Edge`

### @oneOf Pattern

When an operation needs to identify entities that could be one of multiple types:

```graphql
input RemoveGameParticipantInput @oneOf {
  teamInstance: RemoveTeamInstanceInput
  individualParticipant: RemoveIndividualParticipantInput
}
```

### Interface Pattern

```graphql
interface ChatMessage implements Node {
  id: ID!
  chatRoom: ChatRoom!
  sender: User!
  sentAt: DateTime!
}

type TextChatMessage implements ChatMessage & Node {
  id: ID!
  chatRoom: ChatRoom!
  sender: User!
  sentAt: DateTime!
  content: String!
}
```

Type resolution is configured in `GraphQLConfig` using switch expressions on Java sealed classes.
