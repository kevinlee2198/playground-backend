# Cerbos PlanResources API

## Problem: Post-Fetch Filtering is Wasteful

The naive approach — load entities from DB, then check each one against Cerbos — wastes I/O and breaks pagination:

```
1. Fetch page from DB
2. CheckResources for each row (N Cerbos calls)
3. Filter out denied rows
4. Loop if page is incomplete
```

## Solution: PlanResources

Instead of asking "can user X access resource Y?" per row, ask "what conditions must resources satisfy for user X to perform action Z?" Cerbos returns a query plan that translates into database predicates.

```
1. PlanResources(principal, action, resource_type)
2. Translate AST to DB query predicate
3. Fetch page from DB with predicate applied
4. Done — no post-fetch filtering needed
```

## API

```
POST /api/plan/resources
```

Request: principal info, resource kind, action(s). No specific resource instance needed.

## Three Response Kinds

| Kind | Meaning | Action |
|------|---------|--------|
| `KIND_ALWAYS_ALLOWED` | All resources of this type are visible | Skip filtering entirely |
| `KIND_ALWAYS_DENIED` | No resources are visible | Return empty result immediately |
| `KIND_CONDITIONAL` | Visibility depends on resource attributes | Translate AST into DB query |

## AST Structure (KIND_CONDITIONAL)

Cerbos returns conditions as an Abstract Syntax Tree with operators and operands:

```json
{
  "expression": {
    "operator": "and",
    "operands": [
      {
        "expression": {
          "operator": "eq",
          "operands": [
            { "variable": "request.resource.attr.department" },
            { "value": "marketing" }
          ]
        }
      },
      {
        "expression": {
          "operator": "eq",
          "operands": [
            { "variable": "request.resource.attr.status" },
            { "value": "PENDING_APPROVAL" }
          ]
        }
      }
    ]
  }
}
```

## Building a Query Plan Adapter

### Step 1: Parse the AST

Recursive visitor that handles three node types:

```
function visitNode(node):
  if node.expression:
    { operator, operands } = node.expression
    return handleOperator(operator, operands.map(visitNode))
  if node.value:
    return node.value
  if node.variable:
    return mapFieldName(node.variable)
```

### Step 2: Operator Mapping

| Cerbos Operator | SQL | JPA Criteria | MongoDB |
|-----------------|-----|-------------|---------|
| `eq` | `= ?` | `cb.equal(path, val)` | `{ $eq: val }` |
| `ne` | `!= ?` | `cb.notEqual(path, val)` | `{ $ne: val }` |
| `lt` / `le` / `gt` / `ge` | `< / <= / > / >=` | `cb.lessThan` etc. | `$lt` etc. |
| `in` | `IN (...)` | `path.in(vals)` | `{ $in: [...] }` |
| `and` | `AND` | `cb.and(...)` | `{ $and: [...] }` |
| `or` | `OR` | `cb.or(...)` | `{ $or: [...] }` |
| `not` | `NOT` | `cb.not(...)` | `{ $not: ... }` |

### Step 3: Field Mapping

Map Cerbos attribute paths to database columns:

```
request.resource.attr.owner_id    → owner_id (column)
request.resource.attr.department  → department (column)
request.resource.attr.status      → status (column)
```

Keep this mapping configurable and decoupled from policy definitions.

### Step 4: JPA Specification Example

`JpaQueryPlanAdapter` in `common/security/queryplan/` translates the plan (`SqlQueryPlanAdapter` does it for native SQL):

```java
PlanResourcesResult plan = permissionService.planResources(permPrincipal, GAME_RESOURCE_NAME, "read");
Specification<Game> finalSpec =
    switch (JpaQueryPlanAdapter.toSpecification(plan, GAME_ATTR_MAP)) {
        case QueryPlanResult.AlwaysDenied<?> _ -> null; // return an empty page without a query
        case QueryPlanResult.AlwaysAllowed<?> _ -> baseSpec;
        case QueryPlanResult.Conditional<Game> c -> baseSpec.and(c.specification());
    };
```

## When to Use Which API

| Operation | API | Rationale |
|-----------|-----|-----------|
| Single-resource writes (create, update, delete) | CheckResources | Known resource instance, single check |
| List/query reads (paginated, filtered) | PlanResources | Push auth into DB query, no over-fetch |
| Batch writes on known entities | CheckResources (batch) | Known resource instances |

## Production Considerations

- **Fail closed**: If the adapter encounters an unknown operator, deny access rather than allow.
- **Logging**: Log both the Cerbos plan and the generated SQL/JPA for debugging.
- **Indexes**: PlanResources conditions map to WHERE clauses — ensure columns used in policies are indexed.
- **Incremental adoption**: Start with the simplest resource types and expand.
- Existing query plan adapters are available for: Prisma, Drizzle, Mongoose, Convex, SQLAlchemy.
