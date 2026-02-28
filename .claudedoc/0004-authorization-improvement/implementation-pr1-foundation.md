# PR 1 Implementation Plan: Authorization Foundation

## Overview

This document specifies the exact changes needed to establish the authorization foundation that all subsequent PRs will build on. The goal is to replace the coarse `owner`-only derived role model in Cerbos with a rich set of relationship-aware derived roles, and to give the Java service layer a clean mechanism for supplying those relationship attributes when it calls Cerbos.

---

## Context: What Exists Today

### Cerbos derived roles (`derived_roles_common.yaml`)

Only one derived role exists:

```yaml
- name: owner
  parentRoles: ["user"]
  condition:
    match:
      expr: request.resource.attr.owner == request.principal.id
```

Every resource policy imports `common_roles` and uses `owner` for privileged actions. The `owner` attribute is always a single string (the `createdBy` value from `AbstractAuditingEntity`).

### Java authorization call chain (current)

1. Service calls `SecurityUtil.canUserPerformActionStrict(permissionService, principal, resourceName, entity, action)`.
2. `SecurityUtil.buildPermissionActionsOnResource` constructs a `PermissionResource` with `attributes = {"owner": stringValue(entity.getCreatedBy())}` and no other attributes.
3. `PermissionServiceImpl` forwards those attributes to Cerbos.

### What the new derived roles need

The proposal defines roles that require relationship data not available from `entity.getCreatedBy()` alone:

- **game_organizer**: principal is the game's creator. Must also be computable on child resources (livestream, team-instance, basketball-box-score, etc.) that store the game's organizer ID as an attribute.
- **game_participant**: principal's user ID appears in a list of participant user IDs attached to the game.
- **team_member**: principal's user ID appears in a list of player user IDs on a specific team.
- **chat_room_owner**: principal's user ID matches the chat room's owner member entry (role = OWNER).
- **chat_room_admin**: principal's user ID appears in the chat room's admin member list (role = ADMIN).
- **chat_room_member**: principal's user ID appears in the chat room's member list (any role).
- **self**: the resource's subject user ID equals the principal's ID (for user-scoped resources like player profiles).
- **message_author**: principal is the author of a specific chat message.
- **livestream_creator**: principal is the creator of a specific livestream.

None of these roles can be computed purely from `entity.getCreatedBy()`. They require lists or additional scalar attributes that must be fetched by the service layer and passed into Cerbos as resource attributes.

---

## Part 1: Cerbos Derived Roles

### Files to create

PR 1 creates three domain-specific derived role files instead of modifying one monolithic file. This keeps each file focused and prevents the common file from growing unbounded as more domains are added.

#### 1a. `derived_roles_common.yaml`

`/home/kevinlee/workspace/playground/playground-backend/cerbos/policies/derived_roles_common.yaml`

Contains only cross-domain roles that apply to many resource types:

```yaml
---
apiVersion: "api.cerbos.dev/v1"
derivedRoles:
  name: common_roles
  definitions:
    - name: self
      parentRoles: ["user"]
      condition:
        match:
          expr: request.resource.attr.subject_user_id == request.principal.id

    - name: message_author
      parentRoles: ["user"]
      condition:
        match:
          expr: request.resource.attr.message_author_id == request.principal.id

    - name: livestream_creator
      parentRoles: ["user"]
      condition:
        match:
          expr: request.resource.attr.livestream_creator_id == request.principal.id
```

#### 1b. `derived_roles_game.yaml`

`/home/kevinlee/workspace/playground/playground-backend/cerbos/policies/derived_roles_game.yaml`

Contains roles specific to game and game-related resources:

```yaml
---
apiVersion: "api.cerbos.dev/v1"
derivedRoles:
  name: game_roles
  definitions:
    - name: game_organizer
      parentRoles: ["user"]
      condition:
        match:
          expr: request.resource.attr.game_organizer_id == request.principal.id

    - name: game_participant
      parentRoles: ["user"]
      condition:
        match:
          expr: request.principal.id in request.resource.attr.game_participant_ids

    - name: team_member
      parentRoles: ["user"]
      condition:
        match:
          expr: request.principal.id in request.resource.attr.team_member_ids
```

