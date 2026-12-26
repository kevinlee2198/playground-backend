---
name: postgres-patterns
description: PostgreSQL 18 patterns for this Spring Boot project. Query optimization, schema design, indexing, PostGIS spatial queries, Flyway migrations, and performance tuning. Use when writing SQL, designing schemas, or troubleshooting queries.
---

# PostgreSQL Patterns

Quick reference for PostgreSQL best practices in this project.

## Project Context

- PostgreSQL 18 with PostGIS 3.6 (`postgis/postgis:18-3.6`)
- Connection: `localhost:5432/playground`, user `myuser`, password `secret`
- Schema managed by Flyway (migrations in `src/main/resources/db/migration/`)
- All schema changes currently go into the V1 migration
- Access via Spring Data JPA (prefer derived queries over raw SQL)

## Index Cheat Sheet

| Query Pattern | Index Type | Example |
|--------------|------------|---------|
| `WHERE col = value` | B-tree (default) | `CREATE INDEX idx ON t (col)` |
| `WHERE col > value` | B-tree | `CREATE INDEX idx ON t (col)` |
| `WHERE a = x AND b > y` | Composite | `CREATE INDEX idx ON t (a, b)` |
| `WHERE jsonb @> '{}'` | GIN | `CREATE INDEX idx ON t USING gin (col)` |
| `WHERE tsv @@ query` | GIN | `CREATE INDEX idx ON t USING gin (col)` |
| `ST_DWithin(geom, ...)` | GiST | `CREATE INDEX idx ON t USING gist (geom)` |
| Time-series ranges | BRIN | `CREATE INDEX idx ON t USING brin (col)` |

## Data Type Reference

| Use Case | Correct Type | Avoid |
|----------|-------------|-------|
| IDs, those of users too | `bigint DEFAULT nextval('…_seq')` | `int`, `bigserial`, random UUID |
| Strings | `text` | `varchar(255)` |
| Timestamps | `timestamptz` | `timestamp` |
| Money | `numeric(10,2)` | `float` |
| Flags | `boolean` | `varchar`, `int` |
| Coordinates | `geography(Point, 4326)` | separate lat/lng columns |

## Common Patterns

**Composite Index Order:**
```sql
-- Equality columns first, then range columns
CREATE INDEX game_status_start_date_idx ON game (game_status, start_date);
-- Works for: WHERE game_status = 'SCHEDULED' AND start_date > '2026-01-01'
```

**Covering Index:**
```sql
CREATE INDEX idx ON playground_user (email) INCLUDE (display_name, created_date);
```

**Partial Index:**
```sql
CREATE INDEX game_location_idx ON game (location_id) WHERE location_id IS NOT NULL;
```

**Cursor Pagination:**
```sql
SELECT * FROM game WHERE id > $last_id ORDER BY id LIMIT 20;
-- O(1) vs OFFSET which is O(n)
```

**UPSERT:**
```sql
INSERT INTO settings (user_id, key, value)
VALUES (123, 'theme', 'dark')
ON CONFLICT (user_id, key)
DO UPDATE SET value = EXCLUDED.value;
```

## PostGIS Spatial Queries

```sql
-- Find games within 10km of a point
SELECT g.* FROM game g
JOIN location l ON l.id = g.location_id
WHERE ST_DWithin(
    l.geo,
    ST_SetSRID(ST_MakePoint(-73.9857, 40.7484), 4326)::geography,
    10000  -- meters
);

-- Always index spatial columns
CREATE INDEX location_geo_idx ON location USING gist (geo);
```

## Anti-Pattern Detection

```sql
-- Find unindexed foreign keys
SELECT conrelid::regclass, a.attname
FROM pg_constraint c
JOIN pg_attribute a ON a.attrelid = c.conrelid AND a.attnum = ANY(c.conkey)
WHERE c.contype = 'f'
  AND NOT EXISTS (
    SELECT 1 FROM pg_index i
    WHERE i.indrelid = c.conrelid AND a.attnum = ANY(i.indkey)
  );

-- Find slow queries
SELECT query, mean_exec_time, calls
FROM pg_stat_statements
WHERE mean_exec_time > 100
ORDER BY mean_exec_time DESC;
```

## Flyway Migration Conventions

- File naming: `V1__description.sql` (currently everything in V1)
- Use `timestamptz` for all timestamp columns
- Add `NOT NULL` constraints where applicable
- Foreign keys should always have indexes
