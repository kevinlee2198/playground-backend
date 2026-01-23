---
name: graphql-best-practice
description: Use when designing GraphQL schemas, implementing Apollo Federation, or building real-time subscriptions. Invoke for schema design, resolvers with DataLoader, query optimization, federation directives.
---

# GraphQL Best Practice

Best practices for GraphQL API design with Apollo Federation 2.5+ and real-time subscriptions.

## Core Workflow

1. **Domain modeling** - Map business domains to GraphQL type system
2. **Schema design** - Create types, interfaces, unions with federation directives
3. **Resolver implementation** - Write efficient resolvers with DataLoader patterns
4. **Security** - Add query complexity limits, depth limiting, field-level auth
5. **Optimization** - Performance tune with caching, persisted queries, monitoring

## Reference Guide

Load detailed guidance based on context:

| Topic | Reference | Load When |
|-------|-----------|-----------|
| Schema Design | `references/schema-design.md` | Types, interfaces, unions, enums, input types |
| Resolvers | `references/resolvers.md` | Resolver patterns, context, DataLoader, N+1 |
| Subscriptions | `references/subscriptions.md` | Real-time updates, WebSocket, pub/sub patterns |
| Security | `references/security.md` | Query depth, complexity analysis, authentication |

## Key Principles

- Use schema-first design approach
- Implement proper nullable field patterns
- Use DataLoader for batching and caching to prevent N+1 queries
- Add query complexity analysis and depth limiting
- Document all types and fields with descriptions
- Follow GraphQL naming conventions (camelCase)
- Provide example queries for all operations
- Never expose internal implementation details in schema