#### 1c. `derived_roles_chat.yaml`

`/home/kevinlee/workspace/playground/playground-backend/cerbos/policies/derived_roles_chat.yaml`

Contains roles specific to chat rooms and messaging:

```yaml
---
apiVersion: "api.cerbos.dev/v1"
derivedRoles:
  name: chat_roles
  definitions:
    - name: chat_room_owner
      parentRoles: ["user"]
      condition:
        match:
          expr: request.principal.id in request.resource.attr.chat_room_owner_ids

    - name: chat_room_admin
      parentRoles: ["user"]
      condition:
        match:
          expr: request.principal.id in request.resource.attr.chat_room_admin_ids

    - name: chat_room_member
      parentRoles: ["user"]
      condition:
        match:
          expr: request.principal.id in request.resource.attr.chat_room_member_ids
```

### Attribute naming conventions

The attribute names follow `snake_case` and end in `_id` (scalar) or `_ids` (list). This is consistent and unambiguous for the Cerbos policy author.

| Attribute key | Type | Meaning |
|---|---|---|
| `subject_user_id` | string | User ID of the entity's primary subject (for player profiles, user-owned records) |
| `message_author_id` | string | `createdBy` of a chat message entity |
| `livestream_creator_id` | string | `createdBy` of a livestream entity |
| `game_organizer_id` | string | `createdBy` of the parent `Game`, propagated to child resources |
| `game_participant_ids` | list of string | User IDs of all players in the game (across all teams and individual participants) |
| `team_member_ids` | list of string | User IDs of all players on a specific `TeamInstance` |
| `chat_room_owner_ids` | list of string | User IDs of `ChatRoomMember` rows where `role = OWNER` |
| `chat_room_admin_ids` | list of string | User IDs of `ChatRoomMember` rows where `role = ADMIN` |
| `chat_room_member_ids` | list of string | User IDs of all `ChatRoomMember` rows (any role) |
| `game_visibility` | string | `"PUBLIC"` or `"PRIVATE"`, the game's visibility setting |
| `results_finalized` | boolean | Whether the game organizer has locked scores |
| `stat_entry_mode` | string | `"OPEN"` or `"SELF_REPORT"` |
| `target_player_user_id` | string | The user ID of the player whose stats are being modified (for self-report mode) |

Note: `chat_room_owner_ids` is a list type for consistency with other list attributes, even though there is exactly one owner at any point in time. Using a list avoids a special-case value type in the policy expressions and simplifies future ownership transfer handling.

Note on `game_participant_ids`: This list holds the **user ID** (Keycloak subject, a string), not the `Player.id` (a `Long`). Cerbos compares `request.principal.id`, which is the Keycloak subject. The service layer must resolve player IDs to user IDs before populating this attribute.

### Why semantic roles replace the generic owner role

The old `owner` role mapped to `entity.getCreatedBy()`, which conflates "who created this database row" with "who has authority over this entity." These two concepts diverge in practice:

- After a chat room ownership transfer, `createdBy` no longer identifies the current owner. An `owner` derived role backed by `createdBy` would grant the wrong user authority.
- For child resources (livestreams, statistics), `createdBy` is the record creator, not the game organizer. A policy checking `owner` on a `Livestream` entity would grant the livestream creator game-level authority over game resources, which is semantically incorrect.
- The generic `owner` label provides no signal about the nature of the relationship. A policy author cannot tell from the role name whether it means "created this row," "organizes this game," or "owns this chat room."

Semantic roles make the relationship explicit and correct:

- `game_organizer` — authority over the game and its child resources comes from organizing the game, not from being the record creator of each child
- `message_author` — authority over a chat message comes from having authored it
- `livestream_creator` — authority over a livestream comes from having created it
- `chat_room_owner` — authority over a chat room comes from the membership table's OWNER role, not from `createdBy` on the chat room entity
- `self` — a player profile is managed by the player it belongs to, identified by `subject_user_id`

Each semantic role's condition attribute maps directly to the business concept it represents, which makes policies easier to reason about and audit.

---

## Part 2: New Java Interface — `ResourceAttributeEnricher`

### Purpose

