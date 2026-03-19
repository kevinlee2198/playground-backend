# Future Optimizations

## N+1 Invitee Resolution in GameParticipantServiceImpl Batch Operations

**File:** `src/main/java/com/wilton/playground/core/service/impl/GameParticipantServiceImpl.java`

**Problem:** The `teamInstanceEnricher` and `individualParticipantEnricher` methods each call `gameInviteeResolver.resolvePendingInviteeUserIds()` and `gameInviteeResolver.resolveAcceptedInviteeUserIds()` — 2 queries per enricher call. In batch operations (`updateTeamInstances`, `deleteTeamInstances`, `updateIndividualParticipants`, `deleteIndividualParticipants`), the enricher is called per entity via a lambda, resulting in 2N queries for N entities.

**Why it's not critical now:** Each query is a simple indexed lookup on `(game_id, status)` which is already indexed. Pre-production app with no users. Single operations (the common case) only make 2 extra queries which is fine.

**Existing pattern to follow:** The `gameOwnershipResolver` uses `ownershipMap.computeIfAbsent(gameId, gameOwnershipResolver::resolve)` in batch methods. The same pattern could be applied to invitee resolution by adding an `inviteeMap` cache alongside `ownershipMap` in batch methods.

**Approach options:**
1. Add `GameInviteeIds` parameter to enricher methods + `computeIfAbsent` cache in batch callers (invasive — touches every call site)
2. Make `GameInviteeResolver` cache internally per request (`@RequestScope` or similar)
3. Accept as-is — the indexed queries are cheap and batch sizes are small
