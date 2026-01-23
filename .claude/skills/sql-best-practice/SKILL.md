---
name: sql-best-practice
description: Use when optimizing SQL queries, designing database schemas, or tuning database performance. Invoke for complex queries, window functions, CTEs, indexing strategies, query plan analysis.
---

# SQL Best Practice

Best practices for SQL query optimization and database design across PostgreSQL, MySQL, and SQL Server.

## Core Workflow

1. **Schema analysis** - Review database structure, indexes, query patterns, performance bottlenecks
2. **Query design** - Create set-based operations using CTEs, window functions, appropriate joins
3. **Optimization** - Analyze execution plans, implement covering indexes, eliminate table scans
4. **Verification** - Test with production data volume, ensure linear scalability, target sub-100ms
5. **Documentation** - Provide query explanations, index rationale, performance metrics

## Reference Guide

Load detailed guidance based on context:

| Topic | Reference | Load When |
|-------|-----------|-----------|
| Query Patterns | `references/query-patterns.md` | JOINs, CTEs, subqueries, recursive queries |
| Window Functions | `references/window-functions.md` | ROW_NUMBER, RANK, LAG/LEAD, analytics |
| Optimization | `references/optimization.md` | EXPLAIN plans, indexes, statistics, tuning |
| Database Design | `references/database-design.md` | Normalization, keys, constraints, schemas |
| Dialect Differences | `references/dialect-differences.md` | PostgreSQL vs MySQL vs SQL Server specifics |

## Key Principles

- Analyze execution plans before optimization
- Use set-based operations over row-by-row processing
- Apply filtering early in query execution
- Use EXISTS over COUNT for existence checks
- Handle NULLs explicitly in comparisons
- Create covering indexes for frequent queries
- Test with production-scale data volumes
- Never use SELECT * in production queries
- Document query intent and performance targets