This interface is the contract between the service layer and the authorization infrastructure. When a service needs to perform an authorization check that requires relationship data beyond `entity.getCreatedBy()`, it creates an implementation of this interface and passes it to an overloaded `SecurityUtil` method.

The enricher is called by `SecurityUtil` to produce the `Map<String, PermissionAttribute>` that gets set on the resource before the Cerbos call.

### Package

`com.wilton.playground.common.security`

### File

`/home/kevinlee/workspace/playground/playground-backend/src/main/java/com/wilton/playground/common/security/ResourceAttributeEnricher.java`

### Interface definition

```java
package com.wilton.playground.common.security;

import com.wilton.playground.common.security.service.dto.PermissionAttribute;
import java.util.Map;

@FunctionalInterface
public interface ResourceAttributeEnricher {

    /**
     * Returns the resource attributes to include in the Cerbos authorization check.
     * These attributes are set on the resource and constitute the complete set of
     * relationship attributes the policy will evaluate.
     *
     * Implementations are responsible for fetching and shaping the relationship data
     * required by the Cerbos derived role conditions being evaluated.
     *
     * @return a non-null map of attribute key to PermissionAttribute value
     */
    Map<String, PermissionAttribute> enrich();
}
```

### Design rationale

- Marking the interface `@FunctionalInterface` allows callers to supply lambda expressions or method references, keeping call sites concise.
- The enricher does not receive the entity or principal as parameters. The caller already has both and can close over them in a lambda. Passing them through the interface would require a generic signature that adds complexity without benefit.
- `enrich()` has no checked exceptions. If a repository call inside the enricher throws, it propagates as an unchecked exception, which is the existing project pattern for authorization failures.
- The enricher is called lazily (only when the enriched overload of `SecurityUtil` is used). Services that do not need enrichment continue using existing call sites unchanged.

---

## Part 3: `SecurityUtil` Changes

### New overloaded methods

Two new public static methods are added to `SecurityUtil`. The existing four methods (`canUserPerformActionStrict`, `canUserPerformAction`, `buildPermissionActionsOnResource`, `filterEntities`) are marked as **deprecated** to signal that new code should use the enricher overloads. Existing call sites continue to compile and behave identically until migrated.

#### 3a. `buildPermissionActionsOnResource` with enricher

**File:** `SecurityUtil.java`

**Signature:**

```java
public static PermissionActionsOnResource buildPermissionActionsOnResource(
        String resourceName,
        AbstractAuditingEntity<?> entity,
        PlaygroundResourceAction resourceAction,
        ResourceAttributeEnricher enricher)
```

**Behavior:**

1. Build a base `PermissionResource` with `kind` set to `resourceName` and `id` set from the entity (NO automatic `owner` attribute — the enricher is the single source of truth for all Cerbos attributes).
2. Call `enricher.enrich()` to get ALL authorization attributes.
3. Set the enricher's attributes on the resource.
4. Return the `PermissionActionsOnResource` wrapping the enriched `PermissionResource`.

The enricher is the single source of truth for what attributes Cerbos sees. There is no base attribute map that pre-populates `owner` or any other value before the enricher runs. This is a deliberate design decision: the service layer that calls the enriched overload is explicitly opting in to the new attribute model and must supply all required attributes through the enricher.

#### 3b. `canUserPerformActionStrict` with enricher

**File:** `SecurityUtil.java`

**Signature:**

```java
public static <T extends AbstractAuditingEntity<?>> void canUserPerformActionStrict(
        PermissionService permissionService,
        PlaygroundPrincipal playgroundPrincipal,
        String resourceName,
        T entity,
        PlaygroundResourceAction resourceAction,
        ResourceAttributeEnricher enricher)
        throws AccessDeniedException
```

**Behavior:**

1. Build the enriched `PermissionActionsOnResource` using the new `buildPermissionActionsOnResource` overload (3a above).
2. Call `permissionService.hasPermission(...)`.
3. If the action is not allowed, throw `AccessDeniedException` with the same message format as the existing strict check: `"User cannot " + resourceAction + " on " + resourceName`.

#### 3c. `canUserPerformAction` with enricher (non-throwing)

**File:** `SecurityUtil.java`

**Signature:**

