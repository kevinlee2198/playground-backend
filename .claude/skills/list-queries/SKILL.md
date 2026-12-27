---
name: list-queries
description: Use when you add or change a query behind a list, a feed or a search, or when a read is slow.
---

# List queries at real size

The usual fault here is a query that is quick on test data and slow on real data.

1. **Measure before and after,** on a database of realistic size. Small data hides a full table read.
2. **Take the viewer with the most conditions:** blocks, groups and many follows. For others, part of the query may not run.
3. **Repeat it on one connection,** through the application's driver and settings. After a few runs PostgreSQL may switch to a plan that ignores the values.
4. **Stop when the slowest viewer is as fast as before.** If that is impossible, report the numbers instead of adding an index on a guess.
