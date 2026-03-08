# Blocking Consistency — Design

## Problem

The blocking system has gaps where blocked users' identifying information leaks through indirect GraphQL resolution paths. An audit revealed three categories of issues:

1. **Notifications** — Notifications from blocked users (friend requests received/accepted) remain visible with full sender/accepter identity.
2. **Friendships** — The default `friendships` query returns BLOCKED friendships alongside PENDING/ACCEPTED/DECLINED, leaking blocked users' identity through `Friendship.requester`/`Friendship.addressee`.
3. **Statistics** — Box score queries return full `Player` objects without anonymization, leaking blocked players' identities.

## Design Principle

The blocking strategy splits along a domain boundary:

- **User = identity.** No structural obligation to appear anywhere. If blocked → **hide entirely** (row-level filtering). The `User` type keeps all non-null fields (`username: String!`, `firstName: String!`, etc.). A User is always fully rendered — you see it or you don't.
- **Player = game structure.** Must appear in rosters, box scores, team lists — removing them would corrupt game data. If blocked → **anonymize in place** (field-level redaction with nullable fields).

This means: **no schema changes**, no new types. The fix is plugging row-level filtering gaps so blocked Users never reach GraphQL resolvers, and extending the existing Player anonymization pattern to statistics.

## Changes

### 1. Notifications — Filter notifications from blocked users

**Where:** `NotificationServiceImpl.getNotifications()`

**What:** After loading notifications from the database, filter out notifications whose `tokenMap` references a blocked user:
- `FRIEND_REQUEST_RECEIVED` → check `tokenMap.senderId` against `BlockedUserContext`
- `FRIEND_REQUEST_ACCEPTED` → check `tokenMap.accepterId` against `BlockedUserContext`
- `GAME_STARTED` → no user reference in tokenMap, no filtering needed

**Why Java filter (not DB query):** The sender/accepter IDs are stored in a JSON `tokenMap` column. Filtering in Java after loading is simpler than a JSON-aware DB query, and the notification list is already scoped to one user (small result set).

**Behavior change:**
- Before: `notifications` query returns all notifications including those from blocked users
- After: Notifications from blocked users are silently excluded

### 2. Friendships — Exclude BLOCKED from default queries

**Where:** `FriendshipSpecificationBuilder.withFilter()`

**What:** When no `status` filter is provided, add `friendshipStatus != BLOCKED` as a default predicate. BLOCKED friendships only appear when explicitly requested via `status: BLOCKED` (for the "manage blocked users" settings screen).

**Where:** `FriendController.friendship()` batch mapping (resolves `User.friendship`)

**What:** The batch mapping calls `getFriendships(userIds, ...)` which returns all friendship statuses including BLOCKED. Exclude BLOCKED friendships from this resolution so that viewing a user's profile doesn't reveal a blocking relationship through the `friendship` field.

**Behavior change:**
- Before: `friendships` query without a status filter returns PENDING, ACCEPTED, DECLINED, and BLOCKED
- After: Default excludes BLOCKED; only returned when explicitly filtering `status: BLOCKED`
- Before: `User.friendship` field could resolve to a BLOCKED friendship
- After: `User.friendship` excludes BLOCKED

### 3. Statistics — Add Player anonymization to box score resolution

**Where:** `AbstractStatisticController.batchMapPlayer()`

**What:** Add `BlockedUserContext` as a dependency. After building the player response map, apply `withFieldsRedacted()` for players whose `userId` is in the viewer's blocked list — identical pattern to `GameParticipantController`.

**Behavior change:**
- Before: `basketballBoxScores` returns full `Player` objects with all identifying fields
- After: Blocked players' identifying fields are nulled (firstName, lastName, age, height, weight, biography, user). Stat data (points, rebounds, etc.) remains fully visible.

### 4. Update authorization.md

Update the following sections in `docs/authorization.md`:

- **Blocking Behavior by Query > Statistics**: Change from "No blocking check" to document Player anonymization on box scores
- **Blocking Behavior by Query > Notifications**: Change from "No blocking check" to document notification filtering
- **Friendships > Friendship Filters**: Note that BLOCKED is excluded from default queries
- **Blocking Summary Table**: Update `basketballBoxScores` from "Unaffected" to "Anonymized"; add `notifications` as "Hidden"

## What Does NOT Change

| Area | Why |
|------|-----|
| User type / schema | Row-level filtering upstream prevents blocked Users from reaching resolvers |
| HasUser interface / batch mapping | Livestreams already row-level filtered; chat intentionally unaffected (Discord model) |
| Player schema | Already has nullable fields for anonymization |
| Game participant resolution | Already has blocking checks (`GameParticipantController`) |
| Chat (messages, members, rooms) | Intentionally unaffected by blocking (Discord model) |
| Game queries | Games are always visible (structural data) |
| Direct player/user queries | Already return null for blocked users |
| Search | Already excludes blocked users |
| Livestreams / game media | Already row-level filtered via Cerbos PlanResources |

## Files Changed

| File | Change |
|------|--------|
| `NotificationServiceImpl` | Post-load filter: exclude notifications referencing blocked users |
| `FriendshipSpecificationBuilder` | Add `!= BLOCKED` when no status filter provided |
| `FriendController` | Exclude BLOCKED from `User.friendship` batch mapping |
| `AbstractStatisticController` | Add `BlockedUserContext` + `withFieldsRedacted()` to `batchMapPlayer()` |
| `docs/authorization.md` | Update blocking behavior documentation |