```java
public static <T extends AbstractAuditingEntity<?>> boolean canUserPerformAction(
        PermissionService permissionService,
        PlaygroundPrincipal playgroundPrincipal,
        String resourceName,
        T entity,
        PlaygroundResourceAction resourceAction,
        ResourceAttributeEnricher enricher)
```

**Behavior:** Same as 3b but returns `boolean` instead of throwing.

### Existing methods without enricher

The existing `buildPermissionActionsOnResource(name, entity, action)` and its dependents (`canUserPerformActionStrict`, `canUserPerformAction`) without an enricher are **deprecated**. These methods continue to set the `owner` attribute from `entity.getCreatedBy()` as they do today, so that existing call sites are not broken during the migration period. New code must always use the enricher overload. The `@Deprecated` annotation on these methods signals to callers that they should be migrated.

### Deprecated method removal plan

The deprecated methods and the `owner` derived role in `derived_roles_common.yaml` should be deleted once all call sites have been migrated:

| PR | Migrates |
|---|---|
| PR 2 | `GameServiceImpl`, `GameParticipantServiceImpl` |
| PR 3 | `LivestreamServiceImpl`, `AbstractStatisticService` |
| PR 4 | `ChatRoomServiceImpl`, `ChatMessageServiceImpl` |
| PR 5 | `FriendshipServiceImpl`, `BlockServiceImpl` |

After PR 5 is merged, verify that no call sites reference the deprecated overloads (search for `@SuppressWarnings("deprecation")` and direct usages). Then delete:

1. The three deprecated methods from `SecurityUtil` (`buildPermissionActionsOnResource`, `canUserPerformActionStrict`, `canUserPerformAction` — the overloads without `ResourceAttributeEnricher`)
2. The `owner` derived role definition from `derived_roles_common.yaml`
3. Any remaining `"owner"` attribute references in resource policies

This cleanup can be done as part of the final PR in the series or as a standalone follow-up.

### Attribute merge semantics

The enriched overload does not merge with any pre-existing base attributes. The enricher's result is the complete attribute map. The `withMergedAttributes` method on `PermissionResource` is still available for callers that build their own base resources and need to apply enricher results on top, but the `SecurityUtil` enriched overload does not use it for a base-plus-enricher merge. Since we are no longer automatically populating `owner`, the merge is simply setting the enricher's attributes on a resource that has no pre-populated attributes.

### Summary of `SecurityUtil` method surface after PR 1

| Method | Added/Existing |
|---|---|
| `buildPermissionActionsOnResource(name, entity, action)` | Existing (deprecated) |
| `buildPermissionActionsOnResource(name, entity, action, enricher)` | New |
| `canUserPerformActionStrict(svc, principal, name, entity, action)` | Existing (deprecated) |
| `canUserPerformActionStrict(svc, principal, name, entity, action, enricher)` | New |
| `canUserPerformAction(svc, principal, name, entity, action)` | Existing (deprecated) |
| `canUserPerformAction(svc, principal, name, entity, action, enricher)` | New |
| `filterEntities(svc, principal, name, entities, action)` | Existing, unchanged |
| `convertPlaygroundUserToPermissionPrincipal(principal)` | Existing, unchanged |
| `getPrincipal()`, `getPrincipalSubject()`, etc. | Existing, unchanged |

`filterEntities` does not receive an enricher overload in PR 1. Enriched filtering (e.g., filtering a list of resources based on relationship attributes) is a more complex operation that belongs in subsequent PRs once specific use cases drive the design.

---

## Part 4: `PermissionResource` Changes

### Current state

`PermissionResource` is built with a `Builder`. The `attributes` field is set via `builder.attributes(Map<String, PermissionAttribute>)`, which replaces the entire map. There is no `putAttribute` method or merge capability.

### Required change: merge constructor or factory method

To support the attribute merge in `SecurityUtil.buildPermissionActionsOnResource(..., enricher)` cleanly, add a new static factory method to `PermissionResource`:

**File:** `PermissionResource.java`

**New method signature:**

```java
public static PermissionResource withMergedAttributes(
        PermissionResource base,
        Map<String, PermissionAttribute> additionalAttributes)
```

