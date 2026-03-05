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

- `DateTime` — `java.time.Instant` serialization (ISO 8601)
- `JSON` — Generic JSON values (maps, arrays)
- `Long` — 64-bit integers (safe in JSON range, string fallback)
- New scalars should follow [graphql-java-extended-scalars](https://github.com/graphql-java/graphql-java-extended-scalars) when available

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