**Behavior:**

1. Create a `HashMap` from `base.getAttributes()`.
2. Call `putAll(additionalAttributes)` to merge (additional values win on collision).
3. Return `PermissionResource.builder().kind(base.getKind()).id(base.getId()).attributes(mergedMap).build()`.

Since we no longer automatically populate `owner` on the base resource, the merge is simplified: the base resource typically starts with no pre-populated attributes, and the additional map is simply set as the full attribute set. The method remains useful for callers that build their own base resources (with a known partial attribute set) and want to overlay enricher results.

This factory method is placed on `PermissionResource` (rather than inside `SecurityUtil`) so that the merge logic is co-located with the class it operates on, following the existing pattern of `PermissionAttribute`'s factory methods.

### No changes to `PermissionAttribute`

`PermissionAttribute` already supports all necessary value types: `stringValue`, `boolValue`, `doubleValue`, `listValue`, and `mapValue`. The new list-type attributes (`game_participant_ids`, `team_member_ids`, etc.) will be constructed as:

```java
PermissionAttribute.listValue(
    userIds.stream()
        .map(PermissionAttribute::stringValue)
        .toList()
)
```

No changes are needed to `PermissionAttribute`.

### No changes to `PermissionPrincipal`

Principal attributes are not changed in PR 1. The enrichment is always done on the resource side.

### No changes to `PermissionActionsOnResource`

This record is constructed directly and does not need modification.

### No changes to `PermissionService` or `PermissionServiceImpl`

The Cerbos call mechanism is unchanged. `PermissionServiceImpl` already iterates `resource.getAttributes()` and passes each entry to Cerbos via `resource.withAttribute(key, value.getAttributeValue())`. Enriched attributes appear in the map and flow through automatically.

---

## Part 5: `PermissionResource.Builder` — add `putAttribute`

In addition to `withMergedAttributes`, add a convenience `putAttribute` method to the builder to avoid the caller having to build a full map for a single additional attribute:

**File:** `PermissionResource.java`, inside `Builder`

**New builder method:**

```java
public Builder putAttribute(String key, PermissionAttribute value)
```

**Behavior:** If `this.attributes` is null, initialize it as a new `HashMap`. Then call `this.attributes.put(key, value)`. This does not change the existing `attributes(Map)` method semantics, which replaces the entire map.

This helper is useful for callers that want to add a single scalar attribute (e.g., `game_organizer_id`) without constructing a full map, but it is optional to use. The enricher pattern is preferred for the service layer.

---

## Part 6: Helper Factory Methods for Common Enrichment Scenarios

To avoid boilerplate in service implementations, add a new utility class with static factory methods for the most common enrichment patterns. This class belongs in the same package as `SecurityUtil`.

### File

`/home/kevinlee/workspace/playground/playground-backend/src/main/java/com/wilton/playground/common/security/ResourceAttributeEnrichers.java`

### Class definition

```java
package com.wilton.playground.common.security;

import com.wilton.playground.common.security.service.dto.PermissionAttribute;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Factory methods for common ResourceAttributeEnricher implementations.
 *
 * Use these instead of writing inline lambda maps for standard attribute patterns.
 */
public final class ResourceAttributeEnrichers {

    private ResourceAttributeEnrichers() {}

    /**
     * Enricher that sets the game_organizer_id attribute.
     * Use this on child resources (Livestream, TeamInstance, BasketballBoxScore, etc.)
     * to tell Cerbos who organized the parent game.
     *
     * @param gameOrganizerUserId the createdBy user ID of the Game entity
     */
    public static ResourceAttributeEnricher gameOrganizer(String gameOrganizerUserId) {
        return () -> Map.of(
                "game_organizer_id", PermissionAttribute.stringValue(gameOrganizerUserId));
    }

    /**
     * Enricher that sets the game_participant_ids attribute.
     * userIds must be Keycloak subject strings (not Player.id longs).
     *
     * @param userIds user IDs of all participants in the game
     */
    public static ResourceAttributeEnricher gameParticipants(List<String> userIds) {
        return () -> Map.of(
                "game_participant_ids",
                PermissionAttribute.listValue(
                        userIds.stream().map(PermissionAttribute::stringValue).toList()));
    }

    /**
     * Enricher that sets both game_organizer_id and game_participant_ids together.
     * This is the most common enrichment needed for game-scoped resources.
     *
     * @param gameOrganizerUserId createdBy user ID of the Game entity
     * @param participantUserIds  user IDs of all participants in the game
     */
    public static ResourceAttributeEnricher gameContext(
            String gameOrganizerUserId, List<String> participantUserIds) {
        return () -> {
            Map<String, PermissionAttribute> attrs = new HashMap<>();
            attrs.put("game_organizer_id", PermissionAttribute.stringValue(gameOrganizerUserId));
            attrs.put(
                    "game_participant_ids",
                    PermissionAttribute.listValue(
                            participantUserIds.stream()
                                    .map(PermissionAttribute::stringValue)
                                    .toList()));
            return attrs;
        };
    }

    /**
     * Enricher that sets the team_member_ids attribute.
     * userIds must be Keycloak subject strings.
     *
     * @param userIds user IDs of players on a specific TeamInstance
     */
    public static ResourceAttributeEnricher teamMembers(List<String> userIds) {
        return () -> Map.of(
                "team_member_ids",
                PermissionAttribute.listValue(
                        userIds.stream().map(PermissionAttribute::stringValue).toList()));
    }

    /**
     * Enricher that sets chat room role membership attributes.
     *
     * @param ownerUserIds  user IDs of members with role OWNER
     * @param adminUserIds  user IDs of members with role ADMIN
     * @param memberUserIds user IDs of all members (any role, including OWNER and ADMIN)
     */
    public static ResourceAttributeEnricher chatRoomMembership(
            List<String> ownerUserIds, List<String> adminUserIds, List<String> memberUserIds) {
        return () -> {
            Map<String, PermissionAttribute> attrs = new HashMap<>();
            attrs.put(
                    "chat_room_owner_ids",
                    PermissionAttribute.listValue(
                            ownerUserIds.stream().map(PermissionAttribute::stringValue).toList()));
            attrs.put(
                    "chat_room_admin_ids",
                    PermissionAttribute.listValue(
                            adminUserIds.stream().map(PermissionAttribute::stringValue).toList()));
            attrs.put(
                    "chat_room_member_ids",
                    PermissionAttribute.listValue(
                            memberUserIds.stream().map(PermissionAttribute::stringValue).toList()));
            return attrs;
        };
    }

    /**
     * Enricher that sets the subject_user_id attribute.
     * Used for resources that are owned by a specific user (e.g., Player profile).
     *
     * @param subjectUserId the Keycloak subject ID of the resource's primary user
     */
    public static ResourceAttributeEnricher subjectUser(String subjectUserId) {
        return () -> Map.of(
                "subject_user_id", PermissionAttribute.stringValue(subjectUserId));
    }

    /**
     * Enricher that sets the message_author_id attribute.
     * Used for chat message resources to identify who authored the message.
     *
     * @param authorUserId the createdBy user ID of the chat message entity
     */
    public static ResourceAttributeEnricher messageAuthor(String authorUserId) {
        return () -> Map.of(
                "message_author_id", PermissionAttribute.stringValue(authorUserId));
    }

    /**
     * Enricher that sets the livestream_creator_id attribute.
     * Used for livestream resources to identify who created the livestream.
     *
     * @param creatorUserId the createdBy user ID of the livestream entity
     */
    public static ResourceAttributeEnricher livestreamCreator(String creatorUserId) {
        return () -> Map.of(
                "livestream_creator_id", PermissionAttribute.stringValue(creatorUserId));
    }
}
```

### Why a separate utility class rather than static methods on `SecurityUtil`

`SecurityUtil` is already large and mixes concerns (JWT parsing, permission checking, principal construction). Keeping enricher factories in a dedicated `ResourceAttributeEnrichers` class follows the single responsibility principle and makes the authorization surface easier to navigate. Services that only need enricher construction do not need to import `SecurityUtil`.

---

## Part 7: Testing Approach

### Unit tests: `ResourceAttributeEnrichersTest`

**File:** `src/test/java/com/wilton/playground/common/security/ResourceAttributeEnrichersTest.java`

**What to test:**

Each factory method in `ResourceAttributeEnrichers` should be verified to produce the correct attribute map structure. These are pure unit tests with no Spring context needed.

Test cases:
- `gameOrganizer("user-123")` produces a map with key `game_organizer_id` and a string attribute value of `"user-123"`.
- `gameParticipants(List.of("user-a", "user-b"))` produces a map with key `game_participant_ids` and a list attribute containing two string values.
- `gameContext("user-org", List.of("user-a", "user-b"))` produces a map with both `game_organizer_id` and `game_participant_ids` correctly set.
- `teamMembers(List.of("user-x"))` produces a map with key `team_member_ids`.
- `chatRoomMembership(List.of("owner"), List.of("admin"), List.of("owner", "admin", "member"))` produces all three chat room attributes with the correct user ID lists.
- `subjectUser("user-456")` produces a map with key `subject_user_id`.
- `messageAuthor("user-789")` produces a map with key `message_author_id` and a string attribute value of `"user-789"`.
- `livestreamCreator("user-abc")` produces a map with key `livestream_creator_id` and a string attribute value of `"user-abc"`.
- Calling `enrich()` multiple times on the same enricher returns consistent results (no mutation).
- Passing an empty list for participant IDs produces an empty list attribute (not null).

### Unit tests: `SecurityUtilEnricherTest`

**File:** `src/test/java/com/wilton/playground/common/security/SecurityUtilEnricherTest.java`

**What to test:**

Test the new `buildPermissionActionsOnResource` overload and its attribute population behavior. Use Mockito to mock `PermissionService`.

Test cases:
- When `entity` is non-null, the resulting `PermissionResource` attributes contain exactly the enricher's attributes — there is no automatic `owner` entry added by the enriched overload.
- When `entity` is null (CREATE check), the resulting `PermissionResource` attributes contain only the enricher's attributes (the enriched overload never sets `owner`).
- When the enricher returns an empty map, the resulting `PermissionResource` has an empty attribute map.
- The enriched overload does NOT automatically set an `owner` attribute from `entity.getCreatedBy()`, distinguishing it from the deprecated non-enricher overload.
- `canUserPerformActionStrict` with enricher throws `AccessDeniedException` when `permissionService.hasPermission` returns false for the action.
- `canUserPerformActionStrict` with enricher does not throw when `permissionService.hasPermission` returns true.
- The deprecated `buildPermissionActionsOnResource(name, entity, action)` overload still sets `owner` from `entity.getCreatedBy()` for backward compatibility.

### Unit tests: `PermissionResourceTest`

**File:** `src/test/java/com/wilton/playground/common/security/service/dto/PermissionResourceTest.java`

**What to test:**

Test the new `withMergedAttributes` factory method:
- Returns a new resource with all attributes from the base plus all additional attributes.
- Additional attributes overwrite base attributes with the same key.
- `kind` and `id` are preserved from the base.
- Neither the base resource nor the additional map is mutated (defensive copy).
- Works correctly when the base has an empty attribute map.
- Works correctly when the additional map is empty (returns an equivalent resource).

### Integration test consideration

A full Cerbos integration test (verifying that the new derived roles fire correctly when `in` is evaluated against the list attributes) is out of scope for PR 1. That level of integration testing belongs in the PR that first applies each derived role to a specific resource policy. PR 1 establishes the infrastructure and the Cerbos YAML; the combination is validated end-to-end in PR 2 and beyond.

The existing `PlaygroundApplicationTests` context load test ensures the Spring wiring compiles and starts. No new `@SpringBootTest` test is needed for PR 1 since no Spring beans are introduced — `SecurityUtil` and `ResourceAttributeEnrichers` are plain static utility classes, and `ResourceAttributeEnricher` is an interface.

---

## Part 8: Dependency and Ordering Notes

### No new Spring beans

All new Java artifacts (`ResourceAttributeEnricher`, `ResourceAttributeEnrichers`, and the new methods on `SecurityUtil` and `PermissionResource`) are plain classes and interfaces with no Spring annotations. No configuration changes are needed.

### No Flyway migration

No database schema changes are introduced in PR 1. The attribute data needed for enrichment (participant IDs, member roles, organizer ID) is already in existing tables. The service layer fetches this data on demand using existing repositories.

### No resource policy changes

The existing resource policies (`game.yaml`, `chat_room.yaml`, `team_instance.yaml`, etc.) are **not modified in PR 1**. They continue to use only the `owner` derived role. The new derived roles are defined in the new derived role files but are not referenced by any resource policy until subsequent PRs. Cerbos loads unused derived role definitions without error.

### No service layer changes

No existing service (`GameServiceImpl`, `ChatRoomServiceImpl`, etc.) is modified in PR 1. The new `canUserPerformActionStrict` and `buildPermissionActionsOnResource` overloads are added alongside existing ones. Existing call sites compile and behave identically.

---

## Part 9: File Change Summary

| File | Change type | Description |
|---|---|---|
| `cerbos/policies/derived_roles_common.yaml` | Modify | Replace all existing derived roles with only `self`, `message_author`, `livestream_creator` |
| `cerbos/policies/derived_roles_game.yaml` | Create | New file with `game_organizer`, `game_participant`, `team_member` derived roles |
| `cerbos/policies/derived_roles_chat.yaml` | Create | New file with `chat_room_owner`, `chat_room_admin`, `chat_room_member` derived roles |
| `src/main/java/com/wilton/playground/common/security/ResourceAttributeEnricher.java` | Create | New `@FunctionalInterface` for attribute enrichment |
| `src/main/java/com/wilton/playground/common/security/ResourceAttributeEnrichers.java` | Create | Factory class with static enricher builders for common patterns, including `messageAuthor` and `livestreamCreator` |
| `src/main/java/com/wilton/playground/common/security/SecurityUtil.java` | Modify | Add 3 new overloads accepting `ResourceAttributeEnricher`; deprecate the 3 existing overloads that auto-set `owner` |
| `src/main/java/com/wilton/playground/common/security/service/dto/PermissionResource.java` | Modify | Add `withMergedAttributes` static factory; add `putAttribute` on `Builder` |
| `src/test/java/com/wilton/playground/common/security/ResourceAttributeEnrichersTest.java` | Create | Unit tests for all enricher factories including `messageAuthor` and `livestreamCreator` |
| `src/test/java/com/wilton/playground/common/security/SecurityUtilEnricherTest.java` | Create | Unit tests for the new SecurityUtil overloads, including verification that `owner` is not auto-set |
| `src/test/java/com/wilton/playground/common/security/service/dto/PermissionResourceTest.java` | Create | Unit tests for `withMergedAttributes` |

No other files change in PR 1.

---

## Part 10: Architectural Note — CheckResources vs. PlanResources

The enricher infrastructure established in this PR is designed for **CheckResources** — Cerbos's API for asking "is this principal allowed to perform this action on this specific resource instance?" This is the correct API for **write operations** (create, update, delete) where the service layer has already loaded a specific entity and needs a yes/no authorization decision.

For **read/list operations** (paginated connections, filtered queries), Cerbos provides a separate **PlanResources** API. Instead of checking each row individually, PlanResources asks: "given this principal and action, what conditions must a resource satisfy?" Cerbos returns one of:

- `KIND_ALWAYS_ALLOWED` — skip filtering entirely
- `KIND_ALWAYS_DENIED` — return empty result
- `KIND_CONDITIONAL` — an AST of conditions that can be translated into SQL `WHERE` clauses

The current `AbstractConnectionService.checkBatchPermissions` and `SecurityUtil.filterEntities` methods use a post-fetch pattern (fetch rows, then check each against Cerbos). This should be migrated to PlanResources in a future PR after PRs 1-5 establish the policy and attribute foundation. The enricher attribute names defined in this PR (`game_organizer_id`, `game_participant_ids`, etc.) are the same attribute names that appear in Cerbos policies, so PlanResources will generate conditions referencing these same keys — the vocabulary is shared.

**For PRs 2-5:** Use `CheckResources` (via the enricher pattern) for all write paths. For read paths, the existing post-fetch `checkBatchPermissions`/`filterEntities` pattern is acceptable as an interim approach. A dedicated PlanResources migration PR will follow.
